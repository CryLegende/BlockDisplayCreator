package me.general_breddok.blockdisplaycreator.render;

import com.jeff_media.customblockdata.CustomBlockData;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.common.BDCDependentPluginsManager;
import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockConfigStorage;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockRotation;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockKey;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockPermissions;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockPlaceSettings;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockService;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockStageSettings;
import me.general_breddok.blockdisplaycreator.data.yaml.Booleans;
import me.general_breddok.blockdisplaycreator.file.config.value.BooleanConfigValue;
import me.general_breddok.blockdisplaycreator.file.config.value.LongConfigValue;
import me.general_breddok.blockdisplaycreator.permission.DefaultPermissions;
import me.general_breddok.blockdisplaycreator.rotation.BlockRotation;
import me.general_breddok.blockdisplaycreator.rotation.EntityRotation;
import me.general_breddok.blockdisplaycreator.util.Costs;
import me.general_breddok.blockdisplaycreator.world.WorldSelection;
import me.general_breddok.blockdisplaycreator.world.guard.WGRegionAccessChecker;
import me.general_breddok.blockdisplaycreator.world.guard.WGRegionFlags;
import me.general_breddok.blockdisplaycreator.world.skyblock.superior.SSBIslandAccessChecker;
import me.general_breddok.blockdisplaycreator.world.skyblock.superior.SSBIslandPrivileges;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Shows a player holding the item of a custom block that block where a right click would place it, before he places
 * it: its model at rest, outlined, sent to him alone, standing and turned exactly as the placement would put it (the
 * same block, the same face, the same snapped yaw). The outline is red where the placement would be refused (a region
 * or an island he may not build on, a permission he lacks, a full chunk, a block in the way).
 * <p>
 * Nothing is shown when the click would do something else: he aims at no block within his reach, at an entity
 * closer than the block (a click box, a mob, a frame), at a block that opens (a chest) without sneaking, or at a
 * custom block already placed there. Bedrock players see none (their client draws no outline: the model would look
 * placed). Its options are in config.yml ({@code placement-preview}).
 * <p>
 * Runs on the main thread, every tick, for the players holding such an item, and only when they moved or turned (a
 * still one is aimed for again every half second); the others are looked at every half second, or at once when
 * an event says their hand changed, and cost a comparison while it holds the same thing. Packets go only to the
 * player concerned, only when what he aims at changes: entities teleported to the new place, created again only on
 * a change of model, of floor to wall, or a move of more than a few blocks.
 */
final class PlacementPreview implements Listener {

    /**
     * Ticks a held item is taken to stay the same custom block while the slot, the material and the amount do not
     * change: the item's data is read again after that.
     */
    private static final int ITEM_PERIOD = 10;
    /**
     * Ticks the same stack of the server is taken to stay the same custom block: reading an item's data copies it
     * all, so it is read again only when the stack held is another one, or after that long (a plugin may change an
     * item where it lies).
     */
    private static final int SAME_STACK_PERIOD = 100;
    /**
     * Ticks between two checks of whether a placement shown would still be refused (or allowed) where it stands.
     */
    private static final int ACCESS_PERIOD = 20;
    /**
     * How many blocks a player aimed at lately keep what was found there: a look sweeping to and fro asks again only
     * for the blocks it had not passed over.
     */
    private static final int CHECKS_KEPT = 8;
    /**
     * Ticks the number of entities in a chunk is taken to stay the same.
     */
    private static final int CHUNK_PERIOD = 40;
    /**
     * Ticks between two looks at the hand of a player holding nothing worth a preview: sooner when he changes the
     * item held (an event tells).
     */
    private static final int IDLE_PERIOD = 10;
    /**
     * Ticks a player holding a custom block who moved neither his eyes nor his look is left as he was shown: an
     * entity may come in front of him, a block may change.
     */
    private static final int STILL_PERIOD = 10;
    /**
     * Ticks at least between two moves of a preview: it glides over them, and a look sweeping fast costs half.
     */
    private static final int MOVE_PERIOD = 2;
    /**
     * Beyond this many blocks from where it was, a preview is created again where it goes rather than teleported: a
     * client forgets the entities of chunks it unloads.
     */
    private static final double FAR = 8;
    private static final byte GLOWING = 0x40;

