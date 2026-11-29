package me.general_breddok.blockdisplaycreator.custom.block;

import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockConfigurationFile;
import me.general_breddok.blockdisplaycreator.render.DisplayRenderer;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Breaking a custom block in survival takes several hits, the way a boat does: before the last one its model rocks
 * (see {@link DisplayRenderer#rock}), a hit sound plays and a few bits of a block fly off, both chosen by the kind of
 * its break sound. Creative and spectator modes
 * break it at the first hit, and so does a block whose file says {@code break-hits: 1} at its root. The hits are
 * counted for each player on the block he hit last: another block, or {@code break-hits.reset-ticks} without a hit,
 * starts the count again; hits closer together than {@code break-hits.min-ticks} count once. Options in config.yml
 * ({@code break-hits}).
 * <p>
 * Asked only once every check that may refuse the break has passed: a player who may not break a block never sees
 * it rock.
 */
public final class BreakHits implements Listener {

    private record Progress(UUID world, int x, int y, int z, int hits, long lastHit) {
        boolean on(Location location) {
            return this.x == location.getBlockX() && this.y == location.getBlockY() && this.z == location.getBlockZ()
                    && this.world.equals(location.getWorld().getUID());
        }
    }

    // A player's hits come with his packets, all handled on the main thread; a concurrent map all the same
    private static final Map<UUID, Progress> PROGRESS = new ConcurrentHashMap<>();
    private static final long TICK_MILLIS = 50;
    // Named BLOCK since 1.20.5, BLOCK_CRACK before
    @Nullable
    private static final Particle BITS = particle("BLOCK", "BLOCK_CRACK");

    /**
     * Whether this hit breaks the block: at once in creative or spectator mode and for a block of one hit, else at the
     * last hit. Before the last one the block rocks and false is returned.
     *
     * @param location where the block was placed
     */
    public static boolean breaks(Player player, CustomBlock customBlock, String blockName, @Nullable Location location) {
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR || location == null || location.getWorld() == null) {
            return true;
        }
        ConfigurationSection options = options();
        int needed = hits(blockName, options);
        if (needed <= 1) {
            return true;
        }
        long now = System.currentTimeMillis();
        UUID id = player.getUniqueId();
        Progress last = PROGRESS.get(id);
        int hit = 1;
        if (last != null && last.on(location) && now - last.lastHit() <= options.getInt("reset-ticks", 30) * TICK_MILLIS) {
            if (now - last.lastHit() < options.getInt("min-ticks", 5) * TICK_MILLIS) {
                // clicking faster does not break it sooner
                return false;
            }
            hit = last.hits() + 1;
        }
        if (hit >= needed) {
            PROGRESS.remove(id);
            return true;
        }
        PROGRESS.put(id, new Progress(location.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ(), hit, now));
        feedback(player, customBlock, blockName, location, hit, options);
        return false;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PROGRESS.remove(event.getPlayer().getUniqueId());
    }

    private static void feedback(Player player, CustomBlock customBlock, String blockName, Location location, int hit, ConfigurationSection options) {
        World world = location.getWorld();
        DisplayRenderer renderer = BlockDisplayCreator.getInstance().getDisplayRenderer();
        double degrees = options.getDouble("rock-degrees", 8) * (1 + options.getDouble("rock-growth", 0.5) * (hit - 1));
        Vector middle = renderer == null ? null : renderer.rock(location, player.getLocation(), degrees, options.getInt("rock-ticks", 13));
        Location at = middle != null ? middle.toLocation(world)
                : new Location(world, location.getBlockX() + 0.5, location.getBlockY() + 0.5, location.getBlockZ() + 0.5);

        ConfigurationSection kind = kind(blockName, options);
        Object ownSound = fileValue(blockName, "hit-sound");
        String sound = ownSound != null ? String.valueOf(ownSound).trim() : kind == null ? null : kind.getString("sound");
        if (sound != null && !sound.isEmpty() && !sound.equalsIgnoreCase("none")) {
            world.playSound(at, sound.toLowerCase(Locale.ROOT), SoundCategory.BLOCKS,
                    (float) options.getDouble("volume", 0.5), (float) options.getDouble("pitch", 0.8));
        }
        int count = options.getInt("particles", 8);
        Object ownBits = fileValue(blockName, "break-particle");
        String bits = ownBits != null ? String.valueOf(ownBits) : kind == null ? null : kind.getString("bits");
        Material type = bits == null ? null : Material.matchMaterial(bits.trim());
        if (count > 0 && BITS != null && type != null && type.isBlock() && !type.isAir()) {
            BlockData data = type.createBlockData();
            world.spawnParticle(BITS, at, count, 0.25, 0.25, 0.25, 0, data);
        }
    }

    /**
     * The section of {@code break-hits.kinds} for the kind of the block's break sound (BLOCK_WOOD_BREAK or
     * block.wood.break is wood), else its {@code default}; null when there is neither.
     */
    @Nullable
    private static ConfigurationSection kind(String blockName, ConfigurationSection options) {
        ConfigurationSection kinds = options.getConfigurationSection("kinds");
        if (kinds == null) {
            return null;
        }
        Object breakSound = fileValue(blockName, "sound.break.sound-type");
        if (breakSound != null) {
            String[] words = String.valueOf(breakSound).trim().toLowerCase(Locale.ROOT).replace("minecraft:", "").split("[._]");
            if (words.length >= 3 && words[0].equals("block") && kinds.isConfigurationSection(words[1])) {
                return kinds.getConfigurationSection(words[1]);
            }
        }
        return kinds.getConfigurationSection("default");
    }

    @Nullable
    private static Particle particle(String... names) {
        for (String name : names) {
            try {
                return Particle.valueOf(name);
            } catch (IllegalArgumentException ignored) {
                // the other name
            }
        }
        return null;
    }

    private static ConfigurationSection options() {
        ConfigurationSection section = BlockDisplayCreator.getInstance().getYamlConfiguration().getConfigurationSection("break-hits");
        return section != null ? section : new org.bukkit.configuration.MemoryConfiguration();
    }

    private static int hits(String blockName, ConfigurationSection options) {
        Object own = fileValue(blockName, "break-hits");
        if (own != null) {
            try {
                return (int) Math.round(Double.parseDouble(String.valueOf(own).trim()));
            } catch (NumberFormatException ignored) {
                // a value that is no number: the number of config.yml
            }
        }
        return options.getInt("hits", 3);
    }

    @Nullable
    private static Object fileValue(String blockName, String key) {
        if (BlockDisplayCreator.getInstance().getCustomBlockService().getStorage() instanceof BDCCustomBlockConfigStorage storage
                && storage.getCustomBlockRepository() != null) {
            CustomBlockConfigurationFile file = storage.getCustomBlockRepository().getFile(blockName);
            return file == null ? null : file.get(key);
        }
        return null;
    }

    private BreakHits() {
    }

    /**
     * The listener that forgets the hits of a player who leaves.
     */
    public static Listener listener() {
        return new BreakHits();
    }
}
