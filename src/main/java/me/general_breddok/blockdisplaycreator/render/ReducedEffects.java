package me.general_breddok.blockdisplaycreator.render;

import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The players who asked for fewer effects ({@code /bdc effects reduce <player>}, {@code full} for all of them again): a
 * lighter game on a small computer or a slow connection.
 * <ul>
 *     <li>The loops of the models are not sent to them: each model stays as it is at rest. A loop that carries a content
 *     (the lines of a character, one after the other: see {@link DisplayModel#carriesContent}) goes on.</li>
 *     <li>The models are sent to them from less far ({@code reduced-effects-distance} in config.yml), never less than
 *     {@link #FLOOR} blocks: who they talk to and what they open is always there.</li>
 * </ul>
 * What a player sets off (a click, an opening, coming close to a character) plays in full, as do the sounds. The others see
 * no difference. The choice is kept with the player.
 */
public final class ReducedEffects implements Listener {

    /**
     * The blocks within which a model is always sent, whatever the share of its distance: well beyond the reach of a click
     * and the distance a character looks at a player from.
     */
    static final int FLOOR = 16;
    static final double DEFAULT_SHARE = 0.5;

    private final BlockDisplayCreator plugin;
    private final NamespacedKey key;
    /**
     * Those online. Read from any thread (the placeholder).
     */
    private final Set<UUID> players = ConcurrentHashMap.newKeySet();
    private volatile double share = DEFAULT_SHARE;

    public ReducedEffects(BlockDisplayCreator plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "reduced-effects");
    }

    /**
     * Follows the players who come and go; those already online too.
     */
    public void start() {
        this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
        this.plugin.getServer().getOnlinePlayers().forEach(this::read);
    }

    /**
     * Whether a player asked for fewer effects; false for one who is not online.
     */
    public boolean isReduced(UUID player) {
        return this.players.contains(player);
    }

    /**
     * Gives a player fewer effects, or all of them again: applied at once and kept with him.
     */
    public void set(Player player, boolean reduced) {
        if (reduced) {
            player.getPersistentDataContainer().set(this.key, PersistentDataType.BYTE, (byte) 1);
        } else {
            player.getPersistentDataContainer().remove(this.key);
        }
        apply(player, reduced);
    }

    private void apply(Player player, boolean reduced) {
        if (reduced) {
            this.players.add(player.getUniqueId());
        } else {
            this.players.remove(player.getUniqueId());
        }
        if (this.plugin.getDisplayRenderer() != null) {
            this.plugin.getDisplayRenderer().effects(player, reduced);
        }
    }

    private void read(Player player) {
        apply(player, player.getPersistentDataContainer().has(this.key, PersistentDataType.BYTE));
    }

    // before the plugins that ask for the placeholder as he joins
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        read(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        this.players.remove(event.getPlayer().getUniqueId());
    }

    /**
     * Reads {@code reduced-effects-distance}: at start and at each {@code /bdc reload}. Something else than a number from 0
     * to 1 leaves the last good one.
     */
    public void reloadSettings() {
        Object value = this.plugin.getYamlConfiguration().get("reduced-effects-distance");
        double read;
        try {
            read = value == null ? DEFAULT_SHARE : Double.parseDouble(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            // told with the other options of the wrong kind
            return;
        }
        if (read >= 0 && read <= 1) {
            this.share = read;
        } else {
            this.plugin.getLogger().warning("config.yml, reduced-effects-distance: must be from 0 to 1, not " + value + ". " + this.share + " is used");
        }
    }

    /**
     * From how far, in blocks, a model sent to the others from {@code blocks} is sent to a player with reduced effects.
     */
    int distance(int blocks) {
        return distance(blocks, this.share);
    }

    static int distance(int blocks, double share) {
        return Math.min(blocks, Math.max(FLOOR, (int) Math.round(blocks * share)));
    }
}