    private final BlockDisplayCreator plugin;
    private final DisplayRenderer renderer;
    private final NmsBridge nms;
    /**
     * By player, what his hand held when last looked at, and his preview. Main thread only.
     */
    private final Map<UUID, Hand> hands = new HashMap<>();
    /**
     * False only when no hand holds a custom block: set whenever one is read in a hand, worked out afresh from
     * {@link #hands} every {@link #IDLE_PERIOD} ticks. While false, the players not due for a look this tick are passed
     * by without looking their hand up. Main thread only.
     */
    private boolean anyHolder = true;
    /**
     * The players whose client dropped every entity (respawn, other world) or who left: told by events, which a
     * server ticking worlds in parallel fires on their threads.
     */
    private final Set<UUID> cleared = ConcurrentHashMap.newKeySet();
    private final Set<UUID> gone = ConcurrentHashMap.newKeySet();
    /**
     * The players whose hand may hold something else since they were last looked at.
     */
    private final Set<UUID> handChanged = ConcurrentHashMap.newKeySet();
    private final Location here = new Location(null, 0, 0, 0);
    private int tick;
    private boolean reported;

    /**
     * Whether config.yml may have been read again since its options were taken.
     */
    private boolean optionsChanged = true;
    private boolean enabled = true;
    private int color = 0xFFFFFF;
    private int refusedColor = 0xFF4040;
    private int glide = 2;
    private String bedrockPrefix = ".";

    @Nullable
    private final Attribute blockRange;
    @Nullable
    private final Attribute entityRange;

    /**
     * What a player held and what he is shown.
     */
    private static final class Hand {
        int slot = -1;
        Material type;
        int amount;
        int readAt;
        /**
         * The stack of the server read last, null when it could not be told.
         */
        @Nullable
        Object stack;
        /**
         * The custom block of the item held, null for another item.
         */
        @Nullable
        String name;
        @Nullable
        AbstractCustomBlock definition;
        /**
         * The model the preview is shown with, and where it stands, null while nothing is shown.
         */
        @Nullable
        DisplayModel model;
        @Nullable
        PlacedDisplay shown;
        /**
         * Whether it is shown in the colour of a refused placement.
         */
        boolean refused;
        /**
         * What was found at the block aimed at: a custom block already there, a placement refused.
         */
        boolean occupied;
        boolean blockRefused;
        /**
         * The blocks checked lately (packed position, world), when, and what was found there.
         */
        final long[] checkedKeys = new long[CHECKS_KEPT];
        final World[] checkedWorlds = new World[CHECKS_KEPT];
        final int[] checkedAt = new int[CHECKS_KEPT];
        final boolean[] checkedOccupied = new boolean[CHECKS_KEPT];
        final boolean[] checkedRefused = new boolean[CHECKS_KEPT];
        int nextCheck;
        /**
         * The face and the yaw the preview shown was placed with.
         */
        @Nullable
        BlockFace shownFace;
        float shownDirection;
        /**
         * Where his eyes were and where he looked when he was last aimed for, how he stood, and when.
         */
        double seenX = Double.NaN;
        double seenY;
        double seenZ;
        float seenYaw;
        float seenPitch;
        boolean seenSneaking;
        @Nullable
        GameMode seenMode;
        int aimedAt = Integer.MIN_VALUE / 2;
        /**
         * When the preview was last sent somewhere.
         */
        int movedAt = Integer.MIN_VALUE / 2;
        /**
         * The chunk counted last, and its entities.
         */
        long chunk = Long.MIN_VALUE;
        int chunkCountedAt;
        long chunkEntities;
    }

    PlacementPreview(BlockDisplayCreator plugin, DisplayRenderer renderer, NmsBridge nms) {
        this.plugin = plugin;
        this.renderer = renderer;
        this.nms = nms;
        this.blockRange = attribute("block_interaction_range");
        this.entityRange = attribute("entity_interaction_range");
    }

