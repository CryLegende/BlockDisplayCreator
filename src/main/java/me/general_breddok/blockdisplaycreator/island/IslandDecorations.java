package me.general_breddok.blockdisplaycreator.island;

import me.clip.placeholderapi.PlaceholderAPI;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockConfigStorage;
import me.general_breddok.blockdisplaycreator.custom.block.ChunkData;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockKey;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockStorage;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockConfigurationFile;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockRepository;
import me.general_breddok.blockdisplaycreator.file.config.value.StringMessagesValue;
import me.general_breddok.blockdisplaycreator.render.DisplayRenderer;
import me.general_breddok.blockdisplaycreator.sound.Sounds;
import me.general_breddok.blockdisplaycreator.util.ChatUtil;
import me.general_breddok.blockdisplaycreator.util.Costs;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The decorations of each SuperiorSkyblock2 island, and the limit of them a player may place
 * ({@code island-decoration-limit} in config.yml).
 * <p>
 * Placed custom blocks live in the data of their chunk, and most islands are not loaded: the custom blocks of each chunk
 * are tallied by name and kept in {@code packet-display-chunks.txt} beside the chunks the renderer lists. A tally changes
 * with each block placed, broken, moved or renamed and with each chunk wiped, and is read again from the chunk itself
 * each time it loads, so that it cannot drift for long. The chunks of an older file, listed without a tally, are read
 * once in the background after a start ({@code Island decoration counts ready} in the log).
 * <p>
 * An island counts the custom blocks of the chunks it spans whose file is in a folder of {@code custom-blocks/} not
 * listed in {@code island-decoration-excluded-folders}. Every count is a sum held in memory: it is safe and cheap from
 * any thread.
 */
public final class IslandDecorations implements Listener {

    /**
     * Places decorations past the limit of an island.
     */
    public static final String BYPASS = "bdc.bypass.island-decoration-limit";
    private static final List<String> DEFAULT_EXCLUDED = DecorationRules.DEFAULT_EXCLUDED;
    private static final String REGISTRY_FILE = "packet-display-chunks.txt";
    /**
     * The chunks are kept by squares of 16 x 16 chunks: an island looks only into the squares it spans.
     */
    private static final int BUCKET_SHIFT = 4;
    /**
     * How many chunks never counted may have their saved data read at once.
     */
    private static final int READS_IN_FLIGHT = 16;
    /**
     * How many chunks may be loading at once where their saved data cannot be read without loading them.
     */
    private static final int LOADS_IN_FLIGHT = 2;
    /**
     * Ticks the background reading waits for the block files before giving its line without them.
     */
    private static final int FILES_WAIT_TICKS = 1200;
    /**
     * How long the limit of an island, read for the outline of a placement preview, is kept.
     */
    private static final long LIMIT_KEPT_NANOS = 1_000_000_000L;
    private static final int LOCKS = 64;
    private static final int WARNINGS_MAX = 20;
    private static final Pattern COMMAND = Pattern.compile("\\[(/[^\\[\\]]+)]");
    @Nullable
    private static final Method CHUNK_AT_ASYNC = chunkAtAsync();

    private final BlockDisplayCreator plugin;
    private final boolean skyblock;
    private final boolean placeholders;
    /**
     * World name, square of chunks, chunk: what the chunk holds. A chunk absent holds no custom block, as far as known.
     */
    private final Map<String, Map<Long, Map<Long, DecorationTally>>> worlds = new ConcurrentHashMap<>();
    private volatile boolean dirty;
    private volatile boolean registryRead;
    private final AtomicBoolean saveQueued = new AtomicBoolean();
    private final Object writeLock = new Object();

    private volatile String limitText = "";
    private volatile Set<String> excluded = Set.copyOf(DEFAULT_EXCLUDED);
    private volatile String sound = "BLOCK_NOTE_BLOCK_BASS";
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private volatile Counted counted = Counted.NONE;
    private final Map<UUID, KeptLimit> limits = new ConcurrentHashMap<>();
    private final Object[] locks = new Object[LOCKS];

    @Nullable
    private BukkitTask reading;

    /**
     * The names of the custom blocks that count, worked out from the files of the storage and the folders left out.
     */
    private record Counted(@Nullable Object repository, int files, Set<String> excluded, Set<String> names) {
        static final Counted NONE = new Counted(null, -1, Set.of(), Set.of());
    }

    private record KeptLimit(String text, int limit, long until) {
    }

    public IslandDecorations(BlockDisplayCreator plugin) {
        this.plugin = plugin;
        this.skyblock = plugin.getDependentPluginsManager().isSuperiorSkyblockAvailable();
        this.placeholders = plugin.getDependentPluginsManager().isPlaceholderApiAvailable();
        for (int i = 0; i < LOCKS; i++) {
            this.locks[i] = new Object();
        }
    }