    @Nullable
    private static Attribute attribute(String key) {
        try {
            return Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key));
        } catch (RuntimeException | LinkageError e) {
            // older servers: the reach of their game mode
            return null;
        }
    }

    // ---------- Options ----------

    private void refresh() {
        if (!this.optionsChanged) {
            return;
        }
        this.optionsChanged = false;
        int colorBefore = this.color;
        int refusedBefore = this.refusedColor;
        int glideBefore = this.glide;
        this.enabled = Booleans.of(this.plugin.getYamlConfiguration().get("placement-preview.enabled"), true);
        this.color = color("placement-preview.color", 0xFFFFFF);
        this.refusedColor = color("placement-preview.refused-color", 0xFF4040);
        Object glide = this.plugin.getYamlConfiguration().get("placement-preview.glide");
        try {
            this.glide = glide == null ? 2 : Math.max(0, Math.min(20, (int) Math.round(Double.parseDouble(String.valueOf(glide).trim()))));
        } catch (NumberFormatException e) {
            this.glide = 2;
        }
        Object prefix = this.plugin.getYamlConfiguration().get("placement-preview.bedrock-prefix");
        this.bedrockPrefix = prefix == null ? "." : String.valueOf(prefix);
        if (this.color != colorBefore || this.refusedColor != refusedBefore || this.glide != glideBefore) {
            // those shown were given the ones of before
            clear();
        }
    }

    private int color(String path, int fallback) {
        Object value = this.plugin.getYamlConfiguration().get(path);
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value).trim();
        if (text.startsWith("#")) {
            text = text.substring(1);
        }
        try {
            return Integer.parseInt(text, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ---------- Every tick ----------

    /**
     * What the previews cost since {@link #stats()} was last asked: the time of their ticks, the players holding a
     * custom block looked at, and the packets sent.
     */
    private long statNanos;
    private long statTicks;
    private long statHolders;
    private long statPackets;
    private long statAims;
    private long statAimNanos;

    /**
     * What the previews cost since this was last asked, for {@code /bdc animation stats}.
     */
    String stats() {
        long ticks = Math.max(1, this.statTicks);
        String text = String.format(java.util.Locale.ROOT, "placement previews %.1f µs a tick over %d ticks, %.1f player(s) holding a custom block a tick (%.1f µs each), %.2f aims a tick (%.1f µs each), %.2f packet bundles a tick",
                this.statNanos / 1000.0 / ticks, this.statTicks, this.statHolders / (double) ticks,
                this.statHolders == 0 ? 0.0 : this.statNanos / 1000.0 / this.statHolders, this.statAims / (double) ticks,
                this.statAims == 0 ? 0.0 : this.statAimNanos / 1000.0 / this.statAims, this.statPackets / (double) ticks);
        this.statAims = 0;
        this.statAimNanos = 0;
        this.statNanos = 0;
        this.statTicks = 0;
        this.statHolders = 0;
        this.statPackets = 0;
        return text;
    }

    void tick() {
        long costs = Costs.begin();
        long start = System.nanoTime();
        try {
            work();
        } finally {
            this.statNanos += System.nanoTime() - start;
            this.statTicks++;
            Costs.end(Costs.Part.PREVIEWS, costs);
        }
    }

    private void work() {
        this.tick++;
        for (UUID id : this.gone) {
            this.gone.remove(id);
            this.cleared.remove(id);
            this.hands.remove(id);
        }
        refresh();
        if (!this.enabled || !this.renderer.isActive()) {
            if (!this.hands.isEmpty()) {
                clear();
            }
            return;
        }
        for (UUID id : this.cleared) {
            this.cleared.remove(id);
            Hand hand = this.hands.get(id);
            if (hand != null) {
                // the client has none of its entities any more
                hand.shown = null;
                hand.model = null;
                hand.aimedAt = Integer.MIN_VALUE / 2;
            }
        }
        if (this.tick % IDLE_PERIOD == 0) {
            boolean any = false;
            for (Hand held : this.hands.values()) {
                if (held.name != null) {
                    any = true;
                    break;
                }
            }
            this.anyHolder = any;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean due = Math.floorMod(this.tick + player.getEntityId(), IDLE_PERIOD) == 0;
            if (!due && !this.anyHolder && this.handChanged.isEmpty()) {
                // nobody holds a custom block and nothing changed in his hand: nothing to look up
                continue;
            }
            Hand hand = this.hands.get(player.getUniqueId());
            if ((hand == null || hand.name == null) && !due
                    && (this.handChanged.isEmpty() || !this.handChanged.remove(player.getUniqueId()))) {
                continue;
            }
            if (hand != null && hand.name != null) {
                this.statHolders++;
            }
            try {
                update(player, hand);
            } catch (RuntimeException e) {
                if (!this.reported) {
                    this.reported = true;
                    this.plugin.getLogger().log(Level.WARNING, "Could not show the placement preview of " + player.getName(), e);
                }
                Hand broken = this.hands.get(player.getUniqueId());
                if (broken != null) {
                    hide(player, broken);
                }
            }
        }
    }

    private void update(Player player, @Nullable Hand hand) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item == null || item.getType().isAir()) {
            if (hand != null) {
                hide(player, hand);
                this.hands.remove(player.getUniqueId());
            }
            return;
        }
        if (hand == null) {
            hand = new Hand();
            this.hands.put(player.getUniqueId(), hand);
        }
        read(player, item, hand);
        if (hand.name == null || hand.definition == null) {
            hide(player, hand);
            return;
        }
        if (hand.shown != null && this.tick - hand.movedAt < MOVE_PERIOD && this.tick >= hand.movedAt) {
            // it moved a moment ago: where he looks now is taken next tick
            return;
        }
        if (still(player, hand)) {
            return;
        }
        long start = System.nanoTime();
        Aim aim = aim(player, hand);
        if (aim == null) {
            hide(player, hand);
        } else {
            show(player, hand, aim);
        }
        this.statAims++;
        this.statAimNanos += System.nanoTime() - start;
    }

    /**
     * Whether the player stands and looks as when he was last aimed for, a short while ago: what he is shown stays.
     */
    private boolean still(Player player, Hand hand) {
        Location at = player.getLocation(this.here);
        boolean sneaking = player.isSneaking();
        GameMode mode = player.getGameMode();
        if (at.getX() == hand.seenX && at.getY() == hand.seenY && at.getZ() == hand.seenZ && at.getYaw() == hand.seenYaw
                && at.getPitch() == hand.seenPitch && sneaking == hand.seenSneaking && mode == hand.seenMode
                && this.tick - hand.aimedAt < STILL_PERIOD && this.tick >= hand.aimedAt) {
            return true;
        }
        hand.seenX = at.getX();
        hand.seenY = at.getY();
        hand.seenZ = at.getZ();
        hand.seenYaw = at.getYaw();
        hand.seenPitch = at.getPitch();
        hand.seenSneaking = sneaking;
        hand.seenMode = mode;
        hand.aimedAt = this.tick;
        return false;
    }

    /**
     * Reads which custom block the item held is, again when the slot, the material or the amount changes, and once in
     * a while.
     */
    private void read(Player player, ItemStack item, Hand hand) {
        int slot = player.getInventory().getHeldItemSlot();
        Object stack = stackOf(item);
        if (slot == hand.slot && item.getType() == hand.type && item.getAmount() == hand.amount && this.tick >= hand.readAt
                && (stack != null && stack == hand.stack ? this.tick - hand.readAt < SAME_STACK_PERIOD : this.tick - hand.readAt < ITEM_PERIOD)) {
            return;
        }
        hand.aimedAt = Integer.MIN_VALUE / 2;
        if (item.getAmount() != hand.amount) {
            // one was just placed, maybe where he aims
            forgetChecks(hand);
        }
        hand.slot = slot;
        hand.type = item.getType();
        hand.amount = item.getAmount();
        hand.stack = stack;
        hand.readAt = this.tick;
        // telling whether an item has data copies its data: asked only when it is read again
        ItemMeta meta = item.hasItemMeta() ? item.getItemMeta() : null;
        String name = meta == null ? null : CustomBlockKey.holder(meta).getName();
        if (name != null && !mayShow(player, meta)) {
            name = null;
        }
        if (name == null) {
            hand.name = null;
            hand.definition = null;
            return;
        }
        this.anyHolder = true;
        if (!name.equals(hand.name) || hand.definition == null) {
            hand.name = name;
            CustomBlockService service = this.plugin.getCustomBlockService();
            hand.definition = service.getStorage() instanceof BDCCustomBlockConfigStorage storage ? storage.peek(name)
                    : service.getStorage().getAbstractCustomBlock(name);
            if (hand.definition != null && !this.renderer.renders(hand.definition)) {
                // its display entities are those of its item: nothing to draw it with
                hand.definition = null;
            }
        }
    }

    /**
     * The stack of the server an item of the player's inventory stands for (the same object while that stack stays
     * where it is), null when it cannot be told.
     */
    @Nullable
    private Object stackOf(ItemStack item) {
        if (this.handleField == null) {
            if (this.noHandle) {
                return null;
            }
            try {
                java.lang.reflect.Field field = item.getClass().getDeclaredField("handle");
                field.setAccessible(true);
                this.handleField = field;
            } catch (ReflectiveOperationException | RuntimeException e) {
                this.noHandle = true;
                return null;
            }
        }
        try {
            return item.getClass() == this.handleField.getDeclaringClass() ? this.handleField.get(item) : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    @Nullable
    private java.lang.reflect.Field handleField;
    private boolean noHandle;

    /**
     * Whether the item is one of this plugin's custom blocks, held by a player whose client draws outlines.
     */
    private boolean mayShow(Player player, ItemMeta meta) {
        if (!this.bedrockPrefix.isEmpty() && player.getName().startsWith(this.bedrockPrefix)) {
            return false;
        }
        if (player.getUniqueId().getMostSignificantBits() == 0L) {
            // a Floodgate player
            return false;
        }
        try {
            return CustomBlockService.getService(this.plugin.getServicesManager(), meta) == this.plugin.getCustomBlockService();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------- Where the click would place it ----------

    /**
     * Where a right click would place the custom block, and how.
     */
    private record Aim(Block block, BlockFace face, float direction) {
    }

    @Nullable
    private Aim aim(Player player, Hand hand) {
        GameMode mode = player.getGameMode();
        if (mode == GameMode.ADVENTURE || mode == GameMode.SPECTATOR || player.isDead()) {
            return null;
        }
        GizmoManager gizmos = this.renderer.gizmos();
        if (gizmos != null && gizmos.isEditing(player)) {
            return null;
        }
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection();
        World world = eye.getWorld();
        double reach = range(player, this.blockRange, mode == GameMode.CREATIVE ? 5 : 4.5);
        // what the client aims at: the outlines of blocks, fluids left out, as its cross does
        RayTraceResult onBlock = world.rayTraceBlocks(eye, direction, reach, FluidCollisionMode.NEVER, false);
        if (onBlock == null || onBlock.getHitBlock() == null || onBlock.getHitBlockFace() == null) {
            return null;
        }
        double distance = onBlock.getHitPosition().distance(eye.toVector());
        double entities = Math.min(distance, range(player, this.entityRange, mode == GameMode.CREATIVE ? 5 : 3));
        if (entities > 0) {
            RayTraceResult onEntity = world.rayTraceEntities(eye, direction, entities, 0, entity -> picked(player, entity));
            if (onEntity != null) {
                // the click goes to that entity
                return null;
            }
        }
        Block clicked = onBlock.getHitBlock();
        BlockFace face = onBlock.getHitBlockFace();
        if (WorldSelection.isInteractable(clicked) && !player.isSneaking()) {
            return null;
        }
        Block block = WorldSelection.isEphemeral(clicked) || WorldSelection.isSingleLayerSnow(clicked) ? clicked : clicked.getRelative(face);
        if (block.getY() < world.getMinHeight() || block.getY() >= world.getMaxHeight()) {
            return null;
        }
        CustomBlockStageSettings stage = hand.definition.getStageSettings();
        if (stage != null) {
            face = placementFace(stage.getPlaceSettings().getPlacementMode(), face, player);
            if (face == null) {
                return null;
            }
        }
        return new Aim(block, face, EntityRotation.toOppositeYaw(player.getLocation().getYaw()));
    }

    private static double range(Player player, @Nullable Attribute attribute, double fallback) {
        if (attribute != null) {
            AttributeInstance instance = player.getAttribute(attribute);
            if (instance != null) {
                return instance.getValue();
            }
        }
        return fallback;
    }

    /**
     * Whether a client's cross stops on an entity: those it can click or hit, not items on the ground, displays,
     * projectiles or markers.
     */
    private static boolean picked(Player player, Entity entity) {
        if (entity == player) {
            return false;
        }
        if (entity instanceof Player other) {
            return other.getGameMode() != GameMode.SPECTATOR && player.canSee(other);
        }
        if (entity instanceof ArmorStand stand) {
            return !stand.isMarker();
        }
        return entity instanceof Interaction || entity instanceof LivingEntity || entity instanceof Hanging || entity instanceof Vehicle;
    }

    /**
     * The face the block is attached to, as the placement turns it for its placement mode; null when it cannot be
     * placed on that face.
     */
    @Nullable
    private static BlockFace placementFace(@Nullable CustomBlockPlaceSettings.PlacementMode mode, BlockFace face, Player player) {
        if (mode == null) {
            return face;
        }
        switch (mode) {
            case HORIZONTAL_ONLY:
                return BlockRotation.isVerticalFace(face) ? null : face;
            case VERTICAL_ONLY:
                return BlockRotation.isVerticalFace(face) ? face : null;
            case VERTICAL_WITH_HORIZONTAL:
                return BlockRotation.isVerticalFace(face) ? face : BlockFace.UP;
            case HORIZONTAL_WITH_VERTICAL:
                return BlockRotation.isVerticalFace(face)
                        ? BlockRotation.getCardinalFaceFromYaw(EntityRotation.toOppositeYaw(player.getLocation().getYaw())) : face;
            default:
                return face;
        }
    }

    // ---------- Whether it would be placed ----------

    /**
     * Whether placing there would be refused, as the placement refuses it, without telling the player.
     */
    private boolean refused(Player player, Hand hand, Block block) {
        if (!(WorldSelection.isEphemeral(block) || WorldSelection.isSingleLayerSnow(block))) {
            return true;
        }
        if (LongConfigValue.MAX_ENTITIES_PER_CHUNK > 0) {
            Chunk chunk = block.getChunk();
            long key = ((long) chunk.getX() << 32) ^ (chunk.getZ() & 0xFFFFFFFFL);
            if (key != hand.chunk || this.tick - hand.chunkCountedAt >= CHUNK_PERIOD || this.tick < hand.chunkCountedAt) {
                hand.chunk = key;
                hand.chunkCountedAt = this.tick;
                hand.chunkEntities = chunk.getEntities().length + this.renderer.elementsIn(chunk);
            }
            if (hand.chunkEntities > LongConfigValue.MAX_ENTITIES_PER_CHUNK) {
                return true;
            }
        }
        if (!BooleanConfigValue.BLOCKS_PLACEMENT && !player.hasPermission(DefaultPermissions.BDC.CustomBlock.BLOCKS_PLACEMENT)) {
            return true;
        }
        Location location = block.getLocation().add(0.5, 0, 0.5);
        BDCDependentPluginsManager plugins = this.plugin.getDependentPluginsManager();
        if (plugins.isWorldGuardAvailable() && !WGRegionAccessChecker.checkRegionAccess(location, WGRegionFlags.PLACE_CB, player)) {
            return true;
        }
        if (plugins.isSuperiorSkyblockAvailable() && !SSBIslandAccessChecker.checkIslandAccess(location, SSBIslandPrivileges.PLACE_CB, player)) {
            return true;
        }
        CustomBlockPermissions permissions = hand.definition.getPermissions();
        if (permissions != null && !permissions.hasPermissions(player, CustomBlockPermissions.Type.PLACE)) {
            return true;
        }
        // an island already holding as many decorations as its limit (sums held in memory, the limit read once a second)
        me.general_breddok.blockdisplaycreator.island.IslandDecorations decorations = this.plugin.getIslandDecorations();
        return decorations != null && decorations.wouldRefuse(player, location, hand.name);
    }

    /**
     * Whether a custom block already stands there: its model is seen, no preview is drawn over it.
     */
    private boolean occupied(Block block) {
        CustomBlockData data = new CustomBlockData(block, this.plugin);
        return data.has(CustomBlockKey.NAME);
    }

    // ---------- Showing ----------

    private void show(Player player, Hand hand, Aim aim) {
        Block block = aim.block();
        check(player, hand, block);
        if (hand.occupied) {
            hide(player, hand);
            return;
        }
        DisplayModel model = this.renderer.previewModel(hand.name);
        if (model == null) {
            hide(player, hand);
            if (this.renderer.isReading(hand.name)) {
                // there in a tick or two: looked at again until then
                hand.aimedAt = Integer.MIN_VALUE / 2;
            }
            return;
        }
        boolean refused = hand.blockRefused;
        PlacedDisplay shown = hand.shown;
        boolean sameModel = shown != null && hand.model == model;
        if (sameModel && shown.world == block.getWorld() && shown.x == block.getX() && shown.y == block.getY() && shown.z == block.getZ()
                && hand.shownFace == aim.face() && sameTurn(model, aim.face(), hand.shownDirection, aim.direction())) {
            // the same placement: only whether it may be placed can change (an island shared, a chunk filled)
            if (refused != hand.refused) {
                hand.refused = refused;
                this.nms.send(player, this.nms.bundle(colorPackets(shown, refused)));
            }
            return;
        }
        PlacedDisplay next = new PlacedDisplay(block.getWorld(), block.getX(), block.getY(), block.getZ(), hand.name,
                new BDCCustomBlockRotation(aim.face(), aim.direction()));
        boolean sameWorld = shown != null && shown.world == next.world;
        if (sameModel) {
            next.bindAs(shown);
            if (sameWorld && samePose(shown.firstPose(), next.firstPose())) {
                // still there: only whether it may be placed can change (an island shared, a chunk filled)
                if (refused != hand.refused) {
                    hand.refused = refused;
                    this.nms.send(player, this.nms.bundle(colorPackets(shown, refused)));
                }
                return;
            }
        }
        List<Object> packets = sameModel && sameWorld && distance(shown.firstPose(), next.firstPose()) <= FAR
                ? next.previewMoves(this.nms, shown) : null;
        if (packets != null) {
            if (refused != hand.refused) {
                packets.addAll(colorPackets(next, refused));
            }
        } else {
            packets = new ArrayList<>();
            if (shown != null) {
                packets.add(shown.removePacket(this.nms));
            }
            if (!sameModel) {
                next.bind(model, this.nms);
            }
            packets.addAll(next.previewPackets(this.nms, extra(refused)));
        }
        hand.shown = next;
        hand.model = model;
        hand.refused = refused;
        hand.shownFace = aim.face();
        hand.shownDirection = aim.direction();
        hand.movedAt = this.tick;
        this.statPackets++;
        this.nms.send(player, this.nms.bundle(packets));
    }

    /**
     * Works out, for the block aimed at, whether a custom block already stands there and whether placing there would
     * be refused: again when the block changes, and every half second on the same block.
     */
    private void check(Player player, Hand hand, Block block) {
        long key = ((long) block.getX() & 0x3FFFFFFL) << 38 | ((long) block.getZ() & 0x3FFFFFFL) << 12 | (block.getY() & 0xFFFL);
        World world = block.getWorld();
        for (int i = 0; i < CHECKS_KEPT; i++) {
            if (hand.checkedKeys[i] == key && hand.checkedWorlds[i] == world && this.tick - hand.checkedAt[i] < ACCESS_PERIOD && this.tick >= hand.checkedAt[i]) {
                hand.occupied = hand.checkedOccupied[i];
                hand.blockRefused = hand.checkedRefused[i];
                return;
            }
        }
        hand.occupied = occupied(block);
        hand.blockRefused = !hand.occupied && refused(player, hand, block);
        int slot = hand.nextCheck;
        hand.nextCheck = (slot + 1) % CHECKS_KEPT;
        hand.checkedKeys[slot] = key;
        hand.checkedWorlds[slot] = world;
        hand.checkedAt[slot] = this.tick;
        hand.checkedOccupied[slot] = hand.occupied;
        hand.checkedRefused[slot] = hand.blockRefused;
    }

    /**
     * Forgets what was found at the blocks aimed at lately.
     */
    private static void forgetChecks(Hand hand) {
        java.util.Arrays.fill(hand.checkedWorlds, null);
    }

    /**
     * What every display entity of a preview is given on top of what the model sends: the outline in its colour,
     * and the glide of its moves.
     */
    private List<Object> extra(boolean refused) {
        List<Object> values = new ArrayList<>(3);
        values.add(this.nms.flagsValue(GLOWING));
        Object color = this.nms.glowColorValue(refused ? this.refusedColor : this.color);
        if (color != null) {
            values.add(color);
        }
        values.addAll(this.nms.teleportDurationValues(this.glide));
        return values;
    }

    private List<Object> colorPackets(PlacedDisplay shown, boolean refused) {
        Object color = this.nms.glowColorValue(refused ? this.refusedColor : this.color);
        List<Object> packets = new ArrayList<>(shown.entityIds.length);
        if (color == null) {
            return packets;
        }
        List<Object> values = List.of(color);
        for (int id : shown.entityIds) {
            packets.add(this.nms.dataPacket(id, values));
        }
        return packets;
    }

    /**
     * Whether two directions of the player turn the model alike: on a wall it hangs one way whatever he faces, on a
     * floor or a ceiling it takes the closest of its sides.
     */
    private static boolean sameTurn(DisplayModel model, BlockFace face, float a, float b) {
        if (face != BlockFace.UP && face != BlockFace.DOWN) {
            return true;
        }
        if (a == b) {
            return true;
        }
        me.general_breddok.blockdisplaycreator.rotation.snapper.YawSnapper snapper = new me.general_breddok.blockdisplaycreator.rotation.snapper.YawSnapper(model.sidesCount);
        return snapper.getClosestAngle(a) == snapper.getClosestAngle(b);
    }

    private static boolean samePose(double[] a, double[] b) {
        for (int i = 0; i < 5; i++) {
            if (Math.abs(a[i] - b[i]) > 1.0E-4) {
                return false;
            }
        }
        return true;
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0];
        double dy = a[1] - b[1];
        double dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private void hide(Player player, Hand hand) {
        if (hand.shown != null) {
            if (player.isOnline()) {
                this.nms.send(player, hand.shown.removePacket(this.nms));
            }
            hand.shown = null;
        }
        hand.model = null;
    }

    /**
     * Takes every preview away: the option was turned off, packet display stopped, or the plugin is disabled.
     */
    void clear() {
        for (Map.Entry<UUID, Hand> entry : this.hands.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                hide(player, entry.getValue());
            }
        }
        this.hands.clear();
    }

    /**
     * The files were read again: what each hand holds is looked up afresh. A preview shown stays until then, and changes in one frame when
     * its model does.
     */
    void reloaded() {
        this.optionsChanged = true;
        for (Hand hand : this.hands.values()) {
            // the file may be another one
            hand.definition = null;
            hand.readAt = Integer.MIN_VALUE / 2;
            forgetChecks(hand);
            hand.aimedAt = Integer.MIN_VALUE / 2;
        }
    }

    // ---------- Events ----------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        this.gone.add(event.getPlayer().getUniqueId());
        this.handChanged.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        this.handChanged.add(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        this.handChanged.add(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        this.handChanged.add(event.getWhoClicked().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            this.handChanged.add(player.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        this.cleared.add(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        this.cleared.add(event.getPlayer().getUniqueId());
    }
}