    // ---------- Settings ----------

    /**
     * Reads the options of config.yml: at start and at each {@code /bdc reload}.
     */
    public void reloadSettings() {
        Object limit = this.plugin.getYamlConfiguration().get("island-decoration-limit");
        this.limitText = limit == null ? "" : String.valueOf(limit).trim();
        Object folders = this.plugin.getYamlConfiguration().get("island-decoration-excluded-folders");
        Collection<?> written = folders instanceof Collection<?> list ? list : folders == null ? DEFAULT_EXCLUDED : List.of(folders);
        this.excluded = Set.copyOf(DecorationRules.folders(written));
        Object refusal = this.plugin.getYamlConfiguration().get("island-decoration-limit-sound");
        this.sound = refusal == null ? "BLOCK_NOTE_BLOCK_BASS" : String.valueOf(refusal).trim();
        this.limits.clear();
        this.warned.clear();
    }

    /**
     * The files of the custom blocks have just been read again: which of them count is worked out from them, off the server thread.
     */
    public void filesRead() {
        this.counted = Counted.NONE;
        // what was counted under a name its file no longer has
        this.worlds.values().forEach(buckets -> buckets.values().forEach(bucket -> bucket.replaceAll((chunk, tally) -> {
            DecorationTally renamed = tally.renamed();
            this.dirty |= renamed != tally;
            return renamed;
        })));
        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, this::countedNames);
    }

    /**
     * The names of the custom blocks that count as decorations: those whose file is in a folder not left out.
     */
    Set<String> countedNames() {
        CustomBlockStorage storage = this.plugin.getCustomBlockService() == null ? null : this.plugin.getCustomBlockService().getStorage();
        if (!(storage instanceof BDCCustomBlockConfigStorage config)) {
            return Set.of();
        }
        CustomBlockRepository repository = config.getCustomBlockRepository();
        if (repository == null) {
            // the files are not read yet
            return Set.of();
        }
        Set<String> excluded = this.excluded;
        Counted current = this.counted;
        List<CustomBlockConfigurationFile> files = repository.getFiles();
        if (current.repository() == repository && current.files() == files.size() && current.excluded() == excluded) {
            return current.names();
        }
        try {
            Path root = repository.getPath();
            Set<String> names = new HashSet<>();
            for (CustomBlockConfigurationFile file : new ArrayList<>(files)) {
                if (DecorationRules.counts(DecorationRules.folderOf(root, Path.of(file.getPath())), excluded)) {
                    names.add(file.getName());
                }
            }
            Counted next = new Counted(repository, files.size(), excluded, Set.copyOf(names));
            this.counted = next;
            return next.names();
        } catch (RuntimeException e) {
            // a file added while they were listed: the next count works them out again
            return current.names();
        }
    }

    // ---------- Tallies ----------

    /**
     * The names of the custom blocks placed somewhere on the server, loaded or not, as far as its chunks were counted.
     */
    public Set<String> placedNames() {
        Set<String> names = new HashSet<>();
        this.worlds.values().forEach(buckets -> buckets.values().forEach(tallies -> tallies.values().forEach(tally -> names.addAll(tally.names()))));
        return names;
    }

    /**
     * What is told of each chunk holding custom blocks.
     */
    @FunctionalInterface
    public interface ChunkVisitor {

        /**
         * @param blocks how many custom blocks it holds, -1 when it was never counted
         */
        void visit(World world, int chunkX, int chunkZ, int blocks);
    }

    /**
     * Goes through the chunks known to hold custom blocks, loaded or not, in the worlds that are loaded.
     */
    public void forEachChunk(ChunkVisitor visitor) {
        this.worlds.forEach((name, buckets) -> {
            World world = Bukkit.getWorld(name);
            if (world == null) {
                return;
            }
            buckets.values().forEach(bucket -> bucket.forEach((key, tally) -> {
                if (!tally.isKnown() || !tally.isEmpty()) {
                    visitor.visit(world, (int) (key >> 32), (int) key.longValue(), tally.isKnown() ? tally.all() : -1);
                }
            }));
        });
    }

    /**
     * Whether a chunk holds a custom block of one of these names, as far as it was counted.
     */
    public boolean holdsOneOf(World world, int chunkX, int chunkZ, Set<String> names) {
        Map<Long, DecorationTally> bucket = bucket(world.getName(), chunkX, chunkZ, false);
        DecorationTally tally = bucket == null ? null : bucket.get(key(chunkX, chunkZ));
        return tally != null && !Collections.disjoint(tally.names(), names);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    @Nullable
    private Map<Long, DecorationTally> bucket(String world, int chunkX, int chunkZ, boolean create) {
        long bucket = key(chunkX >> BUCKET_SHIFT, chunkZ >> BUCKET_SHIFT);
        if (create) {
            return this.worlds.computeIfAbsent(world, k -> new ConcurrentHashMap<>()).computeIfAbsent(bucket, k -> new ConcurrentHashMap<>());
        }
        Map<Long, Map<Long, DecorationTally>> buckets = this.worlds.get(world);
        return buckets == null ? null : buckets.get(bucket);
    }

    /**
     * Sets what a chunk holds. An empty tally is kept only for a chunk already listed: it is written as holding nothing.
     */
    private void set(String world, int chunkX, int chunkZ, DecorationTally tally) {
        long key = key(chunkX, chunkZ);
        if (tally.isKnown() && tally.isEmpty()) {
            Map<Long, DecorationTally> bucket = bucket(world, chunkX, chunkZ, false);
            if (bucket != null) {
                DecorationTally old = bucket.computeIfPresent(key, (k, before) -> DecorationTally.EMPTY);
                if (old != null) {
                    this.dirty = true;
                }
            }
            return;
        }
        DecorationTally old = bucket(world, chunkX, chunkZ, true).put(key, tally);
        if (!tally.equals(old)) {
            this.dirty = true;
        }
    }

    private void change(Block block, String name, int delta) {
        if (block == null || name == null) {
            return;
        }
        int chunkX = block.getX() >> 4;
        int chunkZ = block.getZ() >> 4;
        Map<Long, DecorationTally> bucket = bucket(block.getWorld().getName(), chunkX, chunkZ, delta > 0);
        if (bucket == null) {
            return;
        }
        bucket.compute(key(chunkX, chunkZ), (k, old) -> {
            if (old == null) {
                return delta > 0 ? DecorationTally.EMPTY.plus(name, delta) : null;
            }
            // an unknown chunk is read whole, this block with it
            return old.plus(name, delta);
        });
        this.dirty = true;
    }

    /**
     * A custom block of that name now stands there (placed, moved there).
     */
    public void added(Block block, String name) {
        change(block, name, 1);
    }

    /**
     * The custom block of that name is gone from there (broken, moved away, its data erased).
     */
    public void removed(Block block, String name) {
        change(block, name, -1);
    }

    /**
     * Whether a chunk holds custom blocks, or may (listed without its tally).
     */
    public boolean holdsCustomBlocks(String world, int chunkX, int chunkZ) {
        Map<Long, DecorationTally> bucket = bucket(world, chunkX, chunkZ, false);
        DecorationTally tally = bucket == null ? null : bucket.get(key(chunkX, chunkZ));
        return tally != null && (!tally.isKnown() || !tally.isEmpty());
    }

    /**
     * Every custom block of a chunk is gone (an island deleted): at once, even before a chunk not loaded is cleaned.
     */
    public void cleared(World world, int chunkX, int chunkZ) {
        set(world.getName(), chunkX, chunkZ, DecorationTally.EMPTY);
    }

    /**
     * Tallies the custom blocks of a loaded chunk from its data.
     */
    public void recount(Chunk chunk) {
        World world = chunk.getWorld();
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        DisplayRenderer renderer = this.plugin.getDisplayRenderer();
        if (renderer != null && renderer.isResetPending(world, chunkX, chunkZ)) {
            // wiped as soon as it is read: what it still holds is gone
            set(world.getName(), chunkX, chunkZ, DecorationTally.EMPTY);
            return;
        }
        set(world.getName(), chunkX, chunkZ, DecorationTally.of(ChunkData.names(chunk.getPersistentDataContainer())));
    }

    /**
     * What a chunk is known to hold, null when nothing is known of it.
     */
    @Nullable
    public DecorationTally tally(World world, int chunkX, int chunkZ) {
        Map<Long, DecorationTally> bucket = bucket(world.getName(), chunkX, chunkZ, false);
        return bucket == null ? null : bucket.get(key(chunkX, chunkZ));
    }

    /**
     * Sets what a loaded chunk holds, counted on another thread from a copy of its data, unless a block was placed or broken there since
     * the copy.
     *
     * @param before what it was known to hold when its data was copied
     * @return false when it is to be counted again
     */
    public boolean counted(World world, int chunkX, int chunkZ, @Nullable DecorationTally before, DecorationTally tally) {
        if (tally.equals(before)) {
            // as nearly always: the file of the registry said it
            return true;
        }
        if (before == null && tally.isEmpty()) {
            return true;
        }
        Map<Long, DecorationTally> bucket = bucket(world.getName(), chunkX, chunkZ, true);
        long key = key(chunkX, chunkZ);
        if (before == null ? bucket.putIfAbsent(key, tally) != null : !bucket.replace(key, before, tally)) {
            return false;
        }
        this.dirty = true;
        return true;
    }

    /**
     * A chunk that loads is counted again. One that holds data is by the renderer, which has another thread read it anyway (see
     * {@link #counted}), unless it never was: what changes there meanwhile would not be noticed.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        DecorationTally known = tally(chunk.getWorld(), chunk.getX(), chunk.getZ());
        if (chunk.getPersistentDataContainer().isEmpty() ? known == null : this.plugin.getDisplayRenderer() != null && (known == null || known.isKnown())) {
            // most chunks: no data, nothing known there
            return;
        }
        long costs = Costs.begin();
        try {
            recount(chunk);
        } catch (RuntimeException e) {
            this.plugin.getLogger().log(Level.WARNING, "Could not count the custom blocks of chunk " + chunk.getX() + " " + chunk.getZ()
                    + " in " + chunk.getWorld().getName(), e);
        } finally {
            Costs.end(Costs.Part.CHUNK_LOADS, costs);
        }
    }

    // ---------- Counting an island ----------

    /**
     * The decorations on an island: the custom blocks that count, in the chunks it spans, loaded or not.
     */
    int count(IslandArea island) {
        Set<String> names = countedNames();
        if (names.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (Map.Entry<String, Map<Long, Map<Long, DecorationTally>>> entry : this.worlds.entrySet()) {
            World world = Bukkit.getWorld(entry.getKey());
            if (world == null || !SuperiorIslands.inWorld(island.handle, world, island.minChunkX, island.minChunkZ)) {
                continue;
            }
            Map<Long, Map<Long, DecorationTally>> buckets = entry.getValue();
            for (int bucketX = island.minChunkX >> BUCKET_SHIFT; bucketX <= island.maxChunkX >> BUCKET_SHIFT; bucketX++) {
                for (int bucketZ = island.minChunkZ >> BUCKET_SHIFT; bucketZ <= island.maxChunkZ >> BUCKET_SHIFT; bucketZ++) {
                    Map<Long, DecorationTally> bucket = buckets.get(key(bucketX, bucketZ));
                    if (bucket == null) {
                        continue;
                    }
                    for (Map.Entry<Long, DecorationTally> chunk : bucket.entrySet()) {
                        long key = chunk.getKey();
                        if (island.spans((int) (key >> 32), (int) key)) {
                            total += chunk.getValue().total(names::contains);
                        }
                    }
                }
            }
        }
        return total;
    }

    /**
     * The decorations on the island of a player, online or not ({@code %customblock_ile_decorations%}); 0 without an
     * island or without SuperiorSkyblock2.
     */
    public int islandCountOf(UUID player) {
        if (!this.skyblock || player == null) {
            return 0;
        }
        try {
            IslandArea island = SuperiorIslands.of(player);
            return island == null ? 0 : count(island);
        } catch (RuntimeException | LinkageError e) {
            return 0;
        }
    }

    /**
     * The island a decoration of that name placed there by that player falls under the limit of; null when no limit
     * applies (no limit set, a block that does not count, the bypass permission, outside any island, the spawn).
     */
    @Nullable
    private IslandArea limited(Player player, Location location, String name) {
        if (!this.skyblock || DecorationRules.noLimit(this.limitText) || name == null || !countedNames().contains(name)
                || player.hasPermission(BYPASS)) {
            return null;
        }
        IslandArea island;
        try {
            island = SuperiorIslands.at(location);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
        return island == null || island.spawn ? null : island;
    }

    /**
     * The limit of an island, or -1 for none (an option that does not read as a whole number of 0 or more).
     *
     * @param kept whether a limit read less than a second ago will do
     */
    int limitOf(IslandArea island, boolean kept) {
        String text = this.limitText;
        if (DecorationRules.noLimit(text)) {
            return -1;
        }
        long now = System.nanoTime();
        if (kept) {
            KeptLimit last = this.limits.get(island.id);
            if (last != null && last.text().equals(text) && now - last.until() < 0) {
                return last.limit();
            }
        }
        String resolved = text;
        if (text.indexOf('%') >= 0 && this.placeholders && island.owner != null) {
            try {
                resolved = PlaceholderAPI.setPlaceholders(island.owner, text);
            } catch (RuntimeException | LinkageError e) {
                resolved = String.valueOf(e);
            }
        }
        int limit = DecorationRules.readLimit(resolved);
        if (limit == DecorationRules.UNREADABLE) {
            warn(text, resolved, island);
            limit = -1;
        }
        this.limits.put(island.id, new KeptLimit(text, limit, now + LIMIT_KEPT_NANOS));
        return limit;
    }

    private void warn(String text, String resolved, IslandArea island) {
        if (this.warned.size() < WARNINGS_MAX && this.warned.add(text + '\u0000' + resolved)) {
            String owner = island.owner == null ? null : island.owner.getName();
            this.plugin.getLogger().warning("config.yml, island-decoration-limit: \"" + text + "\" gives \"" + resolved + "\" for the island of "
                    + (owner == null ? island.id.toString() : owner) + ", a whole number of 0 or more is expected. No limit for this island.");
        }
    }

    /**
     * Places a custom block a player placed, unless the island it is on already has as many decorations as its limit:
     * the player is then told so (message and sound) and nothing is placed. The count and the placement are made
     * together for one island, so that two players placing at once cannot both take its last place.
     *
     * @return false when the limit refused it
     */
    public boolean placeWithinLimit(Player player, Location location, String name, Runnable placement) {
        IslandArea island = limited(player, location, name);
        if (island == null) {
            placement.run();
            return true;
        }
        synchronized (this.locks[Math.floorMod(island.id.hashCode(), LOCKS)]) {
            int limit = limitOf(island, false);
            if (limit >= 0) {
                int count = count(island);
                if (count >= limit) {
                    refuse(player, count, limit);
                    return false;
                }
            }
            placement.run();
            return true;
        }
    }

    /**
     * Whether the limit would refuse that placement, without telling the player: the outline of the placement preview.
     */
    public boolean wouldRefuse(Player player, Location location, String name) {
        IslandArea island = limited(player, location, name);
        if (island == null) {
            return false;
        }
        int limit = limitOf(island, true);
        return limit >= 0 && count(island) >= limit;
    }

    private void refuse(Player player, int count, int limit) {
        String message = StringMessagesValue.ISLAND_DECORATION_LIMIT_REACHED;
        if (message != null && !message.isBlank()) {
            sendWithCommands(player, message.replace("{nombre}", String.valueOf(count)).replace("{limite}", String.valueOf(limit)),
                    StringMessagesValue.ISLAND_DECORATION_LIMIT_COMMAND_HOVER);
        }
        String name = this.sound;
        if (name == null || name.isBlank() || name.equalsIgnoreCase("none")) {
            return;
        }
        Sound sound = Sounds.byName(name);
        if (sound != null) {
            player.playSound(player.getLocation(), sound, 1f, 1f);
        } else {
            // a Minecraft key (block.note_block.bass) rather than a Bukkit name
            player.playSound(player.getLocation(), name.trim().toLowerCase(Locale.ROOT), 1f, 1f);
        }
    }

    /**
     * Sends a message whose {@code [/command]} parts are commands the player runs by clicking them (shown without the
     * brackets, the hover text telling so).
     */
    static void sendWithCommands(Player player, String message, @Nullable String hover) {
        Matcher matcher = COMMAND.matcher(message);
        if (!matcher.find()) {
            ChatUtil.sendMessage(player, message);
            return;
        }
        matcher.reset();
        List<BaseComponent> parts = new ArrayList<>();
        String colors = "";
        int last = 0;
        while (matcher.find()) {
            String before = colors + ChatUtil.color(message.substring(last, matcher.start()));
            Collections.addAll(parts, TextComponent.fromLegacyText(before));
            colors = ChatColor.getLastColors(before);
            String command = matcher.group(1);
            ClickEvent click = new ClickEvent(ClickEvent.Action.RUN_COMMAND, command);
            HoverEvent shown = hover == null || hover.isBlank() ? null
                    : new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(ChatUtil.color(hover.replace("{commande}", command)))));
            for (BaseComponent part : TextComponent.fromLegacyText(colors + command)) {
                part.setClickEvent(click);
                if (shown != null) {
                    part.setHoverEvent(shown);
                }
                parts.add(part);
            }
            last = matcher.end();
        }
        Collections.addAll(parts, TextComponent.fromLegacyText(colors + ChatUtil.color(message.substring(last))));
        player.spigot().sendMessage(parts.toArray(new BaseComponent[0]));
    }

    // ---------- The file ----------

    private Path registryPath() {
        return this.plugin.getDataFolder().toPath().resolve(REGISTRY_FILE);
    }

    /**
     * Reads the file of the chunks: their tallies are kept here, and each line is handed to the renderer (its key and
     * whether the chunk waits to be wiped).
     */
    public void readRegistry(BiConsumer<String, Boolean> registry) {
        this.registryRead = true;
        Path path = registryPath();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(path)) {
                ChunkRegistryLine parsed = ChunkRegistryLine.parse(line);
                if (parsed == null) {
                    continue;
                }
                registry.accept(parsed.key(), parsed.reset());
                DecorationTally tally = parsed.tally();
                if (!parsed.isChunk() || parsed.reset() || tally == null) {
                    continue;
                }
                Map<Long, DecorationTally> bucket = bucket(parsed.world(), parsed.x(), parsed.z(), true);
                // a line counted wins over the same chunk listed without its tally
                bucket.merge(key(parsed.x(), parsed.z()), tally, (before, next) -> next.isKnown() ? next : before);
            }
        } catch (IOException e) {
            this.plugin.getLogger().log(Level.WARNING, "Could not read " + REGISTRY_FILE, e);
        }
    }

    public boolean isDirty() {
        return this.dirty;
    }

    /**
     * The lines of the file: each chunk the renderer lists (with its tally when known), and each chunk holding custom
     * blocks it does not list.
     */
    List<String> lines(Map<String, Boolean> registry) {
        Map<String, DecorationTally> tallies = new LinkedHashMap<>();
        this.worlds.forEach((world, buckets) -> buckets.values().forEach(bucket -> bucket.forEach((key, tally) ->
                tallies.put(ChunkRegistryLine.key(world, (int) (key >> 32), (int) key.longValue()), tally))));
        return ChunkRegistryLine.fileLines(tallies, registry);
    }

    /**
     * Writes the file soon, off the main thread.
     */
    public void saveSoon(Map<String, Boolean> registry) {
        this.dirty = false;
        if (this.saveQueued.compareAndSet(false, true)) {
            Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
                this.saveQueued.set(false);
                write(registry);
            });
        }
    }

    /**
     * Writes the file now: the plugin is being disabled.
     */
    public void saveNow(Map<String, Boolean> registry) {
        this.dirty = false;
        write(registry);
    }

    private void write(Map<String, Boolean> registry) {
        // one write at a time, each from the state at its own time: the last one written is the newest
        synchronized (this.writeLock) {
            Path path = registryPath();
            try {
                List<String> lines = lines(registry);
                Files.createDirectories(path.getParent());
                Path temporary = path.resolveSibling(REGISTRY_FILE + ".tmp");
                Files.write(temporary, lines);
                Files.move(temporary, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException e) {
                this.plugin.getLogger().log(Level.WARNING, "Could not write " + REGISTRY_FILE, e);
            }
        }
    }

    // ---------- Start ----------

    /**
     * Starts the counting: the chunks loaded now, while the server starts, are tallied, the others will be as they load. Those of the
     * file never tallied are read, a few at a time, from the first tick on.
     */
    public void start() {
        if (!this.registryRead) {
            // no renderer on this server: the file is this class's alone
            readRegistry((chunk, reset) -> {
            });
            Bukkit.getScheduler().runTaskTimer(this.plugin, () -> {
                if (this.dirty) {
                    saveSoon(Map.of());
                }
            }, 20L, 20L);
        }
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                if (!chunk.getPersistentDataContainer().isEmpty() || holdsCustomBlocks(world.getName(), chunk.getX(), chunk.getZ())) {
                    recount(chunk);
                }
            }
        }
        Bukkit.getScheduler().runTask(this.plugin, this::beginReading);
    }

    private void beginReading() {
        Deque<Object[]> unknown = new ArrayDeque<>();
        int[] elsewhere = {0};
        this.worlds.forEach((world, buckets) -> {
            World loadedWorld = Bukkit.getWorld(world);
            boolean islands = loadedWorld != null && isIslandsWorld(loadedWorld);
            buckets.values().forEach(bucket -> bucket.forEach((key, tally) -> {
                if (tally.isKnown()) {
                    return;
                }
                if (islands) {
                    unknown.add(new Object[]{world, (int) (key >> 32), (int) key.longValue()});
                } else {
                    // no island there: tallied when it next loads
                    elsewhere[0]++;
                }
            }));
        });
        Reader reader = new Reader(unknown, elsewhere[0]);
        this.reading = Bukkit.getScheduler().runTaskTimer(this.plugin, reader, 1L, 1L);
    }

    private boolean isIslandsWorld(World world) {
        if (!this.skyblock) {
            return false;
        }
        try {
            return SuperiorIslands.islandsWorld(world);
        } catch (RuntimeException | LinkageError e) {
            return true;
        }
    }

    /**
     * What reads the saved data of chunks without loading them, checked on a world of the server; null when the server
     * has none (told once in the log).
     */
    @Nullable
    private ChunkDataReader dataReader(String worldName) {
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return null;
        }
        ChunkDataReader reader = new ChunkDataReader(this.plugin.getName().toLowerCase(Locale.ROOT), CustomBlockKey.NAME.toString());
        String problem = reader.check(world);
        if (problem != null) {
            this.plugin.getLogger().info("Island decoration counts: the chunks never counted are loaded to be read, two at a time ("
                    + problem + ")");
            return null;
        }
        return reader;
    }

    /**
     * Sets what a chunk read from its saved data holds, unless it was counted meanwhile: loaded since, its own data,
     * changed after the save that was read, wins.
     */
    private void settle(String world, int chunkX, int chunkZ, DecorationTally tally) {
        Map<Long, DecorationTally> bucket = bucket(world, chunkX, chunkZ, false);
        if (bucket != null && bucket.replace(key(chunkX, chunkZ), DecorationTally.UNKNOWN, tally)) {
            this.dirty = true;
        }
    }

    private boolean isUnknown(String world, int chunkX, int chunkZ) {
        Map<Long, DecorationTally> bucket = bucket(world, chunkX, chunkZ, false);
        DecorationTally tally = bucket == null ? null : bucket.get(key(chunkX, chunkZ));
        return tally != null && !tally.isKnown();
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static CompletableFuture<Chunk> loadAsync(World world, int chunkX, int chunkZ) {
        if (CHUNK_AT_ASYNC == null) {
            return null;
        }
        try {
            return (CompletableFuture<Chunk>) CHUNK_AT_ASYNC.invoke(world, chunkX, chunkZ, false);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private static Method chunkAtAsync() {
        try {
            return World.class.getMethod("getChunkAtAsync", int.class, int.class, boolean.class);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    /**
     * Reads, from the first tick on, the saved data of the chunks of the file never tallied (16 at a time, on the server's
     * input/output threads, the chunks left unloaded; loaded two at a time on a server that cannot) and tallies them; then says so
     * in the log.
     */
    private final class Reader implements Runnable {
        private final Deque<Object[]> unknown;
        private final int elsewhere;
        private final int toRead;
        /**
         * What reads the saved data of a chunk without loading it, or null where the server has none: the chunks are
         * then loaded, two at a time.
         */
        @Nullable
        private final ChunkDataReader data;
        private final long begun = System.nanoTime();
        private final AtomicInteger inFlight = new AtomicInteger();
        private final AtomicInteger read = new AtomicInteger();
        private final AtomicInteger failed = new AtomicInteger();
        private final AtomicBoolean failureTold = new AtomicBoolean();
        private int skipped;
        private int ticks;
        private long readNanos = -1;

        Reader(Deque<Object[]> unknown, int elsewhere) {
            this.unknown = unknown;
            this.elsewhere = elsewhere;
            this.toRead = unknown.size();
            this.data = unknown.isEmpty() ? null : dataReader((String) unknown.peek()[0]);
        }

        private void failure(Throwable error) {
            if (this.failureTold.compareAndSet(false, true)) {
                IslandDecorations.this.plugin.getLogger().log(Level.WARNING, "Could not read the custom blocks of a chunk never counted"
                        + " (it is counted when it next loads)", error);
            }
        }

        @Override
        public void run() {
            long costs = Costs.begin();
            try {
                read();
            } finally {
                Costs.end(Costs.Part.COUNTS, costs);
            }
        }

        private void read() {
            this.ticks++;
            while (!this.unknown.isEmpty() && this.inFlight.get() < READS_IN_FLIGHT) {
                Object[] next = this.unknown.poll();
                String worldName = (String) next[0];
                int chunkX = (int) next[1];
                int chunkZ = (int) next[2];
                if (!isUnknown(worldName, chunkX, chunkZ)) {
                    // loaded and tallied meanwhile
                    this.read.incrementAndGet();
                    continue;
                }
                World world = Bukkit.getWorld(worldName);
                if (world == null) {
                    this.skipped++;
                    continue;
                }
                if (world.isChunkLoaded(chunkX, chunkZ)) {
                    recount(world.getChunkAt(chunkX, chunkZ));
                    this.read.incrementAndGet();
                    continue;
                }
                if (this.data != null) {
                    // its saved data read off the main thread, the chunk left unloaded
                    this.inFlight.incrementAndGet();
                    this.data.read(world, chunkX, chunkZ).whenComplete((tally, error) -> {
                        try {
                            if (error == null) {
                                // nothing saved there any more: it holds nothing
                                settle(worldName, chunkX, chunkZ, tally == null ? DecorationTally.EMPTY : tally);
                                this.read.incrementAndGet();
                            } else {
                                this.failed.incrementAndGet();
                                failure(error);
                            }
                        } finally {
                            this.inFlight.decrementAndGet();
                        }
                    });
                    continue;
                }
                if (this.inFlight.get() >= LOADS_IN_FLIGHT) {
                    this.unknown.addFirst(next);
                    break;
                }
                CompletableFuture<Chunk> loading = loadAsync(world, chunkX, chunkZ);
                if (loading == null) {
                    // no loading off the main thread on this server: tallied when it next loads
                    this.skipped++;
                    continue;
                }
                this.inFlight.incrementAndGet();
                loading.whenComplete((chunk, error) -> {
                    try {
                        if (chunk != null) {
                            recount(chunk);
                            this.read.incrementAndGet();
                        } else if (error == null) {
                            settle(worldName, chunkX, chunkZ, DecorationTally.EMPTY);
                            this.read.incrementAndGet();
                        } else {
                            this.failed.incrementAndGet();
                            failure(error);
                        }
                    } catch (RuntimeException e) {
                        this.failed.incrementAndGet();
                        failure(e);
                    } finally {
                        this.inFlight.decrementAndGet();
                    }
                });
            }
            if (!this.unknown.isEmpty() || this.inFlight.get() > 0) {
                return;
            }
            if (this.readNanos < 0) {
                this.readNanos = System.nanoTime() - this.begun;
            }
            if (IslandDecorations.this.counted == Counted.NONE && this.ticks < FILES_WAIT_TICKS && hasTallies()) {
                // the block files are still being read: the line waits for them
                return;
            }
            if (IslandDecorations.this.reading != null) {
                IslandDecorations.this.reading.cancel();
                IslandDecorations.this.reading = null;
            }
            Bukkit.getScheduler().runTaskAsynchronously(IslandDecorations.this.plugin, this::tell);
        }

        private void tell() {
            Set<String> names = countedNames();
            int chunks = 0;
            int decorations = 0;
            for (Map<Long, Map<Long, DecorationTally>> buckets : IslandDecorations.this.worlds.values()) {
                for (Map<Long, DecorationTally> bucket : buckets.values()) {
                    for (DecorationTally tally : bucket.values()) {
                        if (tally.isKnown() && !tally.isEmpty()) {
                            chunks++;
                            decorations += tally.total(names::contains);
                        }
                    }
                }
            }
            StringBuilder line = new StringBuilder("Island decoration counts ready: ").append(chunks).append(" chunks, ")
                    .append(decorations).append(" decorations (");
            line.append(this.read.get()).append(" of ").append(this.toRead).append(" chunks never counted read in ")
                    .append(String.format(Locale.ROOT, "%.1f", this.readNanos / 1e9)).append(" s");
            if (this.failed.get() + this.skipped > 0) {
                line.append(", ").append(this.failed.get() + this.skipped).append(" could not be read");
            }
            if (this.elsewhere > 0) {
                line.append(", ").append(this.elsewhere).append(" outside the island worlds left to their next load");
            }
            IslandDecorations.this.plugin.getLogger().info(line.append(')').toString());
        }
    }

    private boolean hasTallies() {
        for (Map<Long, Map<Long, DecorationTally>> buckets : this.worlds.values()) {
            for (Map<Long, DecorationTally> bucket : buckets.values()) {
                if (!bucket.isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------- From anywhere in the plugin ----------

    @Nullable
    private static IslandDecorations instance() {
        BlockDisplayCreator plugin = BlockDisplayCreator.getInstance();
        return plugin == null ? null : plugin.getIslandDecorations();
    }

    /**
     * See {@link #added(Block, String)}: does nothing before the plugin is enabled.
     */
    public static void addedAt(@Nullable Block block, @Nullable String name) {
        IslandDecorations decorations = instance();
        if (decorations != null && block != null && name != null) {
            decorations.added(block, name);
        }
    }

    /**
     * See {@link #removed(Block, String)}: does nothing before the plugin is enabled.
     */
    public static void removedAt(@Nullable Block block, @Nullable String name) {
        IslandDecorations decorations = instance();
        if (decorations != null && block != null && name != null) {
            decorations.removed(block, name);
        }
    }

    /**
     * Registers {@code %customblock_ile_decorations%} with PlaceholderAPI, when it is there.
     */
    public void registerPlaceholders() {
        if (!this.placeholders) {
            return;
        }
        try {
            DecorationPlaceholders expansion = new DecorationPlaceholders(this, this.plugin.getReducedEffects(), this.plugin.getDescription().getVersion());
            expansion.register();
            this.registeredPlaceholders = expansion::unregister;
        } catch (RuntimeException | LinkageError e) {
            this.plugin.getLogger().log(Level.WARNING, "Could not register the PlaceholderAPI placeholders", e);
        }
    }

    /**
     * Takes the placeholders away from PlaceholderAPI, which would keep them once the plugin has stopped.
     */
    public void unregisterPlaceholders() {
        if (this.registeredPlaceholders != null) {
            this.registeredPlaceholders.run();
            this.registeredPlaceholders = null;
        }
    }

    @Nullable
    private Runnable registeredPlaceholders;
}
