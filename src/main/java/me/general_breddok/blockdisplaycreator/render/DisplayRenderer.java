package me.general_breddok.blockdisplaycreator.render;

import com.jeff_media.customblockdata.CustomBlockData;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockConfigStorage;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockConfigurationFile;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockService;
import me.general_breddok.blockdisplaycreator.custom.block.ChunkData;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockKey;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockRotation;
import me.general_breddok.blockdisplaycreator.custom.block.FormerNames;
import me.general_breddok.blockdisplaycreator.custom.block.StoredBlock;
import me.general_breddok.blockdisplaycreator.data.manager.PersistentDataTypes;
import me.general_breddok.blockdisplaycreator.file.config.value.BooleanConfigValue;
import me.general_breddok.blockdisplaycreator.island.DecorationTally;
import me.general_breddok.blockdisplaycreator.island.IslandDecorations;
import me.general_breddok.blockdisplaycreator.util.Costs;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.Reference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;

/**
 * Shows the display entities of placed custom blocks to the players around them without the entities existing on
 * the server.
 * <p>
 * A custom block keeps its data in its chunk, with its interaction and collision entities. Its model, often dozens
 * of display entities, never changes once placed: instead of being stored, ticked and tracked by the server, it is
 * read once from the block's file and sent to each player who comes close, then removed when they leave.
 * <p>
 * The server thread never waits for what grows with what is placed: the models are read by workers (see {@link ModelReader}), and
 * so are the blocks of a chunk that loads, from a copy of its data. It puts in service what they are done with, and sends it.
 * <p>
 * Blocks placed with real display entities are converted when their chunk loads: the entities are removed and the
 * block is shown from its file. With {@code packet-display: false} the conversion runs the other way.
 */
public final class DisplayRenderer implements Listener {

    /**
     * Ticks between two checks of where the players are.
     */
    private static final int VIEWER_PERIOD = 5;
    /**
     * How many blocks up or down a player goes before what they are shown is worked out again.
     */
    private static final int HEIGHT_STEP = 4;
    private static final int HEIGHT_MARGIN = 2;
    /**
     * Time the blocks whose display entities have to be removed from the world, or summoned again in it, may take in one tick, one
     * at least: nothing else can be done with entities than on the server thread. Only the blocks placed before packet display and
     * a change of {@code packet-display} have any.
     */
    private static final long CONVERSION_NANOS = 500_000L;
    /**
     * Stands among what a reload waits for while a worker finds which models it changes.
     */
    private static final String SORTING = "";
    /**
     * Ticks before a model that could not be read is read again.
     */
    private static final int MODEL_RETRY_PERIOD = 600;
    /**
     * Ticks a display entity takes to glide to a position it is teleported to while an operator moves it.
     */
    private static final int GLIDE_TICKS = 2;
    /**
     * Ticks the parts of an animation played for one player take to glide back to rest when another one played for him
     * replaces it: a reaction cutting a scene short starts from there, without a jump.
     */
    private static final int REPLACE_GLIDE_TICKS = 3;
    /**
     * Ticks at least a part takes to glide back into a loop after an animation played for one player.
     */
    private static final int REJOIN_TICKS = 8;
    /**
     * Ticks a player coming back within the distance of a loop is sent nothing more of it once its parts are put back at
     * once (see {@link #putBack}): they are put where the loop has them at the end of this hold. A client applies the
     * packets of every server tick that came in since its last tick together, and only the last pose and duration sent for
     * a part count: a player whose frames drop below 20 a second, or whose packets come in bunches, gets two ticks or more
     * at once. A frame or the rest of one sent right after the parts were put back would then hide that, and the part would
     * glide from where his client held it to a pose far from it. Four ticks cover clients down to about ten frames a
     * second or 150 ms of delay between two packets; the parts wait 200 ms.
     */
    private static final int HOLD_TICKS = 4;
    /**
     * Ticks between two reads of whether a player who does not move is dead and of his world (see readPlace).
     */
    private static final int FULL_READ_TICKS = 20;
    /**
     * Ticks between two checks of the {@code display.visible-if} of the blocks around each player.
     */
    private static final int VISIBILITY_PERIOD = 20;
    private static final String VISIBLE_IF = "display.visible-if";
    /**
     * The chunks holding custom blocks shown through packets, read and written by {@link IslandDecorations}.
     */
    private static final String REGISTRY_FILE = "packet-display-chunks.txt";
    /**
     * Ticks between two writes of {@link #REGISTRY_FILE} when it changed.
     */
    private static final int REGISTRY_SAVE_PERIOD = 20;

    private final BlockDisplayCreator plugin;
    private final NmsBridge nms;
    /**
     * What operators move custom blocks with, or null on a server that cannot teleport display entities.
     */
    private GizmoManager gizmos;
    /**
     * What shows a player holding the item of a custom block where it would be placed, or null on a server that
     * cannot teleport display entities.
     */
    private PlacementPreview preview;

    private final Map<UUID, Map<Long, List<PlacedDisplay>>> index = new ConcurrentHashMap<>();
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private final ModelReader reader;
    /**
     * The models in service. The workers look them up too, for the blocks of the chunks that load.
     */
    private final Map<String, DisplayModel> models = new ConcurrentHashMap<>();
    /**
     * For each of them, what its file held when it was read, and the options it was read with.
     */
    private final Map<String, String> modelPrints = new ConcurrentHashMap<>();
    /**
     * The models a worker reads, or is about to. One in service as its file was before stays so meanwhile.
     */
    private final Map<String, ModelReader.Task> reading = new HashMap<>();
    /**
     * The models to read in advance: those placed somewhere, then those of the other files, which a player may place and a plugin may
     * show. The workers take the next one whenever nothing is waited for.
     */
    private final Queue<String> ahead = new ConcurrentLinkedQueue<>();
    /**
     * What the workers are done with and the server thread has to finish, in order, at the next tick.
     */
    private final Queue<Runnable> finished = new ConcurrentLinkedQueue<>();
    /**
     * By name, the chunks holding blocks whose model is not in service: it is being read, or cannot be.
     */
    private final Map<String, Set<ChunkTask>> waiting = new HashMap<>();
    /**
     * The reloads whose blocks do not all have their new model yet, and what is to be run once they do.
     */
    private final List<Reload> reloads = new ArrayList<>(1);
    /**
     * The options of config.yml the models are read with, as they were when the files were last read.
     */
    private String options = ModelReader.options();
    /**
     * Whether custom blocks were shown through packets when the files were last read.
     */
    private boolean wasActive = true;
    /**
     * The blocks whose display entities have to be removed from the world, or summoned again in it.
     */
    private final Deque<Conversion> conversions = new ArrayDeque<>();
    private int lightened;
    private long updatesBefore;
    private long updatesAfter;
    /**
     * The blocks whose model could not be read, with the tick from which it is tried again: a file may be missing
     * for a while.
     */
    private final Map<String, Integer> unavailableModels = new HashMap<>();
    private final Set<String> reportedModels = new HashSet<>();
    private final Map<String, Integer> ranges = new HashMap<>();
    /**
     * The longest {@code display.view-distance} of the models read, in blocks: how far around them players look for
     * blocks to be sent.
     */
    private int farthest;
    private final Queue<ChunkTask> tasks = new ConcurrentLinkedQueue<>();
    /**
     * The blocks someone sees whose model has an animation playing in a loop.
     */
    private final Set<PlacedDisplay> looping = new HashSet<>();
    /**
     * Parts a flash shows (or hides) until a tick, and the players who were sent it.
     */
    private record Flashing(PlacedDisplay placed, DisplayAnimation.Flash flash, int until, List<Viewer> viewers) {
    }

    private final List<Flashing> flashing = new ArrayList<>();
    /**
     * The blocks someone sees whose model turns parts on and on ({@code spin}).
     */
    private final Set<PlacedDisplay> spinning = new HashSet<>();
    /**
     * The blocks with an animation started by a click or their placement that has not ended.
     */
    private final Set<PlacedDisplay> playing = new HashSet<>();
    /**
     * By player, the animations {@code /bdc animation play} plays for them alone.
     */
    private final Map<UUID, List<PrivatePlay>> privatePlays = new HashMap<>();
    /**
     * The players coming back within the distance of loops whose parts their clients held still: empty most ticks.
     */
    private final List<ComeBack> comingBack = new ArrayList<>(2);
    /**
     * The blocks someone sees whose model has a {@code look-at} or an {@code approach} animation: the players who see
     * them are checked every tick. A block nobody sees any more leaves the list at the next tick.
     */
    private final List<PlacedDisplay> attentive = new ArrayList<>();
    /**
     * How many blocks further than its radius a player has to go before a {@code look-at} or an {@code approach}
     * lets him go: one standing on the edge is not let go and taken back over and over.
     */
    private static final double LEEWAY = 0.5;
    /**
     * Where a player's position is read into on a server where it cannot be read directly.
     */
    private final Location here = new Location(null, 0, 0, 0);
    /**
     * Where a player's place is read into for what he is shown (not shared with the other reads, done meanwhile).
     */
    private final Location placeHere = new Location(null, 0, 0, 0);
    private final org.joml.Vector3d direction = new org.joml.Vector3d();
    private final double[] centre = new double[3];
    /**
     * The chunks holding custom blocks shown through packets, kept on disk: a chunk wiped while it is not loaded
     * (value true) is cleaned of them when it next loads.
     */
    private final Map<String, Boolean> registry = new ConcurrentHashMap<>();
    private volatile boolean registryDirty;
    /**
     * Whether a model read since the last reload has a {@code display.visible-if}: only then are the blocks around
     * the players checked every second.
     */
    private volatile boolean anyConditional;
    private final Set<String> reportedConditions = new HashSet<>();

    private int tick;
    private int converted;
    private int moved;
    private int restored;
    private int hitboxes;
    private boolean summaryScheduled;

    /**
     * A player and the custom blocks their client currently draws.
     */
    static final class Viewer {
        final Player player;
        /**
         * Whether his game glides the wheels half a turn at a time (see {@link Spin}).
         */
        final boolean glides;
        final Set<PlacedDisplay> shown = new HashSet<>();
        /**
         * What walls hide from him among them, null when nothing is hidden behind walls.
         */
        @Nullable
        WallVeil veil;
        /**
         * The blocks in range whose model has a {@code display.visible-if}, shown or not: their conditions are
         * checked again every second.
         */
        final Set<PlacedDisplay> guarded = new HashSet<>();
        /**
         * Among them, those not sent because their conditions are false for this player.
         */
        final Set<PlacedDisplay> withheld = new HashSet<>();
        /**
         * Per world and block, the entity ids this client was last sent for it and not told to remove. Kept across
         * world changes: should a client still draw an older showing of a block, it is removed before the block is
         * sent again with other ids, instead of staying on screen as a frozen copy without click box.
         */
        final Map<UUID, Map<Long, int[]>> sent = new HashMap<>();
        /**
         * The same for the models shown for other plugins, by model: they have no block of their own, and one may
         * stand at the position of a placed block.
         */
        final Map<PlacedDisplay, int[]> sentModels = new HashMap<>();
        /**
         * The blocks whose carrier this client counts the small moves of from another place than the others do (an animation
         * played for him alone, a loop too far from him, a block he was sent between two frames), and that place, until a
         * frame everyone gets takes him back with them.
         */
        final Map<PlacedDisplay, long[]> strays = new HashMap<>(2);

        /**
         * This client was sent the carrier of a block where the whole model stands moved by an offset: it counts its small
         * moves from there.
         */
        void carrierAt(PlacedDisplay placed, @Nullable org.joml.Vector3f offset) {
            long[] from = placed.carrierUnits(offset);
            if (java.util.Arrays.equals(from, placed.carrierFrom)) {
                this.strays.remove(placed);
            } else {
                this.strays.put(placed, from);
            }
        }
        /**
         * What shares out among the ticks of a period those the players are looked at: they are not all looked at at once.
         */
        final int turn;
        UUID world;
        int chunkX;
        int chunkZ;
        /**
         * The height, in blocks, the player was at the last time what they are shown was worked out.
         */
        int y;
        boolean stale = true;
        /**
         * Whether he asked for fewer effects (see {@link ReducedEffects}): he is sent no loop but those that carry a
         * content, and the blocks from less far.
         */
        boolean reduced;
        /**
         * Where he stood the last time what he is shown was worked out: from how far he is sent the blocks, with reduced
         * effects.
         */
        double lookedFromX;
        double lookedFromZ;
        /**
         * The blocks with a {@code look-at} or an {@code approach} animation this player is close to, and what he
         * was shown of them. Null until he comes close to one.
         */
        Map<PlacedDisplay, Nearby> near;
        /**
         * Where the player stood at the tick {@link #readAt}, read once a tick for all the blocks close to him: how many
         * times his place changed since he came, the object the server keeps his position in (null where it cannot be
         * read), his x, y, z, and the height of his eyes.
         */
        int readAt = -1;
        int moves;
        Object position;
        double x;
        double y0;
        double z;
        double eyes;
        /**
         * Whether he is dead and the world he is in, read again with his coordinates (see readPlace) at the tick
         * {@code fullReadAt}.
         */
        boolean dead;
        World world0;
        int fullReadAt = -1;
        /**
         * The block {@link #near(PlacedDisplay)} was last asked about, and its answer: a player close to one block
         * finds it without the map.
         */
        private PlacedDisplay lastPlaced;
        private Nearby lastNear;

        Viewer(Player player) {
            this.player = player;
            this.turn = player.getEntityId();
            this.glides = ClientVersions.glides(player);
        }

        @Nullable
        Nearby near(PlacedDisplay placed) {
            if (placed == this.lastPlaced) {
                return this.lastNear;
            }
            Nearby near = this.near == null ? null : this.near.get(placed);
            this.lastPlaced = placed;
            this.lastNear = near;
            return near;
        }

        /**
         * What he was shown close by is forgotten for every block, as he is read afresh (a respawn, a world change).
         */
        void forgetAllNear() {
            this.near = null;
            this.lastPlaced = null;
            this.lastNear = null;
            this.position = null;
            this.fullReadAt = -1;
        }

        /**
         * Whether the parts of the {@code look-at} of a block are turned towards this player on his client: he then
         * gets none of their frames.
         */
        boolean lookedAtBy(PlacedDisplay placed) {
            Nearby near = near(placed);
            return near != null && near.looking;
        }

        /**
         * The player no longer sees the block: what he was shown of it close by is forgotten (his client forgot it, or
         * is told to).
         */
        void forgetNear(PlacedDisplay placed) {
            if (this.near != null) {
                this.near.remove(placed);
            }
            if (placed == this.lastPlaced) {
                this.lastNear = null;
            }
        }
    }

    /**
     * What a player close to a block with a {@code look-at} or an {@code approach} animation was shown of it.
     */
    static final class Nearby {
        /**
         * Within the radius of the {@code look-at}.
         */
        boolean gazing;
        /**
         * His client shows the parts of the {@code look-at} turned towards him.
         */
        boolean looking;
        /**
         * The turn last sent, in degrees.
         */
        float yaw;
        float pitch;
        /**
         * The tick it was sent at.
         */
        int sentAt = Integer.MIN_VALUE / 2;
        /**
         * When the parts a frame takes longer than a turn to move get the rest of their way, turned towards him (a turn
         * leaves them where their frame has them by its end), -1 for never.
         */
        int resumeAt = -1;
        /**
         * Where he stood (how many times his place had changed) and how high his eyes were the last time nothing was
         * left to send him: while they stay the same, nothing is worked out again.
         */
        int settledMoves = -1;
        double settledEyes = Double.NaN;
        /**
         * For each {@code approach} animation of the model (bit i for the i-th), whether he is within its radius.
         */
        int approached;
        /**
         * For each loop of the model with a {@code distance} (bit i for the animation i), whether he is within it: he
         * gets its frames.
         */
        long loopsIn;

        boolean idle() {
            return !this.gazing && !this.looking && this.approached == 0 && this.loopsIn == 0;
        }
    }

    private record ChunkTask(UUID world, int x, int z, boolean unload) {
    }

    /**
     * A block whose display entities are to be removed from the world, or summoned again in it.
     */
    private record Conversion(World world, int x, int y, int z) {
    }

    /**
     * The custom blocks of a chunk, as a worker prepared them from its data.
     *
     * @param ready  those that only have to be shown
     * @param others those whose model is not in service, and those that have display entities in the world
     */
    private record Content(World world, int x, int z, List<PlacedDisplay> ready, List<StoredBlock> others) {
    }

    /**
     * A reload under way.
     *
     * @param left the models whose blocks wait for what their file now says
     * @param done run once none does
     */
    private record Reload(Set<String> left, Runnable done) {
    }

    /**
     * An animation of a block played for one player: the others keep seeing the block as it is.
     */
    private static final class PrivatePlay {
        final PlacedDisplay placed;
        final int animation;
        final int startedAt;
        /**
         * Whether the player set it off by coming close ({@code approach}): his clicks on the block are not held back,
         * and end it.
         */
        final boolean approach;
        /**
         * The last frame played, -1 before the first.
         */
        int lastFrame = -1;
        /**
         * Whether it moved the whole model for him (root frames), where to, and the glide his client has for the
         * teleports of the carrier (-1 when not known).
         */
        boolean rootMoved;
        org.joml.Vector3f rootTarget;
        int carrierGlide = -1;
        /**
         * For each part of the model's {@code look-at}, where his client had it when the animation started, unturned
         * (null for its rest): the turns towards him start from there for the parts it has not moved yet. Null for all
         * at rest.
         */
        org.bukkit.util.Transformation[] lookFrom;
        /**
         * The loops with a distance (bit i for the animation i) his client was getting the frames of when it started: it
         * holds the others still, or at rest when the block was sent to him meanwhile (see {@link DisplayRenderer#end}).
         */
        long loopsIn;
        /**
         * The loops (bit i for the animation i) his client showed at rest for his reduced effects when it started or since:
         * put back at once if he is sent them again by the time it ends.
         */
        long atRest;

        PrivatePlay(PlacedDisplay placed, int animation, int startedAt, boolean approach) {
            this.placed = placed;
            this.animation = animation;
            this.startedAt = startedAt;
            this.approach = approach;
        }
    }

    /**
     * A player coming back within the {@code distance} of loops of a block whose parts his client held still (see
     * {@link DisplayRenderer#loopRange}): once the frames of the tick are out, the parts are put at once where the loops
     * have them {@link DisplayRenderer#HOLD_TICKS} later, as far along their frames as the other clients draw them then;
     * he gets nothing more of the loops until that tick, when the parts whose frame is still on its way get the rest of it.
     */
    private static final class ComeBack {
        final Viewer viewer;
        final PlacedDisplay placed;
        /**
         * The entities the block was shown with: sent again with others (a reload), it was sent whole.
         */
        final int[] ids;
        long loops;
        /**
         * For each part, whether the frame it was put along is still on its way at the end of the hold; null until the
         * parts are put back.
         */
        boolean[] following;
        /**
         * The tick the hold ends at, 0 until the parts are put back.
         */
        int holdUntil;

        ComeBack(Viewer viewer, PlacedDisplay placed, long loops) {
            this.viewer = viewer;
            this.placed = placed;
            this.ids = placed.entityIds;
            this.loops = loops;
        }
    }

    /**
     * What became of a request to play an animation.
     */
    public enum PlayResult {
        PLAYED,
        /**
         * No custom block shown through packets at that position, or a model shown for another plugin that is no
         * longer shown.
         */
        NO_BLOCK,
        /**
         * Its model has no animation of that name.
         */
        NO_ANIMATION,
        /**
         * The animation plays in a loop, for everyone, all the time.
         */
        LOOPING
    }

    private DisplayRenderer(BlockDisplayCreator plugin, NmsBridge nms) {
        this.plugin = plugin;
        this.nms = nms;
        this.reader = new ModelReader(plugin, nms);
        loadRegistry();
    }

    /**
     * @return the renderer, or null on a server that does not expose what it needs: custom blocks then keep their
     * real display entities
     */
    @Nullable
    public static DisplayRenderer create(BlockDisplayCreator plugin) {
        try {
            DisplayRenderer renderer = new DisplayRenderer(plugin, NmsBridge.create());
            Bukkit.getPluginManager().registerEvents(renderer, plugin);
            Bukkit.getScheduler().runTaskTimer(plugin, renderer::tick, 1L, 1L);
            if (renderer.nms.canMove()) {
                renderer.gizmos = new GizmoManager(plugin, renderer, renderer.nms);
                Bukkit.getPluginManager().registerEvents(renderer.gizmos, plugin);
                Bukkit.getScheduler().runTaskTimer(plugin, renderer.gizmos::tick, 1L, 1L);
                renderer.preview = new PlacementPreview(plugin, renderer, renderer.nms);
                Bukkit.getPluginManager().registerEvents(renderer.preview, plugin);
                Bukkit.getScheduler().runTaskTimer(plugin, renderer.preview::tick, 1L, 1L);
            }
            for (String loss : renderer.nms.losses()) {
                plugin.getLogger().severe("This version of Minecraft (" + Bukkit.getBukkitVersion() + ") changed something the plugin uses: " + loss
                        + ". A version of the plugin made for it is needed.");
            }
            return renderer;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            plugin.getLogger().log(Level.SEVERE, "This version of Minecraft (" + Bukkit.getBukkitVersion() + ") changed what the models are shown with:"
                    + " the custom blocks already placed are INVISIBLE, and those placed now use real entities. Nothing of them is lost: they"
                    + " are back with a version of the plugin made for it.", e);
            return null;
        }
    }

    /**
     * Whether custom blocks are shown through packets rather than with real display entities.
     */
    public boolean isActive() {
        return BooleanConfigValue.PACKET_DISPLAY;
    }

    /**
     * What operators move custom blocks with, or null where display entities cannot be teleported.
     */
    @Nullable
    public GizmoManager gizmos() {
        return this.gizmos;
    }

    /**
     * Whether a block of this definition is shown through packets when placed now.
     */
    public boolean renders(AbstractCustomBlock definition) {
        return isActive() && !"item".equals(definition.getSaveSystem());
    }

    // ---------- Placing and breaking ----------

    /**
     * Makes sure the model of a custom block about to be placed can be shown: it is read there and then when it is not.
     *
     * @param location where the block is placed
     * @return false when its summon commands create no display entity
     */
    public boolean prepare(String name, Location location) {
        // a placement is worth a new reading, whenever the last one failed
        return readNow(name, true) != null;
    }

    /**
     * The model a placement preview of a custom block is drawn with; null while blocks are not shown through packets, when it cannot
     * be read, and while a worker reads it (see {@link #isReading}).
     */
    @Nullable
    synchronized DisplayModel previewModel(String asked) {
        if (!isActive()) {
            return null;
        }
        String name = FormerNames.now(asked);
        DisplayModel model = this.models.get(name);
        if (model == null && !isUnavailable(name)) {
            request(name, ModelReader.AT_ONCE);
        }
        return model;
    }

    /**
     * Whether a worker reads the model of a custom block: it is there a tick or two later.
     */
    synchronized boolean isReading(String name) {
        return this.reading.containsKey(FormerNames.now(name));
    }

    /**
     * Starts showing a custom block that was just placed, and stores how with its data.
     */
    public void placed(String name, Location location, CustomBlockRotation rotation, CustomBlockData data) {
        World world = location.getWorld();
        DisplayModel model = readNow(name, false);
        if (model == null) {
            return;
        }
        synchronized (this) {
            PlacedDisplay placed = new PlacedDisplay(world, location.getBlockX(), location.getBlockY(), location.getBlockZ(), name, rotation);
            placed.baseX = location.getX();
            placed.baseY = location.getY();
            placed.baseZ = location.getZ();
            String placement = placed.placement();
            if (placement != null) {
                data.set(CustomBlockKey.RENDER, PersistentDataType.STRING, placement);
            }
            removed(location.getBlock());
            placed.bind(model, this.nms);
            stand(placed);
            guardHitbox(placed, data);
            add(placed);
            start(placed, DisplayAnimation.Trigger.PLACE, null);
        }
    }

    /**
     * Plays the click animations of a custom block whose interaction was just clicked.
     *
     * @param interaction the name of the interaction, as written in the file of the block
     */
    public synchronized void clicked(Block block, String interaction) {
        clicked(block, interaction, null);
    }

    /**
     * Plays the click animations of a custom block whose interaction was just clicked.
     *
     * @param interaction the name of the interaction, as written in the file of the block
     * @param player      who clicked: an animation his approach set off on the block for him ends, its parts gliding
     *                    back, so that he sees the click animations as the others do
     */
    public synchronized void clicked(Block block, String interaction, @Nullable Player player) {
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(block.getWorld().getUID());
        List<PlacedDisplay> list = chunks == null ? null : chunks.get(chunkKey(block.getX() >> 4, block.getZ() >> 4));
        if (list == null) {
            return;
        }
        for (PlacedDisplay placed : list) {
            if (placed.x == block.getX() && placed.y == block.getY() && placed.z == block.getZ()) {
                if (player != null && placed.privateFor.contains(player.getUniqueId())) {
                    List<PrivatePlay> plays = this.privatePlays.get(player.getUniqueId());
                    for (Iterator<PrivatePlay> iterator = plays == null ? null : plays.iterator(); iterator != null && iterator.hasNext(); ) {
                        PrivatePlay play = iterator.next();
                        if (play.placed == placed && play.approach) {
                            iterator.remove();
                            end(player.getUniqueId(), play, true);
                        }
                    }
                    if (plays != null && plays.isEmpty()) {
                        this.privatePlays.remove(player.getUniqueId());
                    }
                }
                start(placed, DisplayAnimation.Trigger.CLICK, interaction);
                return;
            }
        }
    }

    // ---------- Animations played by a command ----------

    /**
     * Plays an animation of the custom block of a block from its start, whatever starts it in its file.
     *
     * @param players the players it is played for: the others keep seeing the block as it is, and once it ends these
     *                players see it as the others do. Null plays it for everyone who sees the block and those who
     *                come to see it while it plays, as a click does
     */
    public synchronized PlayResult play(Block block, String name, @Nullable java.util.Collection<? extends Player> players) {
        return playOn(find(block.getWorld(), block.getX(), block.getY(), block.getZ()), name, players);
    }

    private PlayResult playOn(@Nullable PlacedDisplay placed, String name, @Nullable java.util.Collection<? extends Player> players) {
        if (placed == null || placed.model == null) {
            return PlayResult.NO_BLOCK;
        }
        int index = animationIndex(placed.model, name);
        if (index < 0) {
            return PlayResult.NO_ANIMATION;
        }
        if (placed.model.animations.get(index).trigger == DisplayAnimation.Trigger.LOOP) {
            return PlayResult.LOOPING;
        }
        if (players == null) {
            // its first frame goes out with the next tick, over what it was playing
            placed.startedAt[index] = this.tick + 1;
            placed.publicStamp++;
            this.playing.add(placed);
            return PlayResult.PLAYED;
        }
        for (Player player : players) {
            startPrivate(player, placed, index, false);
        }
        return PlayResult.PLAYED;
    }

    /**
     * Starts an animation of a block for a player alone, from its first frame at the next tick: one this block was
     * playing for him stops.
     *
     * @param approach whether his coming close set it off
     */
    private void startPrivate(Player player, PlacedDisplay placed, int index, boolean approach) {
        UUID id = player.getUniqueId();
        List<PrivatePlay> plays = this.privatePlays.computeIfAbsent(id, k -> new ArrayList<>(1));
        PrivatePlay play = new PrivatePlay(placed, index, this.tick + 1, approach);
        play.carrierGlide = placed.carrierGlide;
        Viewer viewer = this.viewers.get(id);
        boolean seen = viewer != null && viewer.player == player && viewer.shown.contains(placed);
        if (viewer != null && viewer.reduced) {
            play.carrierGlide = heldGlide(viewer, placed);
            // an animation played for him is seen from as far as by the others
            viewer.stale |= !seen;
        }
        if (placed.carrierId >= 0) {
            // he gets none of the others' frames from now on: the whole model stays for him where they have it now
            play.rootTarget = placed.rootTarget(this.tick, viewer == null || viewer.player != player ? 0L : restLoops(viewer, placed));
        }
        LookAt lookAt = placed.model.lookAt;
        boolean replaced = false;
        for (Iterator<PrivatePlay> iterator = plays.iterator(); iterator.hasNext(); ) {
            PrivatePlay old = iterator.next();
            if (old.placed == placed) {
                // started again: the parts the other animation moved go back to rest, the frames take the rest
                iterator.remove();
                replaced = true;
                if (lookAt != null) {
                    // the parts of the look-at are where the other one has them
                    play.lookFrom = placed.privatePoses(old.animation, old.lastFrame, this.tick - old.startedAt, old.lookFrom, 0).targets();
                }
                if (old.animation != index && seen) {
                    // gliding: the new one's first frames take the parts they move from wherever they are by then; those
                    // turned towards him go back to rest turned so
                    boolean turned = lookAt != null && viewer.lookedAtBy(placed);
                    Object rest = placed.restPacket(this.nms, old.animation, REPLACE_GLIDE_TICKS, turned);
                    if (rest != null) {
                        this.nms.send(player, rest);
                    }
                    if (lookAt != null) {
                        boolean moved = false;
                        for (int p = 0; p < lookAt.parts.length; p++) {
                            if (java.util.Arrays.binarySearch(placed.model.animations.get(old.animation).touched, lookAt.parts[p]) >= 0) {
                                play.lookFrom[p] = null;
                                moved = true;
                            }
                        }
                        if (turned && moved) {
                            Nearby near = viewer.near(placed);
                            this.nms.send(player, placed.turnPacket(this.nms, near.yaw, near.pitch, REPLACE_GLIDE_TICKS,
                                    placed.privatePoses(index, -1, 0, play.lookFrom, REPLACE_GLIDE_TICKS)));
                        }
                    }
                }
                // the whole model stays where the other one took it, and goes back to the others once this one ends
                play.rootMoved = old.rootMoved;
                play.rootTarget = old.rootTarget;
                play.carrierGlide = old.carrierGlide;
                // his client holds the loops as it did when the other one started
                play.loopsIn = old.loopsIn;
                play.atRest = old.atRest;
            }
        }
        if (seen && !replaced) {
            // the loops with a distance whose frames he gets until now: not those he is coming back within, not put back yet
            play.loopsIn = placed.model.distanceLoops & ~skipLoops(viewer, placed) & ~comingBackTo(viewer, placed);
            play.atRest = idleLoops(viewer, placed);
        }
        if (lookAt != null && seen && !replaced) {
            // where his client has the parts of the look-at: turned from where the frames that keep them looking have
            // them, or where all the frames he gets have them
            long skip = restLoops(viewer, placed);
            play.lookFrom = viewer.lookedAtBy(placed) ? placed.model.turnsFromFrames
                    ? placed.publicPoses(lookAt.parts, this.tick, 0, skip | placed.model.unlookedLoops).targets() : null
                    : placed.publicPoses(lookAt.parts, this.tick, 0, skip).targets();
        }
        plays.add(play);
        placed.privateFor.add(id);
        // whether it takes the parts of the look-at from him is worked out again (see suspends)
        placed.privateStamp++;
    }

    /**
     * Stops the animations a command plays on the custom block of a block.
     *
     * @param players the players whose own animations are stopped: they see the block as the others do. Null stops
     *                those played for everyone, and the block goes back to rest
     * @return the number of animations stopped, -1 when there is no custom block shown through packets there
     */
    public synchronized int stop(Block block, @Nullable java.util.Collection<? extends Player> players) {
        return stopOn(find(block.getWorld(), block.getX(), block.getY(), block.getZ()), players);
    }

    private int stopOn(@Nullable PlacedDisplay placed, @Nullable java.util.Collection<? extends Player> players) {
        if (placed == null || placed.model == null) {
            return -1;
        }
        int stopped = 0;
        if (players == null) {
            List<DisplayAnimation> animations = placed.model.animations;
            boolean rooted = false;
            // the parts they moved that a loop moves too: where the loop has them, at once, rather than at rest
            boolean[] fromLoops = null;
            for (int i = 0; i < animations.size(); i++) {
                if (animations.get(i).trigger == DisplayAnimation.Trigger.LOOP || placed.lastFrame[i] < 0 && placed.startedAt[i] < 0) {
                    continue;
                }
                if (placed.startedAt[i] >= 0) {
                    stopped++;
                }
                for (int part : animations.get(i).touched) {
                    if (placed.model.looped[part]) {
                        if (fromLoops == null) {
                            fromLoops = new boolean[placed.entityIds.length];
                            java.util.Arrays.fill(fromLoops, true);
                        }
                        fromLoops[part] = false;
                    }
                }
                rooted |= animations.get(i).rooted && placed.lastFrame[i] >= 0;
                placed.startedAt[i] = -1;
                placed.publicStamp++;
                placed.lastFrame[i] = -1;
                Object packet = placed.restPacket(this.nms, i);
                for (Viewer viewer : placed.viewers) {
                    if (placed.privateFor.contains(viewer.player.getUniqueId())) {
                        continue;
                    }
                    if (placed.model.lookAt != null && viewer.lookedAtBy(placed) && placed.model.movesLook[i]) {
                        // the parts turned towards him go back at once where the others' frames now have them, turned so
                        Object rest = placed.restPacket(this.nms, i, 0, true);
                        if (rest != null) {
                            this.nms.send(viewer.player, rest);
                        }
                        Nearby near = viewer.near(placed);
                        this.nms.send(viewer.player, placed.turnPacket(this.nms, near.yaw, near.pitch, 0, this.tick, restLoops(viewer, placed)));
                        continue;
                    }
                    this.nms.send(viewer.player, packet);
                }
            }
            if (fromLoops != null && placed.loops()) {
                // they were just put at rest: one the loop shows now and hides at rest, or the other way round, changes
                // at once
                int[] atRest = new int[fromLoops.length];
                int count = 0;
                for (int part = 0; part < fromLoops.length; part++) {
                    if (!fromLoops[part]) {
                        atRest[count++] = part;
                    }
                }
                org.bukkit.util.Transformation[] held = placed.restPoses(java.util.Arrays.copyOf(atRest, count));
                for (Viewer viewer : placed.viewers) {
                    if (placed.privateFor.contains(viewer.player.getUniqueId())) {
                        continue;
                    }
                    boolean unturned = placed.model.lookAt != null && viewer.lookedAtBy(placed);
                    for (int i = 0; i < animations.size(); i++) {
                        DisplayAnimation loop = animations.get(i);
                        if (loop.trigger != DisplayAnimation.Trigger.LOOP || isIdle(viewer, placed, i)) {
                            continue;
                        }
                        if (loop.distance > 0 && !plays(viewer, placed, i)) {
                            if (BooleanConfigValue.LOOP_DISTANCE_FREEZE && touches(loop, fromLoops)) {
                                // too far for its frames: the whole loop where it stands now, still, its parts together
                                Object still = placed.loopPosePacket(this.nms, 1L << i, this.tick, unturned, null);
                                if (still != null) {
                                    this.nms.send(viewer.player, still);
                                }
                            }
                            continue;
                        }
                        Object packet = placed.rejoinPacket(this.nms, i, this.tick % loop.duration, 0, unturned, fromLoops, held);
                        if (packet != null) {
                            this.nms.send(viewer.player, packet);
                        }
                    }
                }
            }
            if (rooted && placed.model.hasCarrier() && !placed.viewers.isEmpty()) {
                // the whole model goes back at once to where the loops have it, as the parts do
                carrierToLoops(placed);
            }
            return stopped;
        }
        for (Player player : players) {
            List<PrivatePlay> plays = this.privatePlays.get(player.getUniqueId());
            if (plays == null) {
                continue;
            }
            for (Iterator<PrivatePlay> iterator = plays.iterator(); iterator.hasNext(); ) {
                PrivatePlay play = iterator.next();
                if (play.placed == placed) {
                    iterator.remove();
                    end(player.getUniqueId(), play);
                    stopped++;
                }
            }
            if (plays.isEmpty()) {
                this.privatePlays.remove(player.getUniqueId());
            }
        }
        return stopped;
    }

    /**
     * The name of the custom block of a block and the animations of its model, or null when there is no custom
     * block shown through packets there.
     */
    @Nullable
    public synchronized Map.Entry<String, List<String>> animations(Block block) {
        PlacedDisplay placed = find(block.getWorld(), block.getX(), block.getY(), block.getZ());
        if (placed == null || placed.model == null) {
            return null;
        }
        List<String> names = new ArrayList<>();
        for (int i = 0; i < placed.model.animations.size(); i++) {
            DisplayAnimation animation = placed.model.animations.get(i);
            // with a look-at, for one moving its parts: whether they keep looking at the player while it plays, leave him
            // for its time, or (a loop) stay at rest for him
            String look = placed.model.lookAt == null || !placed.model.movesLook[i] ? ""
                    : placed.model.composesLook[i] ? ", keeps the look"
                    : animation.trigger == DisplayAnimation.Trigger.LOOP ? ", look parts at rest" : ", stops the look";
            names.add(animation.name + " (" + animation.trigger.name().toLowerCase(java.util.Locale.ROOT) + ", " + animation.duration + " ticks"
                    + (animation.written > 0 ? ", " + animation.frames.length + " frames for the " + animation.written + " of its file" : "") + look + ")");
        }
        return Map.entry(placed.modelName, names);
    }

    /**
     * The names of the animations a command can play, among the models read so far.
     */
    public synchronized Set<String> playableAnimations() {
        Set<String> names = new java.util.TreeSet<>();
        for (DisplayModel model : this.models.values()) {
            for (DisplayAnimation animation : model.animations) {
                if (animation.trigger != DisplayAnimation.Trigger.LOOP) {
                    names.add(animation.name);
                }
            }
        }
        return names;
    }

    private static int animationIndex(DisplayModel model, String name) {
        for (int i = 0; i < model.animations.size(); i++) {
            if (model.animations.get(i).name.equalsIgnoreCase(name)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Ends an animation played for a player: they see the block as the others do again.
     */
    private void end(UUID id, PrivatePlay play) {
        end(id, play, false);
    }

    /**
     * Ends an animation played for a player: they see the block as the others do again.
     *
     * @param glide whether the parts it moved glide back (cut short by a click) rather than being put back at once
     */
    private void end(UUID id, PrivatePlay play, boolean glide) {
        PlacedDisplay placed = play.placed;
        placed.privateFor.remove(id);
        placed.privateStamp++;
        Viewer viewer = this.viewers.get(id);
        if (viewer != null && viewer.player.isOnline() && viewer.shown.contains(placed)) {
            if (placed.model.conditional() && !visibleTo(viewer.player, placed)) {
                // its conditions turned false while it played (the click that started it marked it found): it
                // goes now, from where the animation left it
                withhold(viewer, placed);
                return;
            }
            LookAt lookAt = placed.model.lookAt;
            // the parts turned towards him (the animation kept them looking at him) stay so, and go where the others'
            // frames have them, turned
            boolean turned = lookAt != null && viewer.lookedAtBy(placed);
            int[] touched = placed.model.animations.get(play.animation).touched;
            if (glide) {
                int[] parts = turned ? java.util.Arrays.stream(touched).filter(part -> !lookAt.turns(part)).toArray() : touched;
                if (parts.length > 0) {
                    this.nms.send(viewer.player, placed.publicPacket(this.nms, parts, this.tick, REJOIN_TICKS, restLoops(viewer, placed)));
                }
            } else {
                Object rest = placed.restPacket(this.nms, play.animation, 0, turned, calmedAfter(viewer, play));
                if (rest != null) {
                    this.nms.send(viewer.player, rest);
                }
                calmAfter(viewer, play, turned);
            }
            if (turned && (placed.model.movesLook[play.animation] || placed.model.lookingLoops != 0)) {
                PlacedDisplay.PublicPoses after = placed.lookPoses(this.tick, REJOIN_TICKS, restLoops(viewer, placed));
                if (glide || !placed.samePlace(privateLook(play, 0), after)) {
                    // nothing is sent when the animation left them where the others' frames have them (back at rest)
                    Nearby near = viewer.near(placed);
                    this.nms.send(viewer.player, placed.turnPacket(this.nms, near.yaw, near.pitch, REJOIN_TICKS, after));
                }
            }
            // the loops with a distance he came within meanwhile: his client holds them still, or at rest, and they are put
            // back at once rather than gliding there
            long back = BooleanConfigValue.LOOP_DISTANCE_FREEZE && placed.loops()
                    ? placed.model.distanceLoops & ~skipLoops(viewer, placed) & ~play.loopsIn : 0L;
            // and those his reduced effects kept at rest when he is sent them again
            back |= wakenAfter(viewer, play);
            // the parts it moved were just put at rest: one a loop shows now and hides at rest, or the other way round,
            // changes at once
            catchUp(viewer, placed, true, back, glide ? null : placed.restPoses(touched));
            if (back != 0) {
                comeBack(viewer, placed, back);
            }
            if (play.rootMoved && placed.model.hasCarrier()) {
                rejoinCarrier(viewer, placed, play);
            }
        }
    }

    /**
     * Puts the carrier of a block at once where the frames each player who sees it gets have it (those of the loops
     * with a distance only within it, unless their clients hold them still: see {@link #restLoops}); the players watching
     * an animation played for them alone keep theirs.
     */
    private void carrierToLoops(PlacedDisplay placed) {
        carrierToLoops(placed, 0);
    }

    /**
     * @param ticks the time it takes to get there, 0 for at once
     */
    private void carrierToLoops(PlacedDisplay placed, int ticks) {
        Object shared = null;
        for (Viewer viewer : placed.viewers) {
            if (placed.privateFor.contains(viewer.player.getUniqueId())) {
                continue;
            }
            long skip = restLoops(viewer, placed) & (placed.model.rootedLoops | DisplayModel.AT_REST);
            org.joml.Vector3f target = placed.rootTarget(this.tick, skip);
            Object packet = skip == 0 && shared != null ? shared
                    : placed.carrierMove(this.nms, target, ticks, heldGlide(viewer, placed), placed.carrierGlide);
            if (skip == 0) {
                shared = packet;
            }
            this.nms.send(viewer.player, packet);
            viewer.carrierAt(placed, target);
        }
    }

    /**
     * Takes the whole model back, gliding, to where the others see it, for a player an animation that moved it was
     * played for, and gives his client the glide the others have.
     */
    private void rejoinCarrier(Viewer viewer, PlacedDisplay placed, PrivatePlay play) {
        org.joml.Vector3f target = placed.rootTarget(this.tick, restLoops(viewer, placed));
        boolean there = java.util.Objects.equals(target, play.rootTarget) || target == null && play.rootTarget != null && play.rootTarget.lengthSquared() < 1.0E-12f;
        if (!there) {
            this.nms.send(viewer.player, placed.carrierMove(this.nms, target, REJOIN_TICKS, play.carrierGlide, placed.carrierGlide));
            viewer.carrierAt(placed, target);
        } else if (placed.carrierGlide >= 0 && play.carrierGlide != placed.carrierGlide) {
            this.nms.send(viewer.player, this.nms.dataPacket(placed.carrierId, this.nms.teleportDurationValues(placed.carrierGlide)));
        }
    }

    /**
     * Drops the animations played for players on a block that is no longer shown.
     */
    private void dropPrivatePlays(PlacedDisplay placed) {
        if (placed.privateFor.isEmpty()) {
            return;
        }
        for (UUID id : placed.privateFor) {
            List<PrivatePlay> plays = this.privatePlays.get(id);
            if (plays != null) {
                plays.removeIf(play -> play.placed == placed);
                if (plays.isEmpty()) {
                    this.privatePlays.remove(id);
                }
            }
        }
        placed.privateFor.clear();
        placed.privateStamp++;
    }

    /**
     * Starts the animations of a block that answer a trigger, unless they are already playing.
     */
    private void start(PlacedDisplay placed, DisplayAnimation.Trigger trigger, String interaction) {
        List<DisplayAnimation> animations = placed.model.animations;
        for (int i = 0; i < animations.size(); i++) {
            DisplayAnimation animation = animations.get(i);
            if (animation.trigger == trigger && placed.startedAt[i] < 0
                    && (animation.interaction == null || animation.interaction.equalsIgnoreCase(interaction))) {
                // its first frame goes out with the next tick
                placed.startedAt[i] = this.tick + 1;
                placed.publicStamp++;
                this.playing.add(placed);
            }
        }
    }

    /**
     * Stops showing the custom block of a block, if any.
     */
    public synchronized void removed(Block block) {
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(block.getWorld().getUID());
        if (chunks == null) {
            return;
        }
        long key = chunkKey(block.getX() >> 4, block.getZ() >> 4);
        List<PlacedDisplay> list = chunks.get(key);
        if (list == null) {
            return;
        }
        for (Iterator<PlacedDisplay> iterator = list.iterator(); iterator.hasNext(); ) {
            PlacedDisplay placed = iterator.next();
            if (placed.x == block.getX() && placed.y == block.getY() && placed.z == block.getZ()) {
                iterator.remove();
                hide(placed);
            }
        }
        if (list.isEmpty()) {
            chunks.remove(key);
            unregister(block.getWorld(), block.getX() >> 4, block.getZ() >> 4);
        }
    }

    /**
     * Reads again how the custom block of a block is shown, after its data changed.
     */
    public void refresh(Block block) {
        String name = FormerNames.now(new CustomBlockData(block, this.plugin).get(CustomBlockKey.NAME, PersistentDataType.STRING));
        if (name != null && isActive()) {
            readNow(name, false);
        }
        synchronized (this) {
            removed(block);
            Chunk chunk = block.getChunk();
            if (chunk.isEntitiesLoaded()) {
                Map<Long, List<PlacedDisplay>> chunks = chunks(block.getWorld());
                long key = chunkKey(chunk.getX(), chunk.getZ());
                List<PlacedDisplay> list = chunks.get(key);
                if (list == null) {
                    list = new ArrayList<>();
                }
                read(block, chunk, list);
                if (!list.isEmpty()) {
                    chunks.put(key, list);
                    register(block.getWorld(), chunk.getX(), chunk.getZ());
                }
            }
        }
    }

    /**
     * How many display entities the custom blocks of a chunk show: what they would weigh as real entities.
     */
    public synchronized int elementsIn(Chunk chunk) {
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(chunk.getWorld().getUID());
        List<PlacedDisplay> list = chunks == null ? null : chunks.get(chunkKey(chunk.getX(), chunk.getZ()));
        if (list == null) {
            return 0;
        }
        int count = 0;
        for (PlacedDisplay placed : list) {
            count += placed.entityIds.length;
        }
        return count;
    }

    // ---------- Models shown for other plugins ----------

    /**
     * A model shown for another plugin: nothing of it is stored in the world. Given by
     * {@link #show(org.bukkit.plugin.Plugin, String, Location, float)}.
     */
    public static final class ShownModel {
        private final org.bukkit.plugin.Plugin owner;
        private final String model;
        private final Location location;
        /**
         * What draws it, null once it is no longer shown.
         */
        PlacedDisplay placed;
        /**
         * The only player it is sent to, null for everyone close enough.
         */
        private UUID only;

        private ShownModel(org.bukkit.plugin.Plugin owner, String model, Location location) {
            this.owner = owner;
            this.model = model;
            this.location = location;
        }

        /**
         * The name of its custom block file.
         */
        public String model() {
            return this.model;
        }

        /**
         * Where it was shown: the point it stands on, as given, with its yaw. A copy.
         */
        public Location location() {
            return this.location.clone();
        }

        /**
         * The plugin it was shown for.
         */
        public org.bukkit.plugin.Plugin owner() {
            return this.owner;
        }

        @Override
        public String toString() {
            return "ShownModel[" + this.model + " for " + this.owner.getName() + " at " + this.location.getX() + " " + this.location.getY() + " "
                    + this.location.getZ() + " in " + (this.location.getWorld() == null ? "?" : this.location.getWorld().getName()) + "]";
        }

        /**
         * Whether one player alone is ever sent it.
         */
        boolean isForOne() {
            return this.only != null;
        }
    }

    /**
     * The models shown for other plugins, by world and chunk. Kept apart from the placed blocks: nothing that finds,
     * breaks, reads, wipes or counts the blocks of a position or a chunk reaches them, and they leave nothing in the
     * chunk nor in {@link #REGISTRY_FILE}.
     */
    private final Map<UUID, Map<Long, List<PlacedDisplay>>> shownModels = new ConcurrentHashMap<>();

    /**
     * Shows the model of a custom block file for another plugin, as a block of that file placed there would be shown,
     * without anything being written in the world: no block, no chunk data, no entity on the server.
     * <p>
     * Players are sent it as they are a placed block: within the {@code display.view-distance}, {@code view-above}
     * and {@code view-below} of its file once they have its chunk, with its loops (and their {@code distance}), its
     * {@code look-at}, its {@code approach} animations, its {@code root} frames and its {@code display.visible-if}; a
     * player arriving gets it where its animations have taken it. Its {@code place} animations do not play. None of
     * the click boxes and collisions of its file is created and this plugin handles no click on it: the other plugin
     * puts its own click box if it wants one. Breaking, the gizmo, the settings of a block and whatever else is done to
     * placed blocks leave it alone, a block placed at the same position included, and it leaves them alone.
     * <p>
     * It stays shown until {@link #hide(ShownModel)} or until this plugin lets it go: its chunk or its world unloads,
     * its file is gone or draws nothing after a reload, packet display is turned off, this plugin or its owner is
     * disabled. {@link #shows(ShownModel)} then turns false; the owner shows it again when it wants it back.
     * <p>
     * Main thread only, as every method of the renderer.
     *
     * @param owner the plugin it is shown for: its models are taken away when it is disabled
     * @param model the name of the custom block file
     * @param where the point it stands on (its feet), as it is rather than the corner or the middle of a block, and
     *              its yaw, which turns it as it turns an entity: any angle, the {@code sides-count} of the file does
     *              not apply. Its chunk must be loaded
     * @param size  what the size of the model is multiplied by, around that point: 1 for the size of its file
     * @return what was shown, or null when the file is unknown, draws nothing or keeps its model in its item, the
     * chunk is not loaded, packet display is off, or the owner is not enabled. A model not read yet is read in the call
     * @throws IllegalArgumentException when the size is not a positive number or the location has no world
     */
    @Nullable
    public ShownModel show(org.bukkit.plugin.Plugin owner, String model, Location where, float size) {
        return show(owner, model, where, size, (Player) null);
    }

    /**
     * {@link #show(org.bukkit.plugin.Plugin, String, Location, float)} for one player: nobody else is ever sent the
     * model, its frames or its sounds (a preview before buying).
     *
     * @param only the only player who sees it, null for everyone close enough
     */
    @Nullable
    public ShownModel show(org.bukkit.plugin.Plugin owner, String model, Location where, float size, @Nullable Player only) {
        java.util.Objects.requireNonNull(owner, "owner");
        java.util.Objects.requireNonNull(model, "model");
        World world = where.getWorld();
        if (world == null) {
            throw new IllegalArgumentException("The location to show " + model + " at has no world");
        }
        if (!(size > 0) || Float.isInfinite(size)) {
            throw new IllegalArgumentException("The size of " + model + " must be a positive number, not " + size);
        }
        int chunkX = where.getBlockX() >> 4;
        int chunkZ = where.getBlockZ() >> 4;
        if (!isActive() || !owner.isEnabled() || !this.plugin.isEnabled() || !world.isChunkLoaded(chunkX, chunkZ)) {
            return null;
        }
        DisplayModel read = readNow(model, false);
        if (read == null) {
            return null;
        }
        synchronized (this) {
            return show(owner, read, FormerNames.now(model), where, size, only);
        }
    }

    private ShownModel show(org.bukkit.plugin.Plugin owner, DisplayModel read, String model, Location where, float size, @Nullable Player only) {
        World world = where.getWorld();
        PlacedDisplay placed = new PlacedDisplay(world, where.getBlockX(), where.getBlockY(), where.getBlockZ(), model,
                new me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockRotation(org.bukkit.block.BlockFace.UP, where.getYaw()));
        placed.baseX = where.getX();
        placed.baseY = where.getY();
        placed.baseZ = where.getZ();
        // its size is applied as an operator's resize is, around the point it stands on
        placed.shift[5] = size;
        ShownModel shown = new ShownModel(owner, model, where.clone());
        shown.only = only == null ? null : only.getUniqueId();
        shown.placed = placed;
        placed.shownFor = shown;
        placed.bind(read, this.nms);
        stand(placed);
        this.shownModels.computeIfAbsent(world.getUID(), k -> new ConcurrentHashMap<>())
                .computeIfAbsent(chunkKey(placed.chunkX(), placed.chunkZ()), k -> new ArrayList<>(1)).add(placed);
        showModel(placed);
        return shown;
    }

    /**
     * Takes a model shown for another plugin away from every player. Nothing happens when it is no longer shown.
     */
    public synchronized void hide(ShownModel shown) {
        PlacedDisplay placed = shown.placed;
        if (placed == null) {
            return;
        }
        Map<Long, List<PlacedDisplay>> chunks = this.shownModels.get(placed.world.getUID());
        long key = chunkKey(placed.chunkX(), placed.chunkZ());
        List<PlacedDisplay> list = chunks == null ? null : chunks.get(key);
        if (list != null) {
            list.remove(placed);
            if (list.isEmpty()) {
                chunks.remove(key);
            }
        }
        drop(placed);
    }

    /**
     * Whether a model shown for another plugin is still shown: false once hidden, or let go by this plugin (see
     * {@link #show(org.bukkit.plugin.Plugin, String, Location, float)}).
     */
    public synchronized boolean shows(ShownModel shown) {
        return shown != null && shown.placed != null;
    }

    /**
     * Plays an animation of a model shown for another plugin from its start, whatever starts it in its file, as
     * {@link #play(Block, String, java.util.Collection)} does on a placed block.
     *
     * @param players the players it is played for, the only ones who see it and hear its sounds: the others keep
     *                seeing the model as it is, and once it ends these players see it as the others do. Null plays it
     *                for everyone who sees the model and those who come to see it while it plays
     * @return {@link PlayResult#NO_BLOCK} when the model is no longer shown
     */
    public synchronized PlayResult play(ShownModel shown, String animation, @Nullable java.util.Collection<? extends Player> players) {
        return playOn(shown.placed, animation, players);
    }

    /**
     * Stops the animations played on a model shown for another plugin, as {@link #stop(Block, java.util.Collection)}
     * does on a placed block.
     *
     * @param players the players whose own animations are stopped: they see the model as the others do. Null stops
     *                those played for everyone, and the model goes back to rest
     * @return the number of animations stopped, -1 when the model is no longer shown
     */
    public synchronized int stop(ShownModel shown, @Nullable java.util.Collection<? extends Player> players) {
        return stopOn(shown.placed, players);
    }

    /**
     * Whether a model of that name can be shown: its file is known, draws something and does not keep its model in
     * its item, and packet display is on. Read from the file the first time it is asked, as a placement would.
     */
    public boolean knows(String model) {
        return isActive() && readNow(model, false) != null;
    }

    /**
     * The names of all the animations of a model, whatever starts them, in the order of its file; empty for an unknown
     * model.
     */
    public Set<String> animations(String model) {
        Set<String> names = new java.util.LinkedHashSet<>();
        DisplayModel read = isActive() ? readNow(model, false) : null;
        if (read != null) {
            for (DisplayAnimation animation : read.animations) {
                names.add(animation.name);
            }
        }
        return java.util.Collections.unmodifiableSet(names);
    }

    /**
     * How long an animation of a model lasts, in ticks: the time after which one played for a player alone ends, and
     * a loop starts over. Another plugin asks it to know when a scene it played is over.
     *
     * @param model     the name of the custom block file
     * @param animation the name of the animation, whatever case it is written in
     * @return its length in ticks, -1 when the model or the animation is unknown
     */
    public int duration(String model, String animation) {
        DisplayModel read = isActive() && model != null && animation != null ? readNow(model, false) : null;
        if (read == null) {
            return -1;
        }
        int index = animationIndex(read, animation);
        return index < 0 ? -1 : read.animations.get(index).duration;
    }

    /**
     * The box that holds what a model draws at rest: {minX, minY, minZ, maxX, maxY, maxZ}, in blocks around the point
     * it is shown at, in the model's own axes (before the yaw it is shown with turns it) and at the size of its file
     * (to be multiplied by the size it is shown at). Null for an unknown model.
     */
    public double @Nullable [] bounds(String model) {
        DisplayModel read = isActive() ? readNow(model, false) : null;
        if (read == null) {
            return null;
        }
        float[] box = read.bounds();
        double[] bounds = new double[6];
        for (int i = 0; i < 6; i++) {
            bounds[i] = box[i];
        }
        return bounds;
    }

    /**
     * A chunk whose entities are loaded, to read in the world a model that cannot be read otherwise: where a player stands, else the
     * spawn of a world, else any.
     */
    @Nullable
    private Chunk someLoadedChunk() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Location at = player.getLocation(this.here);
            World world = at.getWorld();
            if (world != null && world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                Chunk chunk = world.getChunkAt(at.getBlockX() >> 4, at.getBlockZ() >> 4);
                if (chunk.isEntitiesLoaded()) {
                    return chunk;
                }
            }
        }
        for (World world : Bukkit.getWorlds()) {
            Location spawn = world.getSpawnLocation();
            if (world.isChunkLoaded(spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4)) {
                Chunk chunk = world.getChunkAt(spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4);
                if (chunk.isEntitiesLoaded()) {
                    return chunk;
                }
            }
            for (Chunk chunk : world.getLoadedChunks()) {
                if (chunk.isEntitiesLoaded()) {
                    return chunk;
                }
            }
        }
        return null;
    }

    @Nullable
    private AbstractCustomBlock definition(String name) {
        return this.plugin.getCustomBlockService().getStorage() instanceof BDCCustomBlockConfigStorage storage ? storage.peek(name)
                : this.plugin.getCustomBlockService().getStorage().getAbstractCustomBlock(name);
    }

    /**
     * Sends a model shown for another plugin to the players already close enough to see it who have its chunk; the
     * others get it at their next look at where they are.
     */
    private void showModel(PlacedDisplay placed) {
        UUID world = placed.world.getUID();
        for (Viewer viewer : this.viewers.values()) {
            if (!viewer.stale && world.equals(viewer.world)
                    && inRange(viewer, placed, 0) && !viewer.shown.contains(placed) && !viewer.withheld.contains(placed)) {
                if (chunkSent(viewer.player, placed.chunkX(), placed.chunkZ())) {
                    reach(viewer, placed);
                } else {
                    viewer.stale = true;
                }
            }
        }
    }

    /**
     * Sends a player the models shown for other plugins in the chunks around him, as {@link #update(Player)} does the
     * placed blocks.
     */
    private void showModelsAround(Viewer viewer, World world, int chunkX, int chunkZ, int radius) {
        Map<Long, List<PlacedDisplay>> chunks = this.shownModels.get(world.getUID());
        if (chunks == null || chunks.isEmpty()) {
            return;
        }
        int side = 2 * radius + 1;
        if (chunks.size() < side * side) {
            for (List<PlacedDisplay> list : chunks.values()) {
                PlacedDisplay any = list.isEmpty() ? null : list.get(0);
                if (any != null && inRange(any.chunkX() - chunkX, any.chunkZ() - chunkZ, radius)) {
                    showAll(viewer, list);
                }
            }
        } else {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (inRange(dx, dz, radius)) {
                        List<PlacedDisplay> list = chunks.get(chunkKey(chunkX + dx, chunkZ + dz));
                        if (list != null) {
                            showAll(viewer, list);
                        }
                    }
                }
            }
        }
    }

    /**
     * Takes a model shown for another plugin away from its viewers, and from the clients that may still draw it
     * without being among them (a player who respawned or changed world, until the next look at where he is): no
     * frozen copy is left. It is then no longer shown; the caller has taken it out of {@link #shownModels}.
     */
    private void drop(PlacedDisplay placed) {
        hide(placed);
        // its sounds would go on without it
        this.playing.remove(placed);
        for (Viewer viewer : this.viewers.values()) {
            int[] ids = viewer.sentModels.remove(placed);
            if (ids != null && viewer.player.isOnline()) {
                this.nms.send(viewer.player, this.nms.removePacket(ids));
            }
        }
        if (placed.shownFor != null) {
            placed.shownFor.placed = null;
        }
    }

    /**
     * Lets go the models shown for other plugins in a chunk that unloaded.
     */
    private void dropModels(World world, int chunkX, int chunkZ) {
        Map<Long, List<PlacedDisplay>> chunks = this.shownModels.get(world.getUID());
        List<PlacedDisplay> list = chunks == null ? null : chunks.remove(chunkKey(chunkX, chunkZ));
        if (list != null) {
            list.forEach(this::drop);
        }
    }

    /**
     * Whether models are shown for other plugins in a chunk. Read on the thread of its world.
     */
    private boolean showsIn(Chunk chunk) {
        Map<Long, List<PlacedDisplay>> chunks = this.shownModels.get(chunk.getWorld().getUID());
        return chunks != null && chunks.containsKey(chunkKey(chunk.getX(), chunk.getZ()));
    }

    /**
     * Takes away the models shown for a plugin being disabled.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginDisable(org.bukkit.event.server.PluginDisableEvent event) {
        synchronized (this) {
            for (Map<Long, List<PlacedDisplay>> chunks : this.shownModels.values()) {
                for (Iterator<List<PlacedDisplay>> lists = chunks.values().iterator(); lists.hasNext(); ) {
                    List<PlacedDisplay> list = lists.next();
                    for (Iterator<PlacedDisplay> iterator = list.iterator(); iterator.hasNext(); ) {
                        PlacedDisplay placed = iterator.next();
                        if (placed.shownFor != null && placed.shownFor.owner == event.getPlugin()) {
                            iterator.remove();
                            drop(placed);
                        }
                    }
                    if (list.isEmpty()) {
                        lists.remove();
                    }
                }
            }
        }
    }

    /**
     * How many models are shown for other plugins.
     */
    private int shownCount() {
        int count = 0;
        for (Map<Long, List<PlacedDisplay>> chunks : this.shownModels.values()) {
            for (List<PlacedDisplay> list : chunks.values()) {
                count += list.size();
            }
        }
        return count;
    }

    /**
     * The chunks of the placed blocks, then those of the models shown for other plugins: for what applies to every
     * model drawn.
     */
    private List<Map<Long, List<PlacedDisplay>>> allChunks() {
        List<Map<Long, List<PlacedDisplay>>> all = new ArrayList<>(this.index.values());
        all.addAll(this.shownModels.values());
        return all;
    }

    // ---------- Moving blocks (operators) ----------

    /**
     * The placed blocks a player is sent at the moment: the models shown for other plugins are theirs.
     */
    synchronized List<PlacedDisplay> shownTo(Player player) {
        Viewer viewer = this.viewers.get(player.getUniqueId());
        if (viewer == null) {
            return List.of();
        }
        List<PlacedDisplay> blocks = new ArrayList<>(viewer.shown.size());
        for (PlacedDisplay placed : viewer.shown) {
            if (placed.shownFor == null) {
                blocks.add(placed);
            }
        }
        return blocks;
    }

    /**
     * A placed block a line of sight meets, and how far from the eyes.
     */
    record Aimed(PlacedDisplay placed, double distance) {
    }

    /**
     * The placed block a player aims at by what it draws, the nearest his line of sight meets within a distance: only
     * among the blocks he is sent, and of those only the ones close enough for what they draw to reach that far.
     */
    @Nullable
    synchronized Aimed aimed(Player player, double within) {
        Viewer viewer = this.viewers.get(player.getUniqueId());
        if (viewer == null || viewer.player != player || viewer.shown.isEmpty()) {
            return null;
        }
        Location eye = player.getEyeLocation();
        org.bukkit.util.Vector look = eye.getDirection();
        org.joml.Vector3d from = new org.joml.Vector3d(eye.getX(), eye.getY(), eye.getZ());
        org.joml.Vector3d along = new org.joml.Vector3d(look.getX(), look.getY(), look.getZ()).normalize();
        World world = player.getWorld();
        PlacedDisplay best = null;
        double nearest = within;
        for (PlacedDisplay placed : viewer.shown) {
            if (placed.shownFor != null || placed.world != world || placed.model == null || placed.model.elements.isEmpty()) {
                continue;
            }
            // what it draws stands around where it was placed and moved: one too far away is not looked at further
            double reach = nearest + placed.model.boundsRadius() * placed.scale() + 1;
            double dx = placed.baseX + placed.shift[0] - from.x;
            double dy = placed.baseY + placed.shift[1] - from.y;
            double dz = placed.baseZ + placed.shift[2] - from.z;
            if (placed.fixedPose == null && dx * dx + dy * dy + dz * dz > reach * reach) {
                continue;
            }
            double at = placed.hit(from, along, nearest);
            if (at >= 0 && at < nearest) {
                nearest = at;
                best = placed;
            }
        }
        return best == null ? null : new Aimed(best, nearest);
    }

    /**
     * Where a click box drawn on a block stands in the world, as its hitbox will be summoned and laid out where its
     * model now is: for each box it becomes, x, y, z of the middle of its floor, then its width and height.
     *
     * @param box width, height, floor, x and z, at the size its file gives
     */
    synchronized List<double[]> clickBoxesFor(PlacedDisplay placed, double[] box) {
        return BDCCustomBlockService.customClickBoxes(placed.rotation, placed.model.sidesCount, placed.base(),
                placed.placedPose(placed.model.elements.get(0).pitch()), placed.shift, box);
    }

    /**
     * The placed block of a block position, if it is shown through packets.
     */
    @Nullable
    synchronized PlacedDisplay find(World world, int x, int y, int z) {
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(world.getUID());
        List<PlacedDisplay> list = chunks == null ? null : chunks.get(chunkKey(x >> 4, z >> 4));
        if (list != null) {
            for (PlacedDisplay placed : list) {
                if (placed.x == x && placed.y == y && placed.z == z) {
                    return placed;
                }
            }
        }
        return null;
    }

    /**
     * The packet that makes the display entities of a block glide to the next position they are teleported to.
     */
    private Object glidePacket(PlacedDisplay placed) {
        List<?> values = this.nms.teleportDurationValues(GLIDE_TICKS);
        List<Object> packets = new ArrayList<>(placed.allIds.length);
        for (int id : placed.allIds) {
            packets.add(this.nms.dataPacket(id, values));
        }
        return this.nms.bundle(packets);
    }

    /**
     * Makes the clients that see a block glide, rather than jump, to the positions it is moved to.
     */
    synchronized void beginShift(PlacedDisplay placed) {
        if (placed.gliding) {
            return;
        }
        placed.gliding = true;
        if (!placed.viewers.isEmpty()) {
            Object packet = glidePacket(placed);
            for (Viewer viewer : placed.viewers) {
                this.nms.send(viewer.player, packet);
            }
        }
        if (placed.carrierId >= 0) {
            // every client now has this glide for the carrier: the next frame moving the whole model gives its own
            placed.carrierGlide = GLIDE_TICKS;
            for (List<PrivatePlay> plays : this.privatePlays.values()) {
                for (PrivatePlay play : plays) {
                    if (play.placed == placed) {
                        play.carrierGlide = GLIDE_TICKS;
                    }
                }
            }
        }
    }

    /**
     * Moves a block to where its shift puts it, for everyone who sees it.
     */
    synchronized void shift(PlacedDisplay placed, double x, double y, double z, double yaw, double pitch) {
        shift(placed, x, y, z, yaw, pitch, placed.scale());
    }

    /**
     * Moves a block to where its shift puts it, and gives it the size it asks, for everyone who sees it.
     */
    synchronized void shift(PlacedDisplay placed, double x, double y, double z, double yaw, double pitch, double scale) {
        boolean resized = Math.abs(scale - placed.scale()) > 1.0E-9;
        float summoned = placed.model == null || placed.model.elements.isEmpty() ? 0f : placed.model.elements.get(0).pitch();
        double tipped = placed.pose(summoned)[4];
        placed.shift(x, y, z, yaw, pitch, scale);
        if (placed.viewers.isEmpty()) {
            return;
        }
        // a box does not turn with its entity: it is another one for another size, or a block tipped otherwise
        boolean boxed = resized || placed.pose(summoned)[4] != tipped;
        for (Viewer viewer : placed.viewers) {
            if (viewer.veil != null) {
                viewer.veil.moved(placed);
            }
        }
        List<DisplayModel.Element> elements = placed.model.elements;
        List<Object> packets = new ArrayList<>(elements.size() * 2 + 1);
        double[] carrier = null;
        boolean ownCarrier = placed.carrierId >= 0 && placed.model.distanceRooted != 0;
        if (placed.carrierId >= 0) {
            // the parts riding it follow; they are still teleported for the way they are turned
            org.joml.Vector3f root = placed.rootTarget(this.tick);
            carrier = placed.carrierAt(root);
            if (!ownCarrier) {
                packets.add(this.nms.placePacket(placed.carrierId, carrier[0], carrier[1], carrier[2], (float) carrier[3], (float) carrier[4]));
                placed.carrierFrom = placed.carrierUnits(root);
                for (Viewer viewer : placed.viewers) {
                    viewer.strays.remove(placed);
                }
            }
        }
        for (int i = 0; i < elements.size(); i++) {
            double[] pose = placed.pose(elements.get(i).pitch());
            // a spinning part keeps turned as far as the spin has it
            Spin spin = placed.model.spin;
            boolean turning = spin != null && spin.turns(i) && placed.spins();
            float[] facing = turning && !spin.wheel() ? placed.facing(i, pose, spin.angle(this.tick)) : placed.facing(i, pose);
            float turned = facing[0];
            float tilted = turning && spin.wheel() ? spin.pitch(spin.late(i), this.tick) : facing[1];
            if (carrier != null && placed.model.carried(i)) {
                packets.add(this.nms.teleportPacket(placed.entityIds[i], carrier[0], carrier[1], carrier[2], turned, tilted));
            } else {
                double[] stand = placed.stand(i, pose);
                packets.add(this.nms.teleportPacket(placed.entityIds[i], stand[0], stand[1], stand[2], turned, tilted));
            }
            if (boxed && elements.get(i).drawn()) {
                List<?> box = placed.boxValues(this.nms, i);
                if (!box.isEmpty()) {
                    packets.add(this.nms.dataPacket(placed.entityIds[i], box));
                }
            }
            // a wheel tipped, or stood up again, is sent otherwise; what hangs too
            boolean rewheeled = boxed && spin != null && (spin.wheel() || spin.swings()) && spin.turns(i);
            if ((resized || elements.get(i).sink() > 0 || rewheeled) && this.nms.canAnimate()) {
                // each part goes to its resting pose, multiplied by the new size, raised as much as it stands lower
                // than the block; a loop corrects it at its next frame
                org.bukkit.util.Transformation rest = elements.get(i).transformation();
                packets.add(this.nms.dataPacket(placed.entityIds[i], placed.sent(this.nms, i, this.nms.poseValues(rest.getTranslation(),
                        rest.getLeftRotation(), rest.getScale(), rest.getRightRotation(), GLIDE_TICKS))));
            }
        }
        Object packet = this.nms.bundle(packets);
        boolean rested = (resized || placed.model.sinks) && this.nms.canAnimate();
        // no frame corrects the parts of a loop too far for a player whose client holds it still: they get where it stands
        boolean stills = rested && BooleanConfigValue.LOOP_DISTANCE_FREEZE && placed.model.distanceLoops != 0 && placed.loops();
        boolean[] busy = stills && this.playing.contains(placed) ? placed.busyParts(this.tick) : null;
        long stillLoops = 0;
        Object still = null;
        for (Viewer viewer : placed.viewers) {
            this.nms.send(viewer.player, packet);
            if (placed.spins() && isCalmed(viewer, placed)) {
                this.nms.send(viewer.player, placed.model.spin.wheel() ? placed.wheelRestPacket(this.nms) : placed.spinRestPacket(this.nms));
            }
            if (ownCarrier || hasOwnGlide(viewer, placed)) {
                // a loop with a distance moving the whole model: where his loops have it
                org.joml.Vector3f root = placed.rootTarget(this.tick, restLoops(viewer, placed));
                double[] at = placed.carrierAt(root);
                this.nms.send(viewer.player, this.nms.placePacket(placed.carrierId, at[0], at[1], at[2], (float) at[3], (float) at[4]));
                viewer.carrierAt(placed, root);
            }
            long far = stills && !isCalmed(viewer, placed) && !placed.privateFor.contains(viewer.player.getUniqueId()) ? skipLoops(viewer, placed) : 0L;
            if (far != 0) {
                boolean unturned = viewer.lookedAtBy(placed);
                // the same for every player not looked at who is too far for the same loops
                Object pose = !unturned && far == stillLoops ? still : placed.loopPosePacket(this.nms, far, this.tick, unturned, busy);
                if (!unturned) {
                    stillLoops = far;
                    still = pose;
                }
                if (pose != null) {
                    this.nms.send(viewer.player, pose);
                }
            }
            Nearby near = viewer.near(placed);
            if (near != null) {
                // the direction of the player from the block changed: worked out again at the next tick, and the
                // parts sent their rest pose again are turned back towards him
                near.settledMoves = -1;
                if (rested) {
                    near.looking = false;
                }
            }
        }
    }

    /**
     * Stores where an operator left a block, and takes its interactions and collisions there.
     */
    synchronized void commitShift(PlacedDisplay placed) {
        placed.gliding = false;
        if (placed.model.spin != null && !placed.viewers.isEmpty()) {
            // the operator's moves gave every entity their glide: the spinning parts get that of the spin back, and spin
            // again or no longer (a block put on its side does not spin)
            boolean wheel = placed.model.spin.wheel();
            Object glide = wheel ? null : placed.spinGlidePacket(this.nms);
            Object turn = wheel ? null : placed.spinPacket(this.nms, placed.spins() ? placed.model.spin.angle(this.tick) : 0f);
            for (Viewer viewer : placed.viewers) {
                if (isCalmed(viewer, placed)) {
                    continue;
                }
                if (wheel) {
                    turnWheel(viewer, placed, placed.spins());
                    continue;
                }
                this.nms.send(viewer.player, glide);
                this.nms.send(viewer.player, turn);
            }
            if (placed.spins()) {
                this.spinning.add(placed);
            } else {
                this.spinning.remove(placed);
            }
        }
        Block block = placed.world.getBlockAt(placed.x, placed.y, placed.z);
        CustomBlockData data = new CustomBlockData(block, this.plugin);
        String text = placed.shiftText();
        if (text == null) {
            data.remove(CustomBlockKey.SHIFT);
        } else {
            data.set(CustomBlockKey.SHIFT, PersistentDataType.STRING, text);
        }
        layHitbox(placed, data);
        // its click boxes were summoned again
        guardHitbox(placed, data);
        stand(placed);
    }

    /**
     * Takes the interactions and collisions of a block where its shift puts its model, shaped as the model now lies.
     */
    private void layHitbox(PlacedDisplay placed, CustomBlockData data) {
        if (this.plugin.getCustomBlockService() instanceof BDCCustomBlockService service
                && service.layHitbox(data, placed.base(), placed.placedPose(placed.model.elements.get(0).pitch()), placed.hitboxShift, placed.shift)) {
            System.arraycopy(placed.shift, 0, placed.hitboxShift, 0, 6);
        }
    }

    /**
     * A hit that does not break the block yet: its model rocks the way a boat does, its top tipped away from the
     * hitter around the middle of its floor, then swinging back past its rest, a little forward again and to rest,
     * over {@code ticks}. Sent to the players who see it, nothing on the ticks in between: their clients glide
     * between the four poses. A model something else moves (an animation, a loop, a look-at, an operator) does not
     * rock.
     *
     * @param degrees how far its top tips at first
     * @return the middle of what the model draws, in the world, for the bits of the hit; null when no model of this
     * renderer stands there
     */
    @Nullable
    public synchronized org.bukkit.util.Vector rock(Location block, Location hitter, double degrees, int ticks) {
        if (block.getWorld() == null) {
            return null;
        }
        PlacedDisplay placed = find(block.getWorld(), block.getBlockX(), block.getBlockY(), block.getBlockZ());
        if (placed == null || placed.model == null) {
            return null;
        }
        org.joml.Vector3d middle = placed.worldPoint(placed.model.centre());
        if (degrees > 0 && ticks >= 3 && this.nms.canAnimate() && placed.rockable() && !placed.viewers.isEmpty()) {
            org.joml.Vector3d pivot = placed.worldPoint(placed.sizeAnchor());
            double dx = pivot.x - hitter.getX();
            double dz = pivot.z - hitter.getZ();
            double length = Math.sqrt(dx * dx + dz * dz);
            if (length < 1e-3) {
                dx = 1;
                dz = 0;
                length = 1;
            }
            // up x (direction away from the hitter): a positive turn about it tips the top away from him
            org.joml.Vector3d axis = new org.joml.Vector3d(dz / length, 0, -dx / length);
            double angle = Math.toRadians(degrees);
            int rock = ++placed.rocks;
            // each pose and the ticks the clients glide to it over: out, back past the rest, forward again, rest
            int at = 0;
            for (int step = 0; step < ROCK_SWINGS.length; step++) {
                int glide = step == ROCK_SWINGS.length - 1
                        ? Math.max(1, ticks - at)
                        : Math.max(1, (int) Math.round(ticks * ROCK_SHARES[step]));
                double swingAngle = angle * ROCK_SWINGS[step];
                boolean last = step == ROCK_SWINGS.length - 1;
                if (at == 0) {
                    sendRock(placed, axis, pivot, swingAngle, glide);
                } else {
                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> rockStep(placed, rock, axis, pivot, swingAngle, glide, last), at);
                }
                at += glide;
            }
        }
        return new org.bukkit.util.Vector(middle.x, middle.y, middle.z);
    }

    /**
     * The poses of a rock, as shares of its first tilt, and the share of its ticks each one is glided to over (the
     * last one gets what is left): a damped swing, the way a boat rocks.
     */
    private static final double[] ROCK_SWINGS = {1, -0.55, 0.22, 0};
    private static final double[] ROCK_SHARES = {0.25, 0.33, 0.25};

    /**
     * The next pose of a rock, unless a newer hit took it over or the block is gone. The rest pose is always sent: an
     * animation started meanwhile poses again the parts it moves.
     */
    private synchronized void rockStep(PlacedDisplay placed, int rock, org.joml.Vector3d axis, org.joml.Vector3d pivot,
                                       double angle, int ticks, boolean last) {
        if (placed.rocks != rock || find(placed.world, placed.x, placed.y, placed.z) != placed || placed.model == null
                || placed.entityIds == null || (!last && !placed.rockable())) {
            return;
        }
        sendRock(placed, axis, pivot, angle, ticks);
    }

    private void sendRock(PlacedDisplay placed, org.joml.Vector3d axis, org.joml.Vector3d pivot, double angle, int ticks) {
        org.joml.Quaterniond turn = angle == 0 ? null : new org.joml.Quaterniond().rotationAxis(angle, axis.x, axis.y, axis.z);
        Object packet = placed.rockPacket(this.nms, turn, pivot, ticks);
        for (Viewer viewer : placed.viewers) {
            this.nms.send(viewer.player, packet);
        }
    }

    /**
     * Where the item of a broken block appears: in the middle of the model, where an operator may have moved it.
     *
     * @return null when the block was not moved
     */
    @Nullable
    public synchronized Location dropPoint(Location block) {
        PlacedDisplay placed = block.getWorld() == null ? null : find(block.getWorld(), block.getBlockX(), block.getBlockY(), block.getBlockZ());
        if (placed == null || !placed.isShifted()) {
            return null;
        }
        float pitch = placed.model.elements.get(0).pitch();
        org.joml.Vector3d pivot = placed.pivot(pitch);
        return new Location(placed.world, pivot.x, placed.pose(pitch)[1] + 0.25, pivot.z);
    }

    // ---------- What an administrator sets on one block ----------

    /**
     * What an administrator set on the custom block of a block, null for one that follows its file (or that is not
     * shown through packets).
     */
    @Nullable
    public synchronized BlockSettings settingsAt(@Nullable Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        PlacedDisplay placed = find(location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        return placed == null ? null : placed.settings;
    }

    /**
     * Whether an administrator made the custom block of a block unbreakable by hits.
     */
    public synchronized boolean protects(@Nullable Location location) {
        BlockSettings settings = settingsAt(location);
        return settings != null && !settings.breakable;
    }

    /**
     * The blocks shown through packets in a world, within a distance of a point, that an administrator set something on.
     */
    synchronized List<PlacedDisplay> withSettings(World world, Location around, double distance) {
        List<PlacedDisplay> found = new ArrayList<>();
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(world.getUID());
        if (chunks == null) {
            return found;
        }
        for (List<PlacedDisplay> list : chunks.values()) {
            for (PlacedDisplay placed : list) {
                if (placed.settings != null && around.distanceSquared(placed.base()) <= distance * distance) {
                    found.add(placed);
                }
            }
        }
        found.sort(java.util.Comparator.comparingDouble(placed -> around.distanceSquared(placed.base())));
        return found;
    }

    /**
     * Gives a block what an administrator set on it: stored with the block, and shown at once to those who see it.
     *
     * @param settings null (or nothing set) for a block that follows its file again
     * @return false when its hitbox changed but could not be summoned again at once (it is at its next read)
     */
    synchronized boolean applySettings(PlacedDisplay placed, @Nullable BlockSettings settings) {
        if (settings != null && settings.isDefault()) {
            settings = null;
        }
        boolean loopedBefore = placed.loops();
        int distanceBefore = placed.viewDistance();
        int aboveBefore = placed.viewAbove();
        int belowBefore = placed.viewBelow();
        String hitboxBefore = BlockSettings.hitboxKey(placed.settings);
        placed.settings = settings;

        CustomBlockData data = new CustomBlockData(placed.world.getBlockAt(placed.x, placed.y, placed.z), this.plugin);
        String text = settings == null ? null : settings.write();
        if (text == null) {
            data.remove(CustomBlockKey.SETTINGS);
        } else {
            data.set(CustomBlockKey.SETTINGS, PersistentDataType.STRING, text);
        }

        if (loopedBefore != placed.loops()) {
            if (placed.loops()) {
                if (!placed.viewers.isEmpty()) {
                    this.looping.add(placed);
                    for (Viewer viewer : placed.viewers) {
                        calm(viewer, placed);
                        // a player watching an animation played for him alone gets the loops once it ends
                        if (!placed.privateFor.contains(viewer.player.getUniqueId())) {
                            catchUp(viewer, placed);
                        }
                    }
                }
            } else {
                this.looping.remove(placed);
                this.spinning.remove(placed);
                List<DisplayAnimation> animations = placed.model.animations;
                // the parts an animation everyone sees plays stay with it
                boolean[] busy = this.playing.contains(placed) ? placed.busyParts(this.tick) : null;
                for (int i = 0; i < animations.size(); i++) {
                    if (animations.get(i).trigger != DisplayAnimation.Trigger.LOOP) {
                        continue;
                    }
                    Object packet = placed.restPacket(this.nms, i, 0, false, busy);
                    for (Viewer viewer : placed.viewers) {
                        if (packet != null && !placed.privateFor.contains(viewer.player.getUniqueId())) {
                            this.nms.send(viewer.player, packet);
                            Nearby near = viewer.near(placed);
                            if (near != null) {
                                // the parts turned towards him were put back at rest too: turned to him again
                                near.looking = false;
                            }
                        }
                    }
                }
            }
            if (placed.model.hasCarrier() && !placed.viewers.isEmpty()) {
                // the whole model at once where the frames now playing have it, as its parts
                carrierToLoops(placed);
            }
            if (placed.model.spin != null && !placed.viewers.isEmpty()) {
                // the spin stops and starts with the loops: back to rest, or on from where it is
                boolean wheel = placed.model.spin.wheel();
                Object packet = wheel ? null : placed.spinPacket(this.nms, placed.spins() ? placed.model.spin.angle(this.tick) : 0f);
                for (Viewer viewer : placed.viewers) {
                    if (wheel && !isCalmed(viewer, placed)) {
                        turnWheel(viewer, placed, placed.spins());
                    } else if (!isCalmed(viewer, placed)) {
                        this.nms.send(viewer.player, packet);
                    }
                }
                if (placed.spins()) {
                    this.spinning.add(placed);
                } else {
                    this.spinning.remove(placed);
                }
            }
        }

        if (distanceBefore != placed.viewDistance() || aboveBefore != placed.viewAbove() || belowBefore != placed.viewBelow()) {
            // players moving look that much further for blocks; everyone in the world works out again what they see
            this.farthest = Math.max(this.farthest, placed.viewDistance());
            for (Viewer viewer : this.viewers.values()) {
                if (placed.world.getUID().equals(viewer.world)) {
                    viewer.stale = true;
                }
            }
        }

        return hitboxBefore.equals(BlockSettings.hitboxKey(settings)) || rebuildHitbox(placed, data);
    }

    /**
     * Summons the click boxes and collisions of a block again after its hitbox settings changed, where its model
     * stands. When one of its entities is not loaded, they are summoned again the next time the block is read.
     *
     * @return whether they were summoned again at once
     */
    synchronized boolean rebuildHitbox(PlacedDisplay placed, CustomBlockData data) {
        if (!(this.plugin.getCustomBlockService() instanceof BDCCustomBlockService service) || !service.rebuildHitbox(data, placed.base())) {
            // the stored description no longer matches: the next read of the block summons them again
            data.remove(CustomBlockKey.HITBOX);
            return false;
        }
        placed.resetHitboxShift();
        if (placed.isShifted()) {
            layHitbox(placed, data);
        }
        guardHitbox(placed, data);
        return true;
    }

    /**
     * The click boxes and collisions a block has now, as boxes in the world: min x, y, z, max x, y, z, then 1 for a
     * collision and 0 for a click box. Empty for a block whose entities are not loaded.
     */
    synchronized List<double[]> hitboxOf(PlacedDisplay placed) {
        List<double[]> boxes = new ArrayList<>();
        CustomBlockData data = new CustomBlockData(placed.world.getBlockAt(placed.x, placed.y, placed.z), this.plugin);
        for (org.bukkit.NamespacedKey key : List.of(CustomBlockKey.INTERACTION_UUID, CustomBlockKey.COLLISION_UUID)) {
            UUID[] uuids = data.get(key, PersistentDataTypes.UUID_ARRAY);
            if (uuids == null) {
                continue;
            }
            for (UUID uuid : uuids) {
                Entity entity = Bukkit.getEntity(uuid);
                if (entity == null || !entity.isValid()) {
                    continue;
                }
                org.bukkit.util.BoundingBox box = entity.getBoundingBox();
                if (box.getVolume() <= 0) {
                    continue;
                }
                boxes.add(new double[]{box.getMinX(), box.getMinY(), box.getMinZ(), box.getMaxX(), box.getMaxY(), box.getMaxZ(),
                        key == CustomBlockKey.COLLISION_UUID ? 1 : 0});
            }
        }
        return boxes;
    }

    /**
     * Gives a block another size, keeping where it stands (see {@link PlacedDisplay#sizeAnchor()}), for everyone who
     * sees it, and stores it.
     */
    synchronized void resize(PlacedDisplay placed, double size) {
        double[] next = placed.shiftForSize(size);
        beginShift(placed);
        shift(placed, next[0], next[1], next[2], next[3], next[4], next[5]);
        commitShift(placed);
    }

    // ---------- Reload, reset, shutdown ----------

    /**
     * Shows every custom block from its file: called once the files have been read, at start and at reload. A block whose file says
     * something else than when its model was read stays as it is until the new one has been, then changes in one frame.
     *
     * @param done run on the server thread once every block shown is as its file says
     */
    public void reload(Runnable done) {
        long costs = Costs.begin();
        try {
            synchronized (this) {
                this.nms.gather();
                try {
                    showAgain(done);
                } finally {
                    this.nms.release();
                }
            }
            endReloads();
        } finally {
            Costs.end(Costs.Part.RELOAD, costs);
        }
    }

    private void showAgain(Runnable done) {
        this.options = ModelReader.options();
        // what is being read was asked with the files of before
        this.reading.clear();
        this.ahead.clear();
        this.unavailableModels.clear();
        this.reportedModels.clear();
        this.reportedConditions.clear();
        this.conversions.clear();
        // the chunks they stand for are found again by what they hold
        this.waiting.clear();
        warnWithoutPlaceholders();
        if (!isActive()) {
            showNothing();
        }
        for (Viewer viewer : this.viewers.values()) {
            // how far those with reduced effects are sent the blocks from may have changed
            viewer.stale |= viewer.reduced;
        }
        if (this.preview != null) {
            this.preview.reloaded();
        }
        Reload reload = new Reload(new HashSet<>(Set.of(SORTING)), done);
        this.reloads.add(reload);
        // taken here: the server changes its list of worlds on this thread
        List<World> worlds = Bukkit.getWorlds();
        this.reader.execute(ModelReader.AT_ONCE, () -> {
            try {
                sort(reload, worlds);
            } finally {
                sorted(reload);
            }
        });
    }

    /**
     * Finds what a reload changes, and has it read. A model whose file says what it said stays, and its blocks with it: they are not even
     * sent again. Done by a worker.
     */
    private void sort(Reload reload, List<World> worlds) {
        for (World world : worlds) {
            int range = range(world);
            synchronized (this) {
                this.ranges.put(world.getName(), range);
            }
        }
        List<String> changed = new ArrayList<>();
        for (String name : this.models.keySet()) {
            if (FormerNames.isFormer(name) || !unchanged(name)) {
                changed.add(name);
            }
        }
        for (String name : changed) {
            synchronized (this) {
                ModelReader.Task task = request(name, ModelReader.SOON);
                reload.left().add(name);
                if (task == null) {
                    // its file is gone
                    this.finished.add(() -> withdraw(name));
                }
            }
        }
        // the chunks that hold more than what is shown of them: blocks whose file was missing or drew nothing, chunks loaded before the
        // files were read, blocks to convert
        IslandDecorations decorations = this.plugin.getIslandDecorations();
        decorations.forEachChunk((world, chunkX, chunkZ, blocks) -> {
            Map<Long, List<PlacedDisplay>> chunks = this.index.get(world.getUID());
            List<PlacedDisplay> shown = chunks == null ? null : chunks.get(chunkKey(chunkX, chunkZ));
            if (blocks != (shown == null ? 0 : shown.size()) && world.isChunkLoaded(chunkX, chunkZ)) {
                this.tasks.add(new ChunkTask(world.getUID(), chunkX, chunkZ, false));
            }
        });
    }

    /**
     * What a reload changes has been found, or could not be: it ends once that has been read, and the models that are not are read in advance.
     */
    private void sorted(Reload reload) {
        synchronized (this) {
            reload.left().remove(SORTING);
        }
        if (isActive()) {
            this.ahead.addAll(this.plugin.getIslandDecorations().placedNames());
            this.ahead.addAll(this.plugin.getCustomBlockService().getStorage().getNames());
            for (int i = 0; i < this.reader.workers(); i++) {
                this.reader.execute(ModelReader.AHEAD, this::readAhead);
            }
        }
    }

    /**
     * Packet display is off: nothing is shown any more, and every block is given its display entities back.
     */
    private void showNothing() {
        for (Map<Long, List<PlacedDisplay>> chunks : this.shownModels.values()) {
            chunks.values().forEach(list -> list.forEach(this::drop));
        }
        this.shownModels.clear();
        for (Map<Long, List<PlacedDisplay>> chunks : this.index.values()) {
            chunks.values().forEach(list -> list.forEach(placed -> {
                hide(placed);
                this.playing.remove(placed);
            }));
        }
        this.index.clear();
        this.models.clear();
        this.modelPrints.clear();
    }

    /**
     * Runs what waited for the end of the reloads that are over.
     */
    private void endReloads() {
        List<Runnable> over = null;
        synchronized (this) {
            for (Iterator<Reload> iterator = this.reloads.iterator(); iterator.hasNext(); ) {
                Reload reload = iterator.next();
                if (reload.left().isEmpty()) {
                    iterator.remove();
                    over = over == null ? new ArrayList<>(1) : over;
                    over.add(reload.done());
                }
            }
            if (over != null) {
                count();
            }
        }
        if (over != null) {
            over.forEach(Runnable::run);
        }
    }

    /**
     * How far players look for blocks and whether some are only seen at times, from what is in service.
     */
    private void count() {
        this.farthest = 0;
        this.anyConditional = false;
        this.models.values().forEach(this::counted);
        for (Map<Long, List<PlacedDisplay>> chunks : this.index.values()) {
            for (List<PlacedDisplay> list : chunks.values()) {
                for (PlacedDisplay placed : list) {
                    if (placed.settings != null) {
                        this.farthest = Math.max(this.farthest, placed.settings.viewDistance);
                    }
                }
            }
        }
    }

    /**
     * Whether the file of a custom block says what it said when its model was read; false when it cannot be told.
     */
    private boolean unchanged(String name) {
        String print = ModelReader.Source.print(file(name), this.options);
        return print != null && print.equals(this.modelPrints.get(name));
    }

    /**
     * Players moving look as far for blocks as a model is seen, and for those they may see only at times.
     */
    private void counted(DisplayModel model) {
        this.farthest = Math.max(this.farthest, model.viewDistance);
        this.anyConditional |= model.conditional();
    }

    /**
     * Reads the next of the models to read in advance, then lets the worker go to what is waited for before the one after: the first
     * player who sees a model, the first plugin that shows it, finds it ready.
     */
    private void readAhead() {
        ModelReader.Task task = null;
        String name;
        while (task == null && (name = this.ahead.poll()) != null) {
            synchronized (this) {
                if (isActive() && !this.models.containsKey(name) && !isUnavailable(name) && !this.reading.containsKey(name)) {
                    task = request(name, ModelReader.BY_CALLER);
                }
            }
        }
        if (task != null) {
            task.run();
            this.reader.execute(ModelReader.AHEAD, this::readAhead);
        }
    }

    /**
     * Shows again from its file every placed block and every model shown for another plugin of one custom block,
     * once that file alone has been read again ({@code /bdc reload <block>}): the others are left as they are. They stay as they are
     * until their new model has been read, then change in one frame. A block whose file is gone or draws nothing any more stops being
     * shown, as at a whole reload.
     *
     * @param done run on the server thread once they are as their file says
     */
    public void reload(String name, Runnable done) {
        synchronized (this) {
            this.reading.remove(name);
            this.unavailableModels.remove(name);
            this.reportedModels.remove(name);
            Set<String> left = new HashSet<>();
            if (isActive()) {
                left.add(name);
                this.reloads.add(new Reload(left, done));
                if (request(name, ModelReader.AT_ONCE) == null) {
                    withdraw(name);
                }
                if (this.preview != null) {
                    this.preview.reloaded();
                }
            } else {
                this.reloads.add(new Reload(left, done));
            }
        }
        endReloads();
    }

    /**
     * Forgets the custom blocks of a chunk whose content is being wiped, an island being deleted for instance: their
     * data would otherwise outlive them and show them again. A chunk that is not loaded is cleaned when it next
     * loads.
     */
    public synchronized void resetChunk(World world, int chunkX, int chunkZ) {
        if (world.isChunkLoaded(chunkX, chunkZ)) {
            wipe(world.getChunkAt(chunkX, chunkZ));
            return;
        }
        String key = registryKey(world, chunkX, chunkZ);
        IslandDecorations decorations = this.plugin.getIslandDecorations();
        // a chunk holding custom blocks shown otherwise (no model file, display entities of their own) is wiped too:
        // the island counts would otherwise find them again when it loads
        if (this.registry.replace(key, Boolean.FALSE, Boolean.TRUE)
                || decorations != null && decorations.holdsCustomBlocks(world.getName(), chunkX, chunkZ) && this.registry.putIfAbsent(key, Boolean.TRUE) == null) {
            this.registryDirty = true;
        }
        if (decorations != null) {
            decorations.cleared(world, chunkX, chunkZ);
        }
    }

    /**
     * Whether a chunk not loaded when it was wiped waits to be cleaned of its custom blocks when it next loads.
     */
    public boolean isResetPending(World world, int chunkX, int chunkZ) {
        return Boolean.TRUE.equals(this.registry.get(registryKey(world, chunkX, chunkZ)));
    }

    /**
     * Removes the display entities from the clients: the plugin is being disabled.
     */
    public synchronized void shutdown() {
        if (this.preview != null) {
            this.preview.clear();
        }
        for (Map<Long, List<PlacedDisplay>> chunks : this.shownModels.values()) {
            chunks.values().forEach(list -> list.forEach(this::drop));
        }
        this.shownModels.clear();
        for (Map<Long, List<PlacedDisplay>> chunks : this.index.values()) {
            for (List<PlacedDisplay> list : chunks.values()) {
                list.forEach(this::hide);
            }
        }
        this.index.clear();
        this.viewers.clear();
        this.looping.clear();
        this.spinning.clear();
        this.playing.clear();
        this.privatePlays.clear();
        this.comingBack.clear();
        this.attentive.clear();
        IslandDecorations decorations = this.plugin.getIslandDecorations();
        if (this.registryDirty || decorations != null && decorations.isDirty()) {
            this.registryDirty = false;
            saveRegistry(true);
        }
        this.reader.shutdown();
        this.finished.clear();
    }

    // ---------- Events ----------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        if (event.getChunk().isEntitiesLoaded()) {
            // else it is looked at once they are
            queue(event.getChunk());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        long costs = Costs.begin();
        try {
            queue(event.getChunk());
            guardLoaded(event.getEntities());
        } finally {
            Costs.end(Costs.Part.CHUNK_LOADS, costs);
        }
    }

    /**
     * Hides at once the interactions and collisions of blocks with a {@code display.visible-if} that come back with
     * their chunk, before anyone can click them: they may stand in another chunk than their block, read later.
     */
    private void guardLoaded(List<Entity> entities) {
        BDCCustomBlockConfigStorage storage = this.plugin.getCustomBlockStorage();
        if (!isActive() || !storage.hasConditional()) {
            return;
        }
        Map<Entity, byte[]> hidden = new HashMap<>();
        for (Entity entity : entities) {
            if (!(entity instanceof Interaction) && !(entity instanceof Shulker)) {
                continue;
            }
            String name = entity.getPersistentDataContainer().get(CustomBlockKey.NAME, PersistentDataType.STRING);
            if (name == null || !storage.isConditional(name)) {
                continue;
            }
            hitboxParts(entity).forEach(part -> part.setVisibleByDefault(false));
            byte[] place = entity.getPersistentDataContainer().get(CustomBlockKey.LOCATION, PersistentDataType.BYTE_ARRAY);
            if (place != null) {
                hidden.put(entity, place);
            }
        }
        if (hidden.isEmpty()) {
            return;
        }
        // where their block stands takes long to read: a worker does, then those who see it already are given them back
        this.reader.execute(ModelReader.AT_ONCE, () -> hidden.forEach((entity, place) -> {
            Location at = PersistentDataTypes.LOCATION.fromPrimitive(place, entity.getPersistentDataContainer().getAdapterContext());
            this.finished.add(() -> {
                PlacedDisplay placed = at == null || !entity.isValid() ? null : find(entity.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
                if (placed != null) {
                    for (Viewer viewer : placed.viewers) {
                        for (Entity part : hitboxParts(entity)) {
                            viewer.player.showEntity(this.plugin, part);
                        }
                    }
                }
            });
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(chunk.getWorld().getUID());
        if (chunks != null && chunks.containsKey(chunkKey(chunk.getX(), chunk.getZ())) || showsIn(chunk)) {
            this.tasks.add(new ChunkTask(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ(), true));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldUnload(WorldUnloadEvent event) {
        synchronized (this) {
            Map<Long, List<PlacedDisplay>> chunks = this.index.remove(event.getWorld().getUID());
            if (chunks != null) {
                chunks.values().forEach(list -> list.forEach(this::hide));
            }
            Map<Long, List<PlacedDisplay>> models = this.shownModels.remove(event.getWorld().getUID());
            if (models != null) {
                models.values().forEach(list -> list.forEach(this::drop));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        me.general_breddok.blockdisplaycreator.custom.InteractionHandlerDta.forget(event.getPlayer().getUniqueId());
        synchronized (this) {
            UUID id = event.getPlayer().getUniqueId();
            Viewer viewer = this.viewers.remove(id);
            if (viewer != null) {
                forget(viewer);
            }
            List<PrivatePlay> plays = this.privatePlays.remove(id);
            if (plays != null) {
                plays.forEach(play -> {
                    play.placed.privateFor.remove(id);
                    play.placed.privateStamp++;
                });
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        clientCleared(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        clientCleared(event.getPlayer());
    }

    /**
     * A client that changes world or respawns drops every entity it knew: what it was shown has to be sent again.
     */
    private synchronized void clientCleared(Player player) {
        Viewer viewer = this.viewers.get(player.getUniqueId());
        if (viewer != null) {
            forget(viewer);
        }
    }

    /**
     * Only the chunks that hold custom blocks, or are thought to, are worth reading: most hold none, or the data of other plugins.
     */
    private void queue(Chunk chunk) {
        World world = chunk.getWorld();
        if (ChunkData.holdsBlocks(chunk.getPersistentDataContainer())
                || this.plugin.getIslandDecorations().holdsCustomBlocks(world.getName(), chunk.getX(), chunk.getZ())
                || Boolean.TRUE.equals(this.registry.get(registryKey(world, chunk.getX(), chunk.getZ())))) {
            this.tasks.add(new ChunkTask(world.getUID(), chunk.getX(), chunk.getZ(), false));
        }
    }

    // ---------- Every tick ----------

    private void tick() {
        Costs.nextTick();
        synchronized (this) {
            long begun = System.nanoTime();
            // every player gets what all the blocks send him at this tick in one go
            this.nms.gather();
            try {
                advance();
            } finally {
                long costs = Costs.begin();
                try {
                    this.nms.release();
                } finally {
                    Costs.end(Costs.Part.SENDING, costs);
                }
            }
            long spent = System.nanoTime() - begun;
            this.tickNanos += spent;
            this.tickMost = Math.max(this.tickMost, spent);
            this.tickCount++;
        }
        if (!this.reloads.isEmpty()) {
            endReloads();
        }
    }

    private void advance() {
        if (!this.finished.isEmpty()) {
            long costs = Costs.begin();
            takeFinished();
            Costs.end(Costs.Part.ARRIVALS, costs);
        }
        if (!this.tasks.isEmpty() || !this.conversions.isEmpty()) {
            long costs = Costs.begin();
            takeChunks();
            convert();
            Costs.end(Costs.Part.CHUNKS, costs);
        }

        this.tick++;
        long frames = Costs.begin();
        // before the frames: a frame that moves the parts turned towards a player goes to him from its first tick
        attend();
        long animating = System.nanoTime();
        if (!this.comingBack.isEmpty()) {
            // the holds ending at this tick, before its frames: those go to them whole
            endHolds();
        }
        animate();
        if (!this.comingBack.isEmpty()) {
            // after the frames of this tick, which go to them already
            putBack();
        }
        long animated = System.nanoTime();
        this.animateNanos += animated - animating;
        Costs.end(Costs.Part.FRAMES, frames);
        if (this.tick % MODEL_RETRY_PERIOD == 0 && !this.waiting.isEmpty()) {
            // what could not be read may be now
            for (String name : List.copyOf(this.waiting.keySet())) {
                if (!isUnavailable(name)) {
                    request(name, ModelReader.AHEAD);
                }
            }
        }
        long places = Costs.begin();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (Math.floorMod(this.tick + player.getEntityId(), VIEWER_PERIOD) != 0) {
                // they share out the ticks of the period
                continue;
            }
            try {
                update(player);
            } catch (RuntimeException | LinkageError e) {
                // the other players still get the blocks around them; said once, it would come back
                if (this.reportedModels.add("update " + e)) {
                    this.plugin.getLogger().log(Level.WARNING, "Could not send " + player.getName() + " the custom blocks around him", e);
                }
            }
        }
        this.placesNanos += System.nanoTime() - animated;
        Costs.end(Costs.Part.PLAYERS, places);
        long walls = Costs.begin();
        for (Viewer viewer : this.viewers.values()) {
            if (viewer.veil != null) {
                veil(viewer);
            }
        }
        Costs.end(Costs.Part.WALLS, walls);
        if (this.anyConditional) {
            long costs = Costs.begin();
            for (Viewer viewer : this.viewers.values()) {
                if (Math.floorMod(this.tick + viewer.turn, VISIBILITY_PERIOD) == 0) {
                    recheck(viewer);
                }
            }
            Costs.end(Costs.Part.VISIBLE_IF, costs);
        }
        if (this.tick % REGISTRY_SAVE_PERIOD == 0 && (this.registryDirty || this.plugin.getIslandDecorations() != null && this.plugin.getIslandDecorations().isDirty())) {
            this.registryDirty = false;
            saveRegistry(false);
        }
    }

    /**
     * Has the client of a player stop drawing what walls now hide from him, and draw again what they no longer do.
     */
    private void veil(Viewer viewer) {
        try {
            viewer.veil.tick(this.nms, viewer);
        } catch (RuntimeException | LinkageError e) {
            // everything is drawn, as without it; said once, it would come back
            viewer.veil.lift(this.nms, viewer);
            viewer.veil = null;
            if (this.reportedModels.add("walls " + e)) {
                this.plugin.getLogger().log(Level.WARNING, "Could not hide from " + viewer.player.getName() + " the custom blocks behind walls", e);
            }
        }
    }

    /**
     * How long a tick takes in what the workers did, and looks at the chunks that loaded: past that, the rest is for the ticks after. Many
     * full islands may load at once.
     */
    private static final long ARRIVALS_NANOS = 300_000L;

    /**
     * Puts in service what the workers were done with when the tick began.
     */
    private void takeFinished() {
        long end = System.nanoTime() + ARRIVALS_NANOS;
        for (int left = this.finished.size(); left > 0 && System.nanoTime() < end; left--) {
            Runnable arrival = this.finished.poll();
            if (arrival == null) {
                return;
            }
            try {
                arrival.run();
            } catch (RuntimeException | LinkageError e) {
                this.plugin.getLogger().log(Level.WARNING, "Could not show custom blocks", e);
            }
        }
    }

    /**
     * Looks at the chunks that loaded and unloaded since the last tick, and at those that waited for a model.
     */
    private void takeChunks() {
        Set<ChunkTask> looked = new HashSet<>();
        long end = System.nanoTime() + ARRIVALS_NANOS;
        ChunkTask task;
        while (System.nanoTime() < end && (task = this.tasks.poll()) != null) {
            World world = Bukkit.getWorld(task.world());
            if (world == null) {
                continue;
            }
            try {
                if (task.unload()) {
                    unload(world, task.x(), task.z());
                    looked.remove(new ChunkTask(task.world(), task.x(), task.z(), false));
                } else if (looked.add(task)) {
                    look(world, task.x(), task.z());
                }
            } catch (RuntimeException e) {
                this.plugin.getLogger().log(Level.WARNING, "Could not read the custom blocks of chunk " + task.x() + " " + task.z() + " in " + world.getName(), e);
            }
        }
    }

    private void unload(World world, int chunkX, int chunkZ) {
        if (world.isChunkLoaded(chunkX, chunkZ)) {
            // loaded again since: its blocks are the same
            return;
        }
        dropModels(world, chunkX, chunkZ);
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(world.getUID());
        List<PlacedDisplay> list = chunks == null ? null : chunks.remove(chunkKey(chunkX, chunkZ));
        if (list != null) {
            list.forEach(this::hide);
        }
    }

    /**
     * A click box that stands in no world, to run beforehand what is done of those of the chunks (see
     * {@link me.general_breddok.blockdisplaycreator.util.Rehearsal}): null on a server where none can be made.
     */
    @Nullable
    public Interaction clickBoxOfNoWorld(String hoverName) {
        return this.nms.canMake() && this.nms.make("minecraft:interaction", this.nms.readNbt("{CustomName:\"" + hoverName + "\"}")) instanceof Interaction box ? box : null;
    }

    /**
     * A chunk past the border of any world: what is counted of it is that of none.
     */
    private static final int NOWHERE = 2_000_000;

    /**
     * Hands the workers the data of a chunk that stands nowhere, as those of the chunks that load, to run it beforehand.
     *
     * @param chunk data that holds no custom block: nothing is noted of it
     */
    public void rehearse(PersistentDataContainer chunk) {
        World world = Bukkit.getWorlds().get(0);
        Set<ChunkTask> looked = new HashSet<>();
        looked.add(new ChunkTask(world.getUID(), NOWHERE, NOWHERE, false));
        hand(world, NOWHERE, NOWHERE, chunk, Set.of());
    }

    /**
     * Checks conditions as those of a {@code display.visible-if} are, to run it beforehand.
     *
     * @param text a different one each time: what a text reads as is kept
     */
    public void rehearse(String text) {
        if (this.plugin.getDependentPluginsManager().isPlaceholderApiAvailable()) {
            me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(null, "%rehearsal_" + text + "%");
        }
        Condition.parse(text + " == é").test(java.util.function.UnaryOperator.identity());
    }

    /**
     * Has a worker prepare the custom blocks of a loaded chunk, from a copy of its data: they come back at the next tick, ready to be
     * shown. It waits for the entities of the chunk: the blocks placed with real display entities are recognised by them.
     */
    private void look(World world, int chunkX, int chunkZ) {
        if (!world.isChunkLoaded(chunkX, chunkZ)) {
            return;
        }
        Chunk chunk = world.getChunkAt(chunkX, chunkZ);
        if (!chunk.isEntitiesLoaded()) {
            // asked again once they are
            return;
        }
        if (Boolean.TRUE.equals(this.registry.get(registryKey(world, chunkX, chunkZ)))) {
            wipe(chunk);
            return;
        }
        PersistentDataContainer data = chunk.getPersistentDataContainer();
        if (data.isEmpty()) {
            return;
        }
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(world.getUID());
        List<PlacedDisplay> list = chunks == null ? null : chunks.get(chunkKey(chunkX, chunkZ));
        Set<Long> shown = new HashSet<>();
        if (list != null) {
            list.forEach(placed -> shown.add(blockKey(placed.x, placed.y, placed.z)));
        }
        hand(world, chunkX, chunkZ, data, shown);
    }

    private void hand(World world, int chunkX, int chunkZ, PersistentDataContainer data, Set<Long> shown) {
        IslandDecorations decorations = this.plugin.getIslandDecorations();
        DecorationTally before = decorations.tally(world, chunkX, chunkZ);
        PersistentDataContainer copy = ChunkData.copy(data);
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight();
        this.reader.execute(ModelReader.AT_ONCE, () -> {
            List<StoredBlock> stored = ChunkData.read(copy, chunkX, chunkZ, minY, maxY, (at, e) ->
                    this.plugin.getLogger().log(Level.WARNING, "Could not read the custom block at " + at + " in " + world.getName(), e));
            if (!decorations.counted(world, chunkX, chunkZ, before, DecorationTally.of(stored.stream().map(StoredBlock::name).filter(Objects::nonNull).toList()))) {
                this.tasks.add(new ChunkTask(world.getUID(), chunkX, chunkZ, false));
            }
            Content content = prepare(world, chunkX, chunkZ, stored, shown);
            if (!content.ready().isEmpty() || !content.others().isEmpty()) {
                this.finished.add(() -> place(content));
            }
        });
    }

    /**
     * Prepares the custom blocks of a chunk, but those already shown: how each one stands, and what it is sent.
     * One whose model is not in service has it read, and the chunk is looked at again once it is. Done by a worker.
     */
    private Content prepare(World world, int chunkX, int chunkZ, List<StoredBlock> stored, Set<Long> shown) {
        Content content = new Content(world, chunkX, chunkZ, new ArrayList<>(), new ArrayList<>());
        for (StoredBlock block : stored) {
            if (block.name() == null || block.displays() == null || block.rotation() == null || block.ownCommands()
                    || shown.contains(blockKey(block.x(), block.y(), block.z()))) {
                continue;
            }
            if (block.displays().length > 0 || !isActive()) {
                content.others().add(block);
                continue;
            }
            DisplayModel model = this.models.get(block.name());
            if (model == null) {
                synchronized (this) {
                    model = this.models.get(block.name());
                    if (model == null) {
                        awaits(block.name(), new ChunkTask(world.getUID(), chunkX, chunkZ, false));
                        continue;
                    }
                }
            }
            PlacedDisplay placed = new PlacedDisplay(world, block.x(), block.y(), block.z(), block.name(), block.rotation());
            placed.stored = block;
            placed.model = model;
            placed.placement(block.render());
            placed.shiftText(block.shift());
            placed.settings = BlockSettings.read(block.settings());
            placed.bind(model, this.nms);
            if (placed.stance == null) {
                placed.stance = model.stance(placed, this.nms);
            }
            content.ready().add(placed);
        }
        return content;
    }

    /**
     * Shows the custom blocks of a chunk a worker prepared, those that still stand there and that nothing showed meanwhile.
     */
    private void place(Content content) {
        World world = content.world();
        int chunkX = content.x();
        int chunkZ = content.z();
        if (Bukkit.getWorld(world.getUID()) != world || !world.isChunkLoaded(chunkX, chunkZ)) {
            return;
        }
        boolean active = isActive();
        PersistentDataContainer data = world.getChunkAt(chunkX, chunkZ).getPersistentDataContainer();
        Map<Long, List<PlacedDisplay>> chunks = chunks(world);
        long key = chunkKey(chunkX, chunkZ);
        List<PlacedDisplay> list = chunks.get(key);
        if (list == null) {
            list = new ArrayList<>(content.ready().size());
        }
        boolean again = false;
        for (PlacedDisplay placed : content.ready()) {
            if (isIndexed(list, placed.x, placed.y, placed.z) || !ChunkData.has(data, placed.x, placed.y, placed.z)) {
                // placed again, or broken, since its data was copied
                continue;
            }
            DisplayModel now = active ? this.models.get(placed.modelName) : null;
            if (now == null || now.elements != placed.model.elements) {
                // its file was read again since
                again = true;
                continue;
            }
            if (now != placed.model) {
                // its animations were smoothed since
                placed.rebindAnimations(now);
                stand(placed);
            }
            if (placed.settings != null) {
                this.farthest = Math.max(this.farthest, placed.settings.viewDistance);
            }
            checkHitbox(placed);
            list.add(placed);
            show(placed);
        }
        ChunkTask task = new ChunkTask(world.getUID(), chunkX, chunkZ, false);
        for (StoredBlock block : content.others()) {
            if (isIndexed(list, block.x(), block.y(), block.z()) || !ChunkData.has(data, block.x(), block.y(), block.z())) {
                continue;
            }
            if (block.displays().length > 0 == active) {
                // it has display entities and is to have none, or the other way round
                this.conversions.add(new Conversion(world, block.x(), block.y(), block.z()));
            } else if (active) {
                // packet display was turned on since
                again = true;
            }
        }
        if (!list.isEmpty()) {
            chunks.put(key, list);
            register(world, chunkX, chunkZ);
        }
        if (again) {
            this.tasks.add(task);
        }
    }

    /**
     * Notes that a chunk holds a block whose model is not in service: it is looked at again once it is.
     */
    private void awaits(String name, ChunkTask chunk) {
        this.waiting.computeIfAbsent(name, k -> new HashSet<>()).add(chunk);
        if (!isUnavailable(name)) {
            request(name, ModelReader.AT_ONCE);
        }
    }

    /**
     * Goes on with the blocks whose display entities have to be removed from the world, or summoned again in it.
     */
    private void convert() {
        long end = System.nanoTime() + CONVERSION_NANOS;
        Conversion next;
        while ((next = this.conversions.poll()) != null) {
            World world = next.world();
            int chunkX = next.x() >> 4;
            int chunkZ = next.z() >> 4;
            Chunk chunk = Bukkit.getWorld(world.getUID()) == world && world.isChunkLoaded(chunkX, chunkZ) ? world.getChunkAt(chunkX, chunkZ) : null;
            if (chunk != null && chunk.isEntitiesLoaded()) {
                Map<Long, List<PlacedDisplay>> chunks = chunks(world);
                long key = chunkKey(chunkX, chunkZ);
                List<PlacedDisplay> list = chunks.get(key);
                if (list == null) {
                    list = new ArrayList<>();
                }
                if (!isIndexed(list, next.x(), next.y(), next.z())) {
                    try {
                        read(world.getBlockAt(next.x(), next.y(), next.z()), chunk, list);
                    } catch (RuntimeException e) {
                        this.plugin.getLogger().log(Level.WARNING, "Could not read the custom block at " + next.x() + " " + next.y() + " " + next.z() + " in " + world.getName(), e);
                    }
                }
                if (!list.isEmpty()) {
                    chunks.put(key, list);
                    register(world, chunkX, chunkZ);
                }
            }
            if (System.nanoTime() > end) {
                return;
            }
        }
    }

    private static boolean isIndexed(List<PlacedDisplay> list, int x, int y, int z) {
        for (PlacedDisplay placed : list) {
            if (placed.x == x && placed.y == y && placed.z == z) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads one custom block of a chunk whose entities are loaded on the server thread, converts it if it is not shown the way the
     * configuration asks, and starts showing it: one whose data just changed, or that has display entities.
     */
    private void read(Block block, Chunk chunk, List<PlacedDisplay> list) {
        CustomBlockData data = new CustomBlockData(block, this.plugin);
        String name = FormerNames.now(data.get(CustomBlockKey.NAME, PersistentDataType.STRING));
        UUID[] displays = data.get(CustomBlockKey.DISPLAY_UUID, PersistentDataTypes.UUID_ARRAY);
        CustomBlockRotation rotation = data.get(CustomBlockKey.BLOCK_ROTATION, PersistentDataTypes.CUSTOM_BLOCK_ROTATION);
        if (name == null || displays == null || rotation == null || data.has(CustomBlockKey.DISPLAY_SPAWN_COMMAND)) {
            return;
        }
        boolean real = displays.length > 0;
        if (real && !isActive()) {
            return;
        }
        PlacedDisplay placed = new PlacedDisplay(block.getWorld(), block.getX(), block.getY(), block.getZ(), name, rotation);
        placed.placement(data.get(CustomBlockKey.RENDER, PersistentDataType.STRING));
        if (!isActive()) {
            // its real display entities are everyone's: so are its click boxes
            guardHitbox(placed, data);
            restore(placed, data);
            return;
        }
        DisplayModel model = this.models.get(name);
        if (model == null) {
            awaits(name, new ChunkTask(chunk.getWorld().getUID(), chunk.getX(), chunk.getZ(), false));
            return;
        }
        placed.model = model;
        if (real && !convert(placed, data, displays)) {
            return;
        }

        placed.shiftText(data.get(CustomBlockKey.SHIFT, PersistentDataType.STRING));
        placed.settings = BlockSettings.read(data.get(CustomBlockKey.SETTINGS, PersistentDataType.STRING));
        if (placed.settings != null) {
            this.farthest = Math.max(this.farthest, placed.settings.viewDistance);
        }
        refreshHitbox(placed, model, data);

        placed.bind(model, this.nms);
        stand(placed);
        guardHitbox(placed, data);
        list.add(placed);
        show(placed);
    }

    /**
     * Looks, for a block that comes back with its chunk, whether its interactions and collisions are still those its file describes, and
     * whether they are to be hidden: most often nothing is to be done, and nothing of the block is opened to know it.
     */
    private void checkHitbox(PlacedDisplay placed) {
        StoredBlock stored = placed.stored;
        placed.stored = null;
        boolean collides = placed.settings == null || placed.settings.keepsCollisions();
        if (!placed.model.hitboxSignature.equals(stored.hitbox()) || collides && isMissing(stored.collisions(), placed.model.collisions)
                || placed.isShifted() && !BDCCustomBlockService.HITBOX_LAYOUT_VERSION.equals(stored.layout())) {
            CustomBlockData data = new CustomBlockData(placed.world.getBlockAt(placed.x, placed.y, placed.z), this.plugin);
            refreshHitbox(placed, placed.model, data);
            guardHitbox(placed, data);
        } else if (placed.model.conditional() || stored.hidden()) {
            guardHitbox(placed, stored.interactions(), stored.collisions(), stored.hidden(), null);
        }
    }

    /**
     * Whether some of the collisions of a block are not in the world: gone, or in a chunk that is not loaded.
     */
    private static boolean isMissing(UUID[] collisions, int expected) {
        if (expected == 0) {
            return false;
        }
        if (collisions.length < expected) {
            return true;
        }
        for (UUID collision : collisions) {
            if (Bukkit.getEntity(collision) == null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Replaces the interactions and collisions of a placed block when its file no longer describes the ones it has:
     * a click box changed by hand, or a new scale.
     */
    private void refreshHitbox(PlacedDisplay placed, DisplayModel model, CustomBlockData data) {
        if (this.plugin.getCustomBlockService() instanceof BDCCustomBlockService service
                && (!model.hitboxSignature.equals(data.get(CustomBlockKey.HITBOX, PersistentDataType.STRING))
                || service.hasLostCollision(data, definition(placed.modelName), placed.base()))
                && service.refreshHitbox(data, placed.base())) {
            // the new entities stand around the placement: they go where the block was moved
            placed.resetHitboxShift();
            if (placed.isShifted()) {
                layHitbox(placed, data);
            }
            this.hitboxes++;
            scheduleSummary();
        } else if (placed.isShifted() && !BDCCustomBlockService.HITBOX_LAYOUT_VERSION.equals(data.get(CustomBlockKey.HITBOX_LAYOUT, PersistentDataType.STRING))) {
            // moved before click boxes followed a tipped model: they are laid out again where the model lies
            layHitbox(placed, data);
        }
    }

    /**
     * Replaces the real display entities of a placed custom block by its model. Nothing happens unless every one of
     * them is loaded: a block that lost part of its entities stays as it is.
     */
    private boolean convert(PlacedDisplay placed, CustomBlockData data, UUID[] displays) {
        List<Display> roots = new ArrayList<>(displays.length);
        for (UUID uuid : displays) {
            if (!(Bukkit.getEntity(uuid) instanceof Display display) || !display.isValid()) {
                return false;
            }
            roots.add(display);
        }
        Display first = roots.get(0);

        Location stored = CustomBlockKey.holder(first).getLocation();
        if (stored != null && stored.getBlockX() == placed.x && stored.getBlockY() == placed.y && stored.getBlockZ() == placed.z) {
            placed.baseX = stored.getX();
            placed.baseY = stored.getY();
            placed.baseZ = stored.getZ();
        }
        // entities that are not where the rotation of the block puts them keep their place
        Location actual = first.getLocation();
        double[] expected = placed.pose(placed.model.elements.get(0).pitch());
        if (Math.abs(actual.getX() - expected[0]) > 1.0E-3 || Math.abs(actual.getY() - expected[1]) > 1.0E-3 || Math.abs(actual.getZ() - expected[2]) > 1.0E-3
                || angleDistance(actual.getYaw(), (float) expected[3]) > 0.1f || angleDistance(actual.getPitch(), (float) expected[4]) > 0.1f) {
            placed.fixedPose = new double[]{actual.getX(), actual.getY(), actual.getZ(), actual.getYaw(), actual.getPitch()};
            this.moved++;
        }

        for (Display root : roots) {
            removeWithPassengers(root);
        }
        data.set(CustomBlockKey.DISPLAY_UUID, PersistentDataTypes.UUID_ARRAY, new UUID[0]);
        String placement = placed.placement();
        if (placement != null) {
            data.set(CustomBlockKey.RENDER, PersistentDataType.STRING, placement);
        }
        this.converted++;
        scheduleSummary();
        return true;
    }

    /**
     * Gives a custom block shown through packets its real display entities back.
     */
    private void restore(PlacedDisplay placed, CustomBlockData data) {
        if (placed.world.getBlockAt(placed.x, placed.y, placed.z).getChunk().isEntitiesLoaded()
                && this.plugin.getCustomBlockService() instanceof BDCCustomBlockService service) {
            AbstractCustomBlock definition = service.getStorage().getAbstractCustomBlock(placed.modelName);
            if (definition == null) {
                return;
            }
            List<UUID> vehicles = new ArrayList<>();
            if (service.summonDisplays(definition, placed.base(), placed.rotation, vehicles).isEmpty()) {
                return;
            }
            data.set(CustomBlockKey.DISPLAY_UUID, PersistentDataTypes.UUID_ARRAY, vehicles.toArray(UUID[]::new));
            data.remove(CustomBlockKey.RENDER);
            this.restored++;
            scheduleSummary();
        }
    }

    private static void removeWithPassengers(Entity entity) {
        for (Entity passenger : entity.getPassengers()) {
            removeWithPassengers(passenger);
        }
        entity.remove();
    }

    private static float angleDistance(float a, float b) {
        float distance = Math.abs(a - b) % 360f;
        return distance > 180f ? 360f - distance : distance;
    }

    /**
     * Removes the custom blocks of a chunk, data included.
     */
    private void wipe(Chunk chunk) {
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(chunk.getWorld().getUID());
        List<PlacedDisplay> list = chunks == null ? null : chunks.remove(chunkKey(chunk.getX(), chunk.getZ()));
        if (list != null) {
            list.forEach(this::hide);
        }
        unregister(chunk.getWorld(), chunk.getX(), chunk.getZ());
        ChunkData.clear(chunk.getPersistentDataContainer());
        IslandDecorations decorations = this.plugin.getIslandDecorations();
        if (decorations != null) {
            decorations.cleared(chunk.getWorld(), chunk.getX(), chunk.getZ());
        }
    }

    // ---------- Models ----------

    /**
     * Whether a model that could not be read is not worth trying again yet.
     */
    private boolean isUnavailable(String name) {
        return this.tick < this.unavailableModels.getOrDefault(name, 0);
    }

    /**
     * What the model of a custom block is to be read from, null when there is nothing to read: no file of that name, or one whose blocks
     * keep the display entities of the item they were placed with.
     */
    private ModelReader.@Nullable Source source(String name) {
        // the definition held by the storage and the text of its commands: a copy would be written out as text again
        BDCCustomBlockConfigStorage storage = this.plugin.getCustomBlockService().getStorage() instanceof BDCCustomBlockConfigStorage config ? config : null;
        // a file that was renamed is read by the name it has now only
        AbstractCustomBlock definition = FormerNames.isFormer(name) ? null : definition(name);
        if (definition == null) {
            this.unavailableModels.put(name, this.tick + MODEL_RETRY_PERIOD);
            return null;
        }
        if ("item".equals(definition.getSaveSystem())) {
            this.unavailableModels.put(name, Integer.MAX_VALUE);
            return null;
        }
        return new ModelReader.Source(name, definition, storage == null ? null : storage.getSummonTexts().get(name), file(name), this.options);
    }

    /**
     * Has a worker read a model, unless one already does or is about to. It is put in service at a later tick.
     *
     * @param urgency one of those of {@link ModelReader}
     * @return null when there is nothing to read
     */
    private ModelReader.@Nullable Task request(String name, int urgency) {
        ModelReader.Task task = this.reading.get(name);
        if (task != null) {
            if (urgency == ModelReader.AT_ONCE) {
                this.reader.hurry(task);
            }
            return task;
        }
        ModelReader.Source source = source(name);
        if (source == null) {
            return null;
        }
        task = this.reader.task(source, this::arrived);
        this.reading.put(name, task);
        if (urgency != ModelReader.BY_CALLER) {
            this.reader.execute(urgency, task);
        }
        return task;
    }

    /**
     * The model of a custom block for who cannot wait, a plugin that asks for it or a placement: read here when no worker has yet. The
     * other threads are not kept waiting meanwhile.
     *
     * @param again whether one that could not be read is worth another try
     * @return null when it cannot be read
     */
    @Nullable
    private DisplayModel readNow(@Nullable String asked, boolean again) {
        String name = FormerNames.now(asked);
        if (name == null) {
            return null;
        }
        ModelReader.Task task;
        synchronized (this) {
            task = this.reading.get(name);
            if (task == null) {
                DisplayModel model = this.models.get(name);
                if (model != null && (this.reloads.isEmpty() || unchanged(name))) {
                    return model;
                }
                if (again && this.unavailableModels.getOrDefault(name, 0) != Integer.MAX_VALUE) {
                    this.unavailableModels.remove(name);
                }
                task = isUnavailable(name) ? null : request(name, ModelReader.BY_CALLER);
                if (task == null) {
                    return null;
                }
            }
        }
        long costs = Costs.begin();
        try {
            task.now();
        } finally {
            Costs.end(Costs.Part.MODELS, costs);
        }
        synchronized (this) {
            accept(task);
            return this.models.get(name);
        }
    }

    /**
     * A model has been read, told on the thread that read it: one that nothing is shown with yet is put in service there, the server thread
     * has nothing to do with it.
     */
    private void arrived(ModelReader.Task task) {
        if (task.now().model() != null) {
            synchronized (this) {
                if (!this.models.containsKey(task.source.name())) {
                    accept(task);
                    return;
                }
            }
        }
        this.finished.add(() -> accept(task));
    }

    /**
     * Puts in service a model that has been read, unless it was already or its file was read again since.
     */
    private void accept(ModelReader.Task task) {
        String name = task.source.name();
        if (!this.reading.remove(name, task)) {
            return;
        }
        ModelReader.Reading read = task.now();
        if (read.inWorld()) {
            Chunk chunk = this.nms.inCommand() && !this.nms.canRunCommandsNow() ? null : chunkToReadIn(name);
            if (chunk == null) {
                // no chunk is loaded, or a command runs that cannot be set aside on this server: a little later
                this.reading.put(name, task);
                if (this.plugin.isEnabled()) {
                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                        synchronized (this) {
                            accept(task);
                        }
                    }, 5L);
                }
                return;
            }
            long costs = Costs.begin();
            try {
                read = this.reader.readInWorld(task.source, chunk);
            } finally {
                Costs.end(Costs.Part.MODELS, costs);
            }
        }
        DisplayModel model = read.model();
        if (model == null) {
            if (this.reportedModels.add(name)) {
                if (read.failure() != null) {
                    this.plugin.getLogger().log(Level.WARNING, "Could not read the display entities of the custom block " + name, read.failure());
                } else {
                    this.plugin.getLogger().warning("The summon commands of the custom block " + name + " created no display entity" + read.nothing());
                }
            }
            this.unavailableModels.put(name, this.tick + MODEL_RETRY_PERIOD);
            withdraw(name);
            return;
        }
        for (String problem : read.problems()) {
            this.plugin.getLogger().warning("Custom block " + name + ", " + problem);
        }
        this.unavailableModels.remove(name);
        String print = task.source.print();
        if (print == null) {
            this.modelPrints.remove(name);
        } else {
            this.modelPrints.put(name, print);
        }
        // the blocks of this model are shown as they are added
        counted(model);
        if (this.models.put(name, model) == null) {
            renewed(name);
        } else {
            renew(name, model);
        }
        Set<ChunkTask> chunks = this.waiting.remove(name);
        if (chunks != null) {
            this.tasks.addAll(chunks);
        }
        DisplayModel written = read.written();
        this.reader.smooth(name, read, lighter -> this.finished.add(() -> lighten(name, written, lighter)));
    }

    /**
     * A loaded chunk to read in the world a model that cannot be read otherwise: one that waits for it, else any.
     */
    @Nullable
    private Chunk chunkToReadIn(String name) {
        for (ChunkTask task : this.waiting.getOrDefault(name, Set.of())) {
            World world = Bukkit.getWorld(task.world());
            if (world != null && world.isChunkLoaded(task.x(), task.z()) && world.getChunkAt(task.x(), task.z()).isEntitiesLoaded()) {
                return world.getChunkAt(task.x(), task.z());
            }
        }
        return someLoadedChunk();
    }

    /**
     * A model goes, its file gone or drawing nothing any more: the blocks and the models shown with it do too. The blocks come back
     * once their file draws something again.
     */
    private void withdraw(String name) {
        renewed(name);
        this.modelPrints.remove(name);
        if (this.models.remove(name) == null) {
            return;
        }
        for (Map.Entry<UUID, Map<Long, List<PlacedDisplay>>> world : this.index.entrySet()) {
            for (Iterator<List<PlacedDisplay>> lists = world.getValue().values().iterator(); lists.hasNext(); ) {
                List<PlacedDisplay> list = lists.next();
                for (Iterator<PlacedDisplay> iterator = list.iterator(); iterator.hasNext(); ) {
                    PlacedDisplay placed = iterator.next();
                    if (placed.modelName.equals(name)) {
                        iterator.remove();
                        hide(placed);
                        this.playing.remove(placed);
                        ChunkTask again = new ChunkTask(world.getKey(), placed.chunkX(), placed.chunkZ(), false);
                        String now = FormerNames.now(name);
                        if (this.models.containsKey(now)) {
                            // its file was renamed, and read by its new name already
                            this.tasks.add(again);
                        } else {
                            this.waiting.computeIfAbsent(now, k -> new HashSet<>()).add(again);
                        }
                    }
                }
                if (list.isEmpty()) {
                    lists.remove();
                }
            }
        }
        for (Map<Long, List<PlacedDisplay>> chunks : this.shownModels.values()) {
            for (Iterator<List<PlacedDisplay>> lists = chunks.values().iterator(); lists.hasNext(); ) {
                List<PlacedDisplay> list = lists.next();
                for (Iterator<PlacedDisplay> iterator = list.iterator(); iterator.hasNext(); ) {
                    PlacedDisplay placed = iterator.next();
                    if (placed.modelName.equals(name)) {
                        iterator.remove();
                        drop(placed);
                    }
                }
                if (list.isEmpty()) {
                    lists.remove();
                }
            }
        }
    }

    /**
     * Gives the blocks and the models shown from a file the model it now has, once a worker has worked out what they are sent: until then
     * they stay as they are.
     */
    private void renew(String name, DisplayModel model) {
        Map<Stance.Way, PlacedDisplay> ways = new HashMap<>();
        for (PlacedDisplay placed : drawnFrom(name)) {
            PlacedDisplay twin = placed.twin(model);
            ways.putIfAbsent(twin.way(), twin);
        }
        if (ways.isEmpty()) {
            renewed(name);
            return;
        }
        this.reader.execute(ModelReader.AT_ONCE, () -> {
            List<Stance> stances = new ArrayList<>(ways.size());
            ways.values().forEach(twin -> stances.add(model.stance(twin, this.nms)));
            this.finished.add(() -> {
                replace(name, model);
                // kept until the blocks hold them
                Reference.reachabilityFence(stances);
            });
        });
    }

    /**
     * The blocks and the models of other plugins shown from a file.
     */
    private List<PlacedDisplay> drawnFrom(String name) {
        List<PlacedDisplay> drawn = new ArrayList<>();
        for (Map<Long, List<PlacedDisplay>> chunks : allChunks()) {
            for (List<PlacedDisplay> list : chunks.values()) {
                for (PlacedDisplay placed : list) {
                    if (placed.modelName.equals(name)) {
                        drawn.add(placed);
                    }
                }
            }
        }
        return drawn;
    }

    private void replace(String name, DisplayModel model) {
        DisplayModel now = this.models.get(name);
        if (now == null || now.elements != model.elements) {
            // gone or read again since: what comes of that is on its way
            return;
        }
        for (PlacedDisplay placed : drawnFrom(name)) {
            if (placed.model.elements != now.elements) {
                replace(placed, now);
            }
        }
        renewed(name);
    }

    /**
     * Shows a block, or a model shown for another plugin, with another model: those who see it are sent the new entities with word that
     * the old ones go, in the same frame. What was played for players on it is dropped.
     */
    private void replace(PlacedDisplay placed, DisplayModel model) {
        List<Viewer> viewers = leave(placed);
        int[] before = placed.allIds;
        this.playing.remove(placed);
        CustomBlockData data = null;
        if (placed.shownFor == null) {
            data = new CustomBlockData(placed.world.getBlockAt(placed.x, placed.y, placed.z), this.plugin);
            refreshHitbox(placed, model, data);
        }
        placed.bind(model, this.nms);
        stand(placed);
        if (data != null) {
            // a visible-if added, changed or removed applies to the blocks already placed
            guardHitbox(placed, data);
        }
        for (Viewer viewer : viewers) {
            if (!viewer.player.isOnline()) {
                continue;
            }
            if (placed.world.getUID().equals(viewer.world) && inRange(viewer, placed, HEIGHT_MARGIN)) {
                reach(viewer, placed);
            }
            if (!viewer.shown.contains(placed)) {
                // he is sent it no more: it is seen from less far now, or by others than him
                this.nms.send(viewer.player, this.nms.removePacket(before));
                unsent(viewer, placed, before);
            }
        }
        if (placed.shownFor == null) {
            show(placed);
        } else {
            showModel(placed);
        }
    }

    /**
     * The blocks of a model are as its file says: a reload no longer waits for them.
     */
    private void renewed(String name) {
        for (Reload reload : this.reloads) {
            reload.left().remove(name);
        }
    }

    /**
     * Has a worker work out what a block is sent when it stands as no other of its model does: until then, it works out each thing it is
     * sent on the server thread.
     */
    private void stand(PlacedDisplay placed) {
        if (placed.stance != null) {
            return;
        }
        DisplayModel model = placed.model;
        PlacedDisplay twin = placed.twin(model);
        this.reader.execute(ModelReader.AT_ONCE, () -> {
            Stance stance = model.stance(twin, this.nms);
            this.finished.add(() -> {
                if (stance != null && placed.stance == null && placed.model == model && placed.way().equals(stance.way)) {
                    placed.stance = stance;
                }
            });
        });
    }

    /**
     * Without PlaceholderAPI, the placeholders of a {@code display.visible-if} stay as written: said once, when the
     * files of the blocks have been read.
     */
    private void warnWithoutPlaceholders() {
        if (this.plugin.getDependentPluginsManager().isPlaceholderApiAvailable()
                || !(this.plugin.getCustomBlockService().getStorage() instanceof BDCCustomBlockConfigStorage storage)
                || storage.getCustomBlockRepository() == null) {
            return;
        }
        for (CustomBlockConfigurationFile file : storage.getCustomBlockRepository().getFiles()) {
            if (file.get(VISIBLE_IF) != null) {
                this.plugin.getLogger().warning("Custom block " + file.getName() + " has a " + VISIBLE_IF + ", but PlaceholderAPI is not installed: "
                        + "its placeholders stay as written, so its conditions are usually false");
                return;
            }
        }
    }

    @Nullable
    private CustomBlockConfigurationFile file(String name) {
        if (this.plugin.getCustomBlockService().getStorage() instanceof BDCCustomBlockConfigStorage storage
                && storage.getCustomBlockRepository() != null) {
            return storage.getCustomBlockRepository().getFile(name);
        }
        return null;
    }

    /**
     * Puts in service the model whose animations have just been smoothed. A block playing an animation started by a click, its placement
     * or a command takes it once that one has ended: its frames are counted by their place.
     *
     * @param written the model as it was read
     */
    private void lighten(String name, DisplayModel written, ModelReader.Lighter lighter) {
        DisplayModel current = this.models.get(name);
        if (current == null || current.elements != written.elements) {
            // read again since: the next reading takes what was worked out if it still holds
            return;
        }
        this.models.put(name, lighter.model());
        this.lightened++;
        this.updatesBefore += lighter.before();
        this.updatesAfter += lighter.after();
        scheduleSummary();
        lighten(name, lighter.model(), 0);
    }

    private void lighten(String name, DisplayModel model, int attempt) {
        if (this.models.get(name) != model) {
            return;
        }
        Set<PlacedDisplay> privately = new HashSet<>();
        this.privatePlays.values().forEach(plays -> plays.forEach(play -> privately.add(play.placed)));
        boolean busy = false;
        for (PlacedDisplay placed : drawnFrom(name)) {
            if (placed.model == model || placed.model.elements != model.elements) {
                continue;
            }
            boolean plays = privately.contains(placed) || !placed.privateFor.isEmpty();
            for (int i = 0; i < placed.model.animations.size() && !plays; i++) {
                plays = placed.model.animations.get(i).trigger != DisplayAnimation.Trigger.LOOP && placed.startedAt[i] >= 0;
            }
            if (plays) {
                busy = true;
            } else {
                placed.rebindAnimations(model);
                stand(placed);
            }
        }
        if (busy && attempt < 300 && this.plugin.isEnabled()) {
            Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                synchronized (this) {
                    lighten(name, model, attempt + 1);
                }
            }, 20L);
        }
    }

    // ---------- Who sees what ----------

    private void add(PlacedDisplay placed) {
        chunks(placed.world).computeIfAbsent(chunkKey(placed.chunkX(), placed.chunkZ()), k -> new ArrayList<>()).add(placed);
        register(placed.world, placed.chunkX(), placed.chunkZ());
        show(placed);
    }

    private Map<Long, List<PlacedDisplay>> chunks(World world) {
        return this.index.computeIfAbsent(world.getUID(), k -> new ConcurrentHashMap<>());
    }

    /**
     * Sends a custom block to the players already close enough to see it.
     */
    private void show(PlacedDisplay placed) {
        UUID world = placed.world.getUID();
        for (Viewer viewer : this.viewers.values()) {
            if (!viewer.stale && world.equals(viewer.world)
                    && inRange(viewer, placed, 0) && !viewer.shown.contains(placed) && !viewer.withheld.contains(placed)) {
                reach(viewer, placed);
            }
        }
    }

    /**
     * Sends a custom block that came in range to a player, unless its {@code display.visible-if} holds it back from
     * him: it is then sent once its conditions turn true.
     */
    private void reach(Viewer viewer, PlacedDisplay placed) {
        if (placed.shownFor != null && placed.shownFor.only != null
                && !placed.shownFor.only.equals(viewer.player.getUniqueId())) {
            return;
        }
        if (placed.model.conditional()) {
            viewer.guarded.add(placed);
            if (!visibleTo(viewer.player, placed)) {
                viewer.withheld.add(placed);
                hitbox(viewer.player, placed, false);
                return;
            }
        }
        viewer.shown.add(placed);
        attach(viewer, placed);
    }

    /**
     * Takes back a block with a {@code display.visible-if} from a player whose conditions turned false: his client
     * forgets it, he gets none of its frames and sounds, and can neither click it nor bump into it.
     */
    private void withhold(Viewer viewer, PlacedDisplay placed) {
        viewer.shown.remove(placed);
        placed.viewers.remove(viewer);
        viewer.strays.remove(placed);
        viewer.forgetNear(placed);
        if (viewer.veil != null) {
            viewer.veil.changed();
        }
        if (placed.viewers.isEmpty()) {
            this.looping.remove(placed);
            this.spinning.remove(placed);
        }
        viewer.withheld.add(placed);
        this.nms.send(viewer.player, placed.removePacket(this.nms));
        unsent(viewer, placed);
        hitbox(viewer.player, placed, false);
    }

    private static long blockKey(PlacedDisplay placed) {
        return blockKey(placed.x, placed.y, placed.z);
    }

    private static long blockKey(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }

    /**
     * Notes the ids a block is sent to a client with. Ids sent earlier for the same block, under another binding (a reload, a chunk read
     * again), are to be removed first: the client may still draw them.
     *
     * @return what removes them, to go with what creates the new ones; null when there are none
     */
    @Nullable
    private Object sending(Viewer viewer, PlacedDisplay placed) {
        int[] before = placed.shownFor != null ? viewer.sentModels.put(placed, placed.allIds)
                : viewer.sent.computeIfAbsent(placed.world.getUID(), k -> new HashMap<>()).put(blockKey(placed), placed.allIds);
        return before != null && before != placed.allIds ? this.nms.removePacket(before) : null;
    }

    /**
     * What makes a client draw a block, with what removes the entities it drew it with before when there are any: in one frame.
     */
    private Object replacing(@Nullable Object leaving, Object spawn) {
        return leaving == null ? spawn : this.nms.bundle(List.of(leaving, spawn));
    }

    /**
     * The client was told to remove the ids of a block.
     */
    private static void unsent(Viewer viewer, PlacedDisplay placed) {
        unsent(viewer, placed, placed.allIds);
    }

    private static void unsent(Viewer viewer, PlacedDisplay placed, int[] ids) {
        if (placed.shownFor != null) {
            viewer.sentModels.remove(placed, ids);
            return;
        }
        Map<Long, int[]> blocks = viewer.sent.get(placed.world.getUID());
        if (blocks != null) {
            blocks.remove(blockKey(placed), ids);
        }
    }

    /**
     * Checks again the conditions of the blocks with a {@code display.visible-if} around a player, once a second: a block appears
     * or disappears within a second of his quest moving on. A block he sees stays while an animation played for him
     * alone runs on it, and goes when it ends.
     */
    private void recheck(Viewer viewer) {
        if (viewer.guarded.isEmpty() || !viewer.player.isOnline()) {
            return;
        }
        List<PlacedDisplay> changed = null;
        for (PlacedDisplay placed : viewer.guarded) {
            if (visibleTo(viewer.player, placed) != viewer.shown.contains(placed)) {
                if (changed == null) {
                    changed = new ArrayList<>(2);
                }
                changed.add(placed);
            }
        }
        if (changed == null) {
            return;
        }
        for (PlacedDisplay placed : changed) {
            if (viewer.withheld.remove(placed)) {
                viewer.shown.add(placed);
                attach(viewer, placed);
            } else if (!placed.privateFor.contains(viewer.player.getUniqueId())) {
                withhold(viewer, placed);
            }
        }
    }

    /**
     * Whether the conditions of the {@code display.visible-if} of a block are true for a player. Their {@code {x}}
     * {@code {y}} {@code {z}} and {@code {world}} are the block it was placed in, {@code %player%} is the player, then
     * PlaceholderAPI gives its placeholders.
     */
    private boolean visibleTo(Player player, PlacedDisplay placed) {
        try {
            return Condition.all(placed.model.visibleIf, text -> placeholders(player, placed, text));
        } catch (RuntimeException e) {
            if (this.reportedConditions.add(placed.modelName)) {
                this.plugin.getLogger().log(Level.WARNING, "Could not check the " + VISIBLE_IF + " of the custom block " + placed.modelName
                        + " for " + player.getName() + ": it is not shown", e);
            }
            return false;
        }
    }

    private String placeholders(Player player, PlacedDisplay placed, String text) {
        if (text.indexOf('{') >= 0) {
            text = text.replace("{x}", Integer.toString(placed.x))
                    .replace("{y}", Integer.toString(placed.y))
                    .replace("{z}", Integer.toString(placed.z))
                    .replace("{world}", placed.world.getName());
        }
        if (text.indexOf('%') >= 0) {
            text = text.replace("%player%", player.getName());
            if (text.indexOf('%') >= 0 && this.plugin.getDependentPluginsManager().isPlaceholderApiAvailable()) {
                text = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, text);
            }
        }
        return text;
    }

    /**
     * Whether a player is sent a block: always, unless its model has a {@code display.visible-if}.
     */
    synchronized boolean sees(Player player, PlacedDisplay placed) {
        if (placed.model == null || !placed.model.conditional()) {
            return true;
        }
        Viewer viewer = this.viewers.get(player.getUniqueId());
        return viewer != null && viewer.player == player && viewer.shown.contains(placed);
    }

    /**
     * Whether the custom block placed at a location has a {@code display.visible-if} that keeps it from a player at
     * the moment: his clicks on it are ignored.
     *
     * @param location the location the block was placed at, as stored on its interactions
     */
    public synchronized boolean hides(Player player, @Nullable Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        PlacedDisplay placed = find(location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        return placed != null && !sees(player, placed);
    }

    /**
     * Whether an animation played by a command for this player alone still runs on the custom block placed at a
     * location (a scene: a flight, a reveal, a click animation): his clicks on it wait for its end, or they would cut
     * it short (a new animation of the block replaces it) and run their commands over it.
     *
     * @param location the location the block was placed at, as stored on its interactions
     */
    public synchronized boolean playsFor(Player player, @Nullable Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        List<PrivatePlay> plays = this.privatePlays.get(player.getUniqueId());
        if (plays == null || plays.isEmpty()) {
            return false;
        }
        PlacedDisplay placed = find(location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        if (placed == null) {
            return false;
        }
        for (PrivatePlay play : plays) {
            // a greeting his coming close set off does not hold his click back: the click ends it
            if (play.placed == placed && !play.approach) {
                return true;
            }
        }
        return false;
    }

    /**
     * Hides the interactions and collisions of a block whose model has a {@code display.visible-if} from every player
     * but those it is sent to, or gives those of a block whose model no longer has one back to everyone. Called
     * whenever they may be new entities: when the block is placed or read, and when they are laid out again.
     */
    private void guardHitbox(PlacedDisplay placed, CustomBlockData data) {
        boolean hidden = data.has(CustomBlockKey.HIDDEN_HITBOX, PersistentDataType.BYTE);
        if (placed.hitbox == null && !hidden && !(isActive() && placed.model != null && placed.model.conditional())) {
            // the other blocks
            return;
        }
        UUID[] interactions = data.get(CustomBlockKey.INTERACTION_UUID, PersistentDataTypes.UUID_ARRAY);
        UUID[] collisions = data.get(CustomBlockKey.COLLISION_UUID, PersistentDataTypes.UUID_ARRAY);
        guardHitbox(placed, interactions == null ? new UUID[0] : interactions, collisions == null ? new UUID[0] : collisions, hidden, data);
    }

    /**
     * @param hidden whether the data of the block tells they are hidden already
     * @param data   the data of the block, null when it is not at hand: opened only if it changes
     */
    private void guardHitbox(PlacedDisplay placed, UUID[] interactions, UUID[] collisions, boolean hidden, @Nullable CustomBlockData data) {
        boolean conditional = isActive() && placed.model != null && placed.model.conditional();
        List<UUID> uuids = new ArrayList<>(List.of(interactions));
        uuids.addAll(List.of(collisions));
        for (UUID uuid : uuids) {
            Entity entity = Bukkit.getEntity(uuid);
            if (entity != null) {
                // hidden from all, or shown to all, whatever was shown to whom before
                for (Entity part : hitboxParts(entity)) {
                    part.setVisibleByDefault(!conditional);
                }
            }
        }
        if (conditional != hidden && data == null) {
            data = new CustomBlockData(placed.world.getBlockAt(placed.x, placed.y, placed.z), this.plugin);
        }
        if (conditional) {
            placed.hitbox = uuids.toArray(UUID[]::new);
            if (!hidden) {
                data.set(CustomBlockKey.HIDDEN_HITBOX, PersistentDataType.BYTE, (byte) 1);
            }
            for (Viewer viewer : placed.viewers) {
                hitbox(viewer.player, placed, true);
            }
        } else {
            placed.hitbox = null;
            if (hidden) {
                data.remove(CustomBlockKey.HIDDEN_HITBOX);
            }
        }
    }

    /**
     * Shows the interactions and collisions of a block with a {@code display.visible-if} to a player, or hides them
     * from him: he can click it and bump into it only while he is sent it.
     */
    private void hitbox(Player player, PlacedDisplay placed, boolean visible) {
        if (placed.hitbox == null || !this.plugin.isEnabled()) {
            return;
        }
        for (UUID uuid : placed.hitbox) {
            Entity entity = Bukkit.getEntity(uuid);
            if (entity == null) {
                continue;
            }
            for (Entity part : hitboxParts(entity)) {
                if (visible) {
                    player.showEntity(this.plugin, part);
                } else {
                    player.hideEntity(this.plugin, part);
                }
            }
        }
    }

    /**
     * A hitbox entity of a block, with the empty interaction a collision rides.
     */
    private static List<Entity> hitboxParts(Entity entity) {
        Entity vehicle = entity instanceof Shulker ? entity.getVehicle() : null;
        return vehicle == null ? List.of(entity) : List.of(entity, vehicle);
    }

    /**
     * Plays a sound of an animation at a block: heard by everyone around it, or by the players it is sent to only when
     * its model has a {@code display.visible-if}, or when the animation has a {@code sound-range}: then by those of them
     * who stand within it.
     */
    private void playSound(PlacedDisplay placed, int index, DisplayAnimation animation, String sound, float volume, float pitch) {
        Location where = placed.base();
        double range = animation.soundRange;
        boolean near = animation.distance > 0;
        boolean alone = placed.shownFor != null && placed.shownFor.only != null;
        if (range <= 0 && !placed.model.conditional() && !near && !alone) {
            placed.world.playSound(where, sound, volume, pitch);
            return;
        }
        for (Viewer viewer : placed.viewers) {
            // a loop with a distance is heard by those it plays for, and by those within it whose reduced effects still it
            if ((range <= 0 || placed.heardBy(viewer.player, range)) && (!near || plays(viewer, placed, index) || hearsIdle(viewer, placed, index))) {
                viewer.player.playSound(where, sound, volume, pitch);
            }
        }
    }

    /**
     * Sends a custom block to a player, where its animations have taken it.
     */
    private void attach(Viewer viewer, PlacedDisplay placed) {
        placed.viewers.add(viewer);
        if (viewer.veil != null) {
            viewer.veil.drawn(placed);
        }
        // his client holds the parts at rest: the next frame of each loop goes whole (the packets below say it too)
        placed.unsureAll();
        if (placed.hitbox != null) {
            hitbox(viewer.player, placed, true);
        }
        Object leaving = sending(viewer, placed);
        if (placed.model.distanceLoops != 0) {
            // the loops with a distance he is already within play for him from his first frame
            Location at = viewer.player.getLocation(this.here);
            double dx = at.getX() - placed.baseX - placed.shift[0];
            double dy = at.getY() - placed.baseY - placed.shift[1];
            double dz = at.getZ() - placed.baseZ - placed.shift[2];
            double distance = dx * dx + dy * dy + dz * dz;
            long in = 0;
            for (long loops = placed.model.distanceLoops; loops != 0; loops &= loops - 1) {
                int a = Long.numberOfTrailingZeros(loops);
                double reach = placed.model.animations.get(a).distance;
                if (distance <= reach * reach) {
                    in |= 1L << a;
                }
            }
            if (in != 0) {
                nearby(viewer, placed).loopsIn = in;
            }
        }
        PrivatePlay own = placed.privateFor.isEmpty() ? null : privatePlay(viewer.player.getUniqueId(), placed);
        boolean spins = placed.spins() && !isCalmed(viewer, placed);
        // a wheel his game cannot glide: created at rest, then turned pose by pose
        boolean posed = spins && placed.model.spin.wheel() && !viewer.glides;
        if (placed.model.hasCarrier() || spins && !posed) {
            // the whole model where the frames he gets have taken it: those played for him alone, or those of everyone;
            // the spinning parts turned as far as the spin has them
            int glide = placed.carrierGlide >= 0 ? placed.carrierGlide : placed.model.carrierGlide;
            org.joml.Vector3f root = own != null && own.rootMoved ? own.rootTarget : placed.rootTarget(this.tick, restLoops(viewer, placed));
            this.nms.send(viewer.player, replacing(leaving, placed.spawnPacket(this.nms, root, glide, spins && !posed ? this.tick : PlacedDisplay.STILL)));
            if (placed.carrierId >= 0) {
                // his client counts the small moves of the carrier from where it got it
                if (placed.viewers.size() == 1) {
                    placed.carrierFrom = placed.carrierUnits(root);
                }
                viewer.carrierAt(placed, root);
            }
            if (own != null) {
                own.carrierGlide = glide;
            }
        } else {
            this.nms.send(viewer.player, replacing(leaving, placed.spawnPacket(this.nms)));
        }
        if (posed) {
            this.nms.send(viewer.player, placed.wheelPoses(this.nms, this.tick, 0));
        } else if (spins && placed.model.spin.wheel()) {
            placed.meetsWheel(viewer, this.tick);
        }
        if (spins) {
            this.spinning.add(placed);
        }
        if (placed.gliding) {
            this.nms.send(viewer.player, glidePacket(placed));
        }
        if (own != null) {
            // where the animation played for this player has taken the block; the parts it has not moved are at rest
            if (own.lastFrame >= 0) {
                this.nms.send(viewer.player, placed.catchUpPacket(this.nms, own.animation, own.lastFrame));
            }
            own.lookFrom = null;
            // the loops too: put where they stand once it ends, rather than gliding from rest
            own.loopsIn = 0;
            own.atRest = idleLoops(viewer, placed);
        } else {
            catchUp(viewer, placed);
            long slow = 0;
            for (long loops = placed.loops() ? placed.model.slowLoops : 0; loops != 0; loops &= loops - 1) {
                int i = Long.numberOfTrailingZeros(loops);
                slow |= plays(viewer, placed, i) ? 1L << i : 0;
            }
            if (slow != 0) {
                // the end of a long frame is far from where the others see its parts: put there, on their way
                comeBack(viewer, placed, slow);
            }
        }
        if (placed.loops()) {
            this.looping.add(placed);
        }
        if (!placed.attentive && placed.model.attentive()) {
            placed.attentive = true;
            this.attentive.add(placed);
        }
    }

    @Nullable
    private PrivatePlay privatePlay(UUID id, PlacedDisplay placed) {
        List<PrivatePlay> plays = this.privatePlays.get(id);
        if (plays != null) {
            for (PrivatePlay play : plays) {
                if (play.placed == placed) {
                    return play;
                }
            }
        }
        return null;
    }

    /**
     * Sends a player who sees a block where the animations everyone sees have taken it.
     */
    private void catchUp(Viewer viewer, PlacedDisplay placed) {
        catchUp(viewer, placed, false, 0L, null);
    }

    /**
     * Sends a player who sees a block where the animations everyone sees have taken it.
     *
     * @param rejoin whether the player was watching an animation played for them alone: the loops take the parts back
     *               gliding (see {@link PlacedDisplay#rejoinPacket}) rather than in one jump
     * @param back   the loops with a distance (bit i for the animation i) he came within while it played: left out, they
     *               are put back at once (see {@link #comeBack})
     * @param held   with {@code rejoin}, the poses his client holds parts in (see {@link PlacedDisplay#rejoinPacket}), null
     *               for none known
     */
    private void catchUp(Viewer viewer, PlacedDisplay placed, boolean rejoin, long back, org.bukkit.util.Transformation @Nullable [] held) {
        List<DisplayAnimation> animations = placed.model.animations;
        // the parts turned towards him stay so
        boolean unturned = viewer.lookedAtBy(placed);
        // the parts an animation everyone sees moves while it plays have its pose, not that of the loops; once it has
        // ended, those a loop he gets moves have the loop's
        boolean[] busy = this.playing.contains(placed) ? placed.busyParts(this.tick) : null;
        // a loop he is too far for holds its parts as well when his client is shown it still (loop-distance-freeze)
        boolean freeze = BooleanConfigValue.LOOP_DISTANCE_FREEZE;
        boolean[] looped = null;
        if (placed.loops() && placed.model.loops) {
            for (int i = 0; i < animations.size(); i++) {
                DisplayAnimation loop = animations.get(i);
                if (loop.trigger == DisplayAnimation.Trigger.LOOP && (loop.distance <= 0 || freeze || plays(viewer, placed, i) || isIdle(viewer, placed, i))) {
                    if (looped == null) {
                        looped = new boolean[placed.entityIds.length];
                    }
                    for (int part : loop.touched) {
                        looped[part] = true;
                    }
                }
            }
        }
        for (int i = 0; i < animations.size(); i++) {
            DisplayAnimation animation = animations.get(i);
            int last = placed.lastFrame[i];
            if (animation.trigger == DisplayAnimation.Trigger.LOOP && !placed.loops()) {
                // an administrator stopped the loops of this block: at rest
                continue;
            }
            if (isIdle(viewer, placed, i)) {
                // so do his reduced effects
                continue;
            }
            if (animation.trigger == DisplayAnimation.Trigger.LOOP && animation.distance > 0 && !plays(viewer, placed, i)) {
                // he is too far for this one: at rest, or the loop as it stands now, still (see loopRange)
                Object still = freeze ? placed.loopPosePacket(this.nms, 1L << i, this.tick, unturned, busy) : null;
                if (still != null) {
                    this.nms.send(viewer.player, still);
                }
                continue;
            }
            if (animation.trigger == DisplayAnimation.Trigger.LOOP && i < 64 && (back & 1L << i) != 0) {
                // he came within it while his client held it still: put back at once, see comeBack
                continue;
            }
            if (animation.trigger == DisplayAnimation.Trigger.LOOP) {
                // each part where the last frame that moved it has it, in this round or at the end of the one before: a frame that
                // changes nothing from one round to the next is not sent, so a part none has moved yet is not at rest for all that
                Object packet = rejoin ? placed.rejoinPacket(this.nms, i, this.tick % animation.duration, REJOIN_TICKS, unturned, busy, held)
                        : placed.loopPosePacket(this.nms, 1L << i, this.tick, unturned, busy);
                if (packet != null) {
                    this.nms.send(viewer.player, packet);
                }
                continue;
            }
            boolean[] skip = placed.startedAt[i] >= 0 && placed.startedAt[i] <= this.tick ? null : looped;
            Object packet = last < 0 ? null : placed.catchUpPacket(this.nms, i, last, unturned, skip);
            if (packet != null) {
                this.nms.send(viewer.player, packet);
            }
        }
    }

    // ---------- Players close by: look-at and approach ----------

    /**
     * Checks, for the blocks with a {@code look-at} or an {@code approach} animation, the players who see them: only
     * those, and nothing is sent to a player who does not move. A player who stands still costs a comparison, one who
     * moves outside every radius a distance; nothing is created either way.
     */
    private void attend() {
        if (this.attentive.isEmpty()) {
            return;
        }
        long start = System.nanoTime();
        for (int b = this.attentive.size() - 1; b >= 0; b--) {
            PlacedDisplay placed = this.attentive.get(b);
            if (placed.viewers.isEmpty() || placed.model == null || !placed.model.attentive()) {
                int last = this.attentive.size() - 1;
                this.attentive.set(b, this.attentive.get(last));
                this.attentive.remove(last);
                placed.attentive = false;
                continue;
            }
            this.attendPairs += placed.viewers.size();
            for (int v = 0; v < placed.viewers.size(); v++) {
                Viewer viewer = placed.viewers.get(v);
                try {
                    attend(placed, viewer);
                } catch (RuntimeException e) {
                    // said once a model: it would come back every tick
                    if (this.reportedModels.add("attend " + placed.modelName)) {
                        this.plugin.getLogger().log(Level.WARNING, "Could not turn the custom block " + placed.modelName + " towards " + viewer.player.getName(), e);
                    }
                    viewer.forgetNear(placed);
                }
            }
        }
        this.attendNanos += System.nanoTime() - start;
        this.attendTicks++;
    }

    /**
     * What the pass over the players close to blocks has cost since {@link #attendStats()} was last asked: its time,
     * the ticks it ran and the (player, block) pairs it looked at.
     */
    private long attendNanos;
    private long attendTicks;
    private long attendPairs;
    /**
     * What the whole work of a tick has cost since {@link #attendStats()} was last asked, and its longest tick.
     */
    private long tickNanos;
    private long tickMost;
    private long tickCount;
    /**
     * Of that work, the frames played (animations and spins) and the looks at where the players are, every few ticks.
     */
    private long animateNanos;
    private long placesNanos;

    /**
     * What the placement previews cost since this was last asked, null on a server without them.
     */
    @Nullable
    public String previewStats() {
        return this.preview == null ? null : this.preview.stats();
    }

    /**
     * The models in service, those the workers still have to read, and the blocks shown.
     */
    public synchronized String modelStats() {
        int blocks = 0;
        for (Map<Long, List<PlacedDisplay>> chunks : this.index.values()) {
            for (List<PlacedDisplay> list : chunks.values()) {
                blocks += list.size();
            }
        }
        return this.models.size() + " model(s) in service, " + this.reading.size() + " being read, " + blocks + " block(s) shown, "
                + this.waiting.size() + " block name(s) without a model";
    }

    /**
     * The cost of the pass over the players close to the blocks with a look-at, an approach animation or a loop with
     * a distance, since this was last asked (then counted afresh): microseconds a tick, pairs a tick, nanoseconds a
     * pair; then the whole work of the renderer a tick, and the models shown for other plugins; then, of that work,
     * the frames played, the looks at where the players are, and the packets sent, a tick.
     */
    public synchronized String attendStats() {
        long ticks = Math.max(1, this.attendTicks);
        long all = Math.max(1, this.tickCount);
        String text = String.format(java.util.Locale.ROOT, "%d ticks: %.1f µs a tick, %.1f (player, block) pairs a tick, %.0f ns a pair;"
                        + " all of the renderer %.1f µs a tick over %d ticks (longest %.1f); %d model(s) shown for other plugins;"
                        + " frames %.1f µs a tick, players' places %.1f µs a tick, %.1f packets a tick",
                this.attendTicks, this.attendNanos / 1000.0 / ticks, this.attendPairs / (double) ticks,
                this.attendPairs == 0 ? 0.0 : this.attendNanos / (double) this.attendPairs,
                this.tickNanos / 1000.0 / all, this.tickCount, this.tickMost / 1000.0, shownCount(),
                this.animateNanos / 1000.0 / all, this.placesNanos / 1000.0 / all, this.nms.takeSent() / (double) all);
        this.attendNanos = 0;
        this.attendTicks = 0;
        this.attendPairs = 0;
        this.tickNanos = 0;
        this.tickMost = 0;
        this.tickCount = 0;
        this.animateNanos = 0;
        this.placesNanos = 0;
        return text;
    }

    private void attend(PlacedDisplay placed, Viewer viewer) {
        DisplayModel model = placed.model;
        Nearby near = viewer.near(placed);
        if (near == null && (Math.abs(viewer.chunkX - placed.chunkX()) > model.attentionChunks || Math.abs(viewer.chunkZ - placed.chunkZ()) > model.attentionChunks)) {
            // far from every radius, by the chunk he was in at the last check of where the players are
            return;
        }
        Player player = viewer.player;
        if (viewer.readAt != this.tick) {
            readPlace(viewer);
        }
        if (viewer.dead || viewer.world0 != placed.world) {
            // a dead player's client forgets the block when he respawns; one changing world, as he arrives
            return;
        }
        int moves = viewer.moves;
        LookAt lookAt = model.lookAt;
        if (lookAt != null && near != null && near.looking && moves == near.settledMoves && viewer.eyes == near.settledEyes) {
            // he has not moved since he was last turned to: neither the radii he is within nor the way he is looked at
            // change; only an animation taking the parts from him, or the rest of a slow frame
            if (!suspends(placed, viewer)) {
                resume(placed, viewer, near);
                return;
            }
            near.looking = false;
        }
        double px = viewer.x;
        double py = viewer.y0;
        double pz = viewer.z;

        int[] approaches = model.approaches;
        if (model.distanceLoops != 0) {
            // from where the block stands, an operator's moves included
            double dx = px - placed.baseX - placed.shift[0];
            double dy = py - placed.baseY - placed.shift[1];
            double dz = pz - placed.baseZ - placed.shift[2];
            double distance = dx * dx + dy * dy + dz * dz;
            long loops = model.distanceLoops;
            while (loops != 0) {
                int a = Long.numberOfTrailingZeros(loops);
                loops &= loops - 1;
                long bit = 1L << a;
                boolean was = near != null && (near.loopsIn & bit) != 0;
                double reach = was ? model.animations.get(a).distance + DisplayModel.LOOP_LEEWAY : model.animations.get(a).distance;
                boolean in = distance <= reach * reach;
                if (in == was) {
                    continue;
                }
                if (near == null) {
                    near = nearby(viewer, placed);
                }
                if (in) {
                    near.loopsIn |= bit;
                } else {
                    near.loopsIn &= ~bit;
                }
                loopRange(viewer, placed, a, in, near);
            }
        }
        if (approaches.length > 0) {
            // from where the block stands, an operator's moves included
            double dx = px - placed.baseX - placed.shift[0];
            double dy = py - placed.baseY - placed.shift[1];
            double dz = pz - placed.baseZ - placed.shift[2];
            double distance = dx * dx + dy * dy + dz * dz;
            for (int a = 0; a < approaches.length && a < 31; a++) {
                double radius = model.animations.get(approaches[a]).radius;
                boolean was = near != null && (near.approached & 1 << a) != 0;
                double reach = was ? radius + LEEWAY : radius;
                boolean in = distance <= reach * reach;
                if (in == was) {
                    continue;
                }
                if (near == null) {
                    near = nearby(viewer, placed);
                }
                if (in) {
                    near.approached |= 1 << a;
                    approach(viewer, placed, approaches[a]);
                } else {
                    near.approached &= ~(1 << a);
                }
            }
        }

        if (lookAt != null) {
            double eyes = viewer.eyes;
            if (near != null && near.looking && suspends(placed, viewer)) {
                // an animation moving the parts goes first: from this tick on he gets its frames
                near.looking = false;
            }
            if (near != null && near.looking && moves == near.settledMoves && eyes == near.settledEyes) {
                // he has not moved since he was last turned to; a slow frame goes on once the turn is done
                resume(placed, viewer, near);
                return;
            }
            boolean was = near != null && near.gazing;
            double reach = was ? lookAt.radius + LEEWAY : lookAt.radius;
            double[] centre = placed.lookCentre();
            if (placed.model.hasCarrier()) {
                if (!was) {
                    // farther from the pivot at rest than the radius however far the frames take the whole model: he is
                    // not within it, and where they have it now need not be worked out (most players who see it)
                    double far = reach + placed.model.rootReach * placed.scale();
                    double sx = px - centre[0];
                    double sy = py + eyes - centre[1];
                    double sz = pz - centre[2];
                    if (sx * sx + sy * sy + sz * sz > far * far) {
                        if (near != null && near.idle()) {
                            viewer.forgetNear(placed);
                        }
                        return;
                    }
                }
                centre = placed.lookCentre(this.tick, restLoops(viewer, placed), this.centre);
            }
            double dx = px - centre[0];
            double dy = py + eyes - centre[1];
            double dz = pz - centre[2];
            if (dx * dx + dy * dy + dz * dz > reach * reach) {
                if (was) {
                    near.gazing = false;
                    if (near.looking) {
                        // back, gliding, to where the others see the parts, or where an animation played for him alone
                        // has them
                        near.looking = false;
                        PrivatePlay own = placed.privateFor.isEmpty() ? null : privatePlay(player.getUniqueId(), placed);
                        this.nms.send(player, own != null ? placed.posesPacket(this.nms, lookAt.parts, privateLook(own, lookAt.over))
                                : placed.publicPacket(this.nms, lookAt.parts, this.tick, lookAt.over, restLoops(viewer, placed)));
                    }
                }
            } else {
                if (near == null) {
                    near = nearby(viewer, placed);
                }
                near.gazing = true;
                gaze(placed, viewer, near, lookAt, moves, eyes, dx, dy, dz);
                resume(placed, viewer, near);
            }
        }
        if (near != null && near.idle()) {
            viewer.forgetNear(placed);
        }
    }

    /**
     * Reads, once a tick, what the pass over the blocks close to a player needs of him: where he stands (a change
     * counted, for the blocks to tell whether he moved since they last looked at him), how high his eyes are, whether
     * he is dead and his world. Only the object the server keeps his position in is looked at while it stays the same
     * (it makes a new one whenever he moves): the rest is read again when it changes, and once a second (a player
     * killed or sent to another world where he stood; a respawn or a world change reads him afresh anyway).
     */
    private void readPlace(Viewer viewer) {
        Player player = viewer.player;
        viewer.readAt = this.tick;
        Object position = this.nms.position(player);
        if (position == null || position != viewer.position || this.tick - viewer.fullReadAt >= FULL_READ_TICKS) {
            viewer.position = position;
            viewer.fullReadAt = this.tick;
            viewer.dead = player.isDead();
            viewer.world0 = player.getWorld();
            double x;
            double y;
            double z;
            if (position == null) {
                Location at = player.getLocation(this.here);
                x = at.getX();
                y = at.getY();
                z = at.getZ();
            } else {
                x = this.nms.coordinate(position, 0);
                y = this.nms.coordinate(position, 1);
                z = this.nms.coordinate(position, 2);
            }
            if (x != viewer.x || y != viewer.y0 || z != viewer.z) {
                viewer.x = x;
                viewer.y0 = y;
                viewer.z = z;
                viewer.moves++;
            }
        }
        viewer.eyes = player.getEyeHeight();
    }

    /**
     * The loops of a block (bit i for the animation i) a player is not sent: those with a {@code distance} he is not
     * within, and those of {@link #idleLoops}.
     */
    private static long skipLoops(Viewer viewer, PlacedDisplay placed) {
        long loops = placed.model.distanceLoops;
        if (loops == 0) {
            return idleLoops(viewer, placed);
        }
        Nearby near = viewer.near(placed);
        return idleLoops(viewer, placed) | (near == null ? loops : loops & ~near.loopsIn);
    }

    /**
     * The loops of a block (bit i for the animation i) whose parts are at rest for a player in the poses worked out for
     * him (an animation ending, the parts of a look-at turned back, an operator's move): those with a {@code distance} he
     * is not within, unless {@code loop-distance-freeze} keeps them still for him (see {@link #loopRange}). His client
     * then holds them where the loop had them, and these poses take them where it has them now: none is at rest but those
     * of {@link #idleLoops}.
     */
    private static long restLoops(Viewer viewer, PlacedDisplay placed) {
        return BooleanConfigValue.LOOP_DISTANCE_FREEZE ? idleLoops(viewer, placed) : skipLoops(viewer, placed);
    }

    /**
     * Whether a player is sent the frames of an animation of a block: a loop with a {@code distance} only within it, and none
     * of {@link #idleLoops}.
     */
    private static boolean plays(Viewer viewer, PlacedDisplay placed, int animation) {
        return !isIdle(viewer, placed, animation)
                && (animation >= 64 || (placed.model.distanceLoops & 1L << animation) == 0 || (skipLoops(viewer, placed) & 1L << animation) == 0);
    }

    /**
     * Whether some of the parts a loop moves are not left out.
     */
    private static boolean touches(DisplayAnimation loop, boolean[] skip) {
        for (int part : loop.touched) {
            if (!skip[part]) {
                return true;
            }
        }
        return false;
    }

    /**
     * A player came within the {@code distance} of a loop of a block, or went further than it with some leeway.
     * <p>
     * With {@code loop-distance-freeze}, going further sends nothing: his client keeps the parts where the last frame
     * took them, the whole model too when the loop moves it. Coming back, the parts are put at once where the loop has
     * them a few ticks later, then follow its frames (see {@link #putBack}): none glides from where it was held to a pose
     * far from it.
     * <p>
     * Without, its parts glide, once, from rest to where the loop has them (then he gets its frames), or back to rest
     * (then he gets none). The whole model glides with them when the loop moves it.
     * <p>
     * A player watching an animation played for him alone gets this once it ends; on a block whose loops an
     * administrator stopped, nothing moves.
     */
    private void loopRange(Viewer viewer, PlacedDisplay placed, int index, boolean in, Nearby near) {
        if (!placed.loops() || isIdle(viewer, placed, index) || !placed.privateFor.isEmpty() && placed.privateFor.contains(viewer.player.getUniqueId())) {
            return;
        }
        if (BooleanConfigValue.LOOP_DISTANCE_FREEZE) {
            if (in) {
                comeBack(viewer, placed, 1L << index);
                if (viewer.lookedAtBy(placed) && placed.model.composesLook[index]) {
                    // turned to him again from where this loop now has them
                    near.looking = false;
                }
            }
            return;
        }
        DisplayAnimation animation = placed.model.animations.get(index);
        LookAt lookAt = placed.model.lookAt;
        boolean unturned = viewer.lookedAtBy(placed);
        Object packet;
        if (in) {
            // the parts an animation everyone sees plays stay with it; the others come from rest, where one the loop shows
            // now may be hidden, or the other way round: those change at once
            packet = placed.rejoinPacket(this.nms, index, this.tick % animation.duration, REJOIN_TICKS, unturned,
                    this.playing.contains(placed) ? placed.busyParts(this.tick) : null, placed.restPoses(animation.touched));
        } else {
            int[] parts = animation.touched;
            if (unturned) {
                parts = java.util.Arrays.stream(parts).filter(part -> !lookAt.turns(part)).toArray();
            }
            packet = parts.length == 0 ? null : placed.publicPacket(this.nms, parts, this.tick, REJOIN_TICKS, skipLoops(viewer, placed));
        }
        if (packet != null) {
            this.nms.send(viewer.player, packet);
        }
        if (animation.rooted && placed.carrierId >= 0) {
            org.joml.Vector3f target = placed.rootTarget(this.tick, skipLoops(viewer, placed));
            this.nms.send(viewer.player, placed.carrierMove(this.nms, target, REJOIN_TICKS, placed.carrierGlide, placed.carrierGlide));
            viewer.carrierAt(placed, target);
        }
        if (unturned && placed.model.composesLook[index]) {
            // turned to him again from where this loop now has them
            near.looking = false;
        }
    }

    /**
     * A player comes back within the distance of loops of a block (bit i for the animation i) whose parts his client holds
     * still, or at rest: they are put back where the loops have them once the frames of this tick are out.
     */
    private void comeBack(Viewer viewer, PlacedDisplay placed, long loops) {
        // the frames he gets before go whole
        placed.unsureLoops(loops);
        for (ComeBack back : this.comingBack) {
            if (back.viewer == viewer && back.placed == placed) {
                // put back again, all of them, at this tick
                back.loops |= loops;
                back.following = null;
                back.holdUntil = 0;
                return;
            }
        }
        this.comingBack.add(new ComeBack(viewer, placed, loops));
    }

    /**
     * The loops of a block (bit i for the animation i) a player comes back within whose parts are not put back yet.
     */
    private long comingBackTo(Viewer viewer, PlacedDisplay placed) {
        for (ComeBack back : this.comingBack) {
            if (back.viewer == viewer && back.placed == placed && back.holdUntil == 0) {
                return back.loops;
            }
        }
        return 0L;
    }

    /**
     * Whether a player whose parts of a loop were just put back is held from its frames at this tick (see
     * {@link #HOLD_TICKS}).
     */
    private boolean held(Viewer viewer, PlacedDisplay placed, int index) {
        for (ComeBack back : this.comingBack) {
            if (back.viewer == viewer && back.placed == placed && back.holdUntil > this.tick && index < 64 && (back.loops & 1L << index) != 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether what a player coming back was to be sent still makes sense: he is online and sent the block with the same
     * entities, its loops play, and no animation is played for him alone on it (its end puts the loops back).
     */
    private static boolean stillComingBack(ComeBack back) {
        Viewer viewer = back.viewer;
        PlacedDisplay placed = back.placed;
        return viewer.player.isOnline() && viewer.shown.contains(placed) && placed.entityIds == back.ids && placed.loops()
                && (placed.privateFor.isEmpty() || !placed.privateFor.contains(viewer.player.getUniqueId()));
    }

    /**
     * Puts the parts of the loops players come back within where the loops will have them {@link #HOLD_TICKS} later, once
     * the frames of this tick are out (they go to them already, and would otherwise take the parts gliding from where their
     * clients held them): at once, each part as far along the frame that moves it then as the other clients draw it, the
     * frames starting meanwhile included. A part whose frame ends within the hold after that is put at the end of it,
     * where the frame after starts from. They get none of the frames of these loops until the hold ends (see
     * {@link #endHolds}). A loop he went further than again meanwhile is put where it stands, still.
     */
    private void putBack() {
        for (Iterator<ComeBack> iterator = this.comingBack.iterator(); iterator.hasNext(); ) {
            ComeBack back = iterator.next();
            if (back.holdUntil != 0) {
                continue;
            }
            if (!stillComingBack(back)) {
                iterator.remove();
                continue;
            }
            Viewer viewer = back.viewer;
            PlacedDisplay placed = back.placed;
            boolean unturned = viewer.lookedAtBy(placed);
            boolean[] busy = this.playing.contains(placed) ? placed.busyParts(this.tick) : null;
            long playing = 0;
            long still = 0;
            for (long loops = back.loops; loops != 0; loops &= loops - 1) {
                int i = Long.numberOfTrailingZeros(loops);
                if (plays(viewer, placed, i)) {
                    playing |= 1L << i;
                } else {
                    still |= 1L << i;
                }
            }
            back.following = new boolean[placed.entityIds.length];
            Object packet = playing == 0 ? null
                    : placed.loopPosePacket(this.nms, playing, this.tick + HOLD_TICKS, unturned, busy, back.following, HOLD_TICKS);
            if (packet != null) {
                this.nms.send(viewer.player, packet);
            }
            packet = still == 0 ? null : placed.loopPosePacket(this.nms, still, this.tick, unturned, busy);
            if (packet != null) {
                this.nms.send(viewer.player, packet);
            }
            if ((back.loops & placed.model.rootedLoops) != 0 && placed.carrierId >= 0 && !placed.rootBusy(this.tick)) {
                // the whole model at once where the loops have it at the end of the hold
                org.joml.Vector3f target = placed.rootTarget(this.tick + HOLD_TICKS, restLoops(viewer, placed));
                this.nms.send(viewer.player, placed.carrierMove(this.nms, target, 0, placed.carrierGlide, placed.carrierGlide));
                viewer.carrierAt(placed, target);
            }
            if (playing == 0) {
                iterator.remove();
                continue;
            }
            back.loops = playing;
            back.holdUntil = this.tick + HOLD_TICKS;
        }
    }

    /**
     * Ends the holds of the players whose parts were put back {@link #HOLD_TICKS} ago, before the frames of this tick: the
     * parts whose frame is still on its way get the rest of it, and the frames of these loops go whole until each part has
     * had one (his client holds the pose it was put at, not the frame before). Those starting now go with the frames.
     */
    private void endHolds() {
        for (Iterator<ComeBack> iterator = this.comingBack.iterator(); iterator.hasNext(); ) {
            ComeBack back = iterator.next();
            if (back.holdUntil == 0 || back.holdUntil > this.tick) {
                continue;
            }
            iterator.remove();
            if (!stillComingBack(back)) {
                continue;
            }
            Viewer viewer = back.viewer;
            PlacedDisplay placed = back.placed;
            placed.unsureLoops(back.loops);
            boolean unturned = viewer.lookedAtBy(placed);
            boolean[] busy = this.playing.contains(placed) ? placed.busyParts(this.tick) : null;
            boolean[] skip = new boolean[placed.entityIds.length];
            for (int part = 0; part < skip.length; part++) {
                skip[part] = !back.following[part] || busy != null && busy[part];
            }
            List<DisplayAnimation> animations = placed.model.animations;
            for (long loops = back.loops; loops != 0; loops &= loops - 1) {
                int i = Long.numberOfTrailingZeros(loops);
                DisplayAnimation loop = animations.get(i);
                int phase = this.tick % loop.duration;
                int[] starting = plays(viewer, placed, i) ? loop.startingAt[phase] : null;
                for (int frame = 0; starting != null && frame < starting.length; frame++) {
                    for (int part : loop.frames[starting[frame]].parts()) {
                        skip[part] = true;
                    }
                }
                Object packet = placed.rejoinPacket(this.nms, i, phase, 0, unturned, skip);
                if (packet != null) {
                    this.nms.send(viewer.player, packet);
                }
            }
        }
    }

    private static Nearby nearby(Viewer viewer, PlacedDisplay placed) {
        Nearby near = viewer.near(placed);
        if (near == null) {
            if (viewer.near == null) {
                viewer.near = new HashMap<>(4);
            }
            near = new Nearby();
            viewer.near.put(placed, near);
            viewer.lastPlaced = placed;
            viewer.lastNear = near;
        }
        return near;
    }

    /**
     * Turns the parts of the {@code look-at} of a block towards a player within its radius, when the direction he is
     * in changed by its {@code step} since they were last turned, at most once every {@code over} ticks. An animation
     * moving them (one everyone sees, other than a loop, or one played for him alone) goes first, unless it keeps them
     * looking at him ({@code look-at: true}, see {@link DisplayModel#composesLook}): they turn to him again once it
     * ends.
     *
     * @param dx where his eyes are from the pivot, in the world
     */
    private void gaze(PlacedDisplay placed, Viewer viewer, Nearby near, LookAt lookAt, int moves, double eyes, double dx, double dy, double dz) {
        if (suspends(placed, viewer)) {
            near.looking = false;
            return;
        }
        // the direction in the model, then from the way the parts face at rest
        org.joml.Vector3d d = placed.lookBack().transform(dx, dy, dz, this.direction);
        double facing = Math.toRadians(lookAt.facing);
        double cos = Math.cos(facing);
        double sin = Math.sin(facing);
        double x = d.x * cos - d.z * sin;
        double z = d.x * sin + d.z * cos;
        float yaw = (float) Math.toDegrees(Math.atan2(x, z));
        float pitch = (float) Math.toDegrees(Math.atan2(d.y, Math.sqrt(x * x + z * z)));
        yaw = Math.max(-lookAt.maxYaw, Math.min(lookAt.maxYaw, yaw));
        pitch = Math.max(-lookAt.maxPitch, Math.min(lookAt.maxPitch, pitch));
        if (near.looking && Math.abs(yaw - near.yaw) < lookAt.step && Math.abs(pitch - near.pitch) < lookAt.step) {
            near.settledMoves = moves;
            near.settledEyes = eyes;
            return;
        }
        if (this.tick - near.sentAt < lookAt.over) {
            // too soon after the last turn: looked at again at the next tick
            return;
        }
        // from where the frames that keep them looking have the parts (an animation played for him alone, the loops
        // with loop: true), else from their rest: facing him in the time of a turn, however slow a frame moving them
        PrivatePlay own = placed.privateFor.isEmpty() ? null : privatePlay(viewer.player.getUniqueId(), placed);
        PlacedDisplay.PublicPoses from = own != null ? privateLook(own, lookAt.over) : placed.lookPoses(this.tick, lookAt.over, restLoops(viewer, placed));
        this.nms.send(viewer.player, placed.turnPacket(this.nms, yaw, pitch, lookAt.over, from, true));
        near.looking = true;
        near.yaw = yaw;
        near.pitch = pitch;
        near.sentAt = this.tick;
        near.settledMoves = moves;
        near.settledEyes = eyes;
        // a frame on its way for longer: the rest of it once the turn is done
        near.resumeAt = placed.lasting(from, lookAt.over) ? this.tick + lookAt.over : -1;
    }

    /**
     * Sends a player the rest of the way of the parts of the {@code look-at} a quick turn left short of the pose of
     * their frame (see {@link Nearby#resumeAt}), once the turn is done and no other has been sent since.
     */
    private void resume(PlacedDisplay placed, Viewer viewer, Nearby near) {
        if (near.resumeAt < 0 || this.tick < near.resumeAt) {
            return;
        }
        near.resumeAt = -1;
        if (!near.looking || near.sentAt == this.tick) {
            // left, or turned again at this tick: that turn has its own
            return;
        }
        PrivatePlay own = placed.privateFor.isEmpty() ? null : privatePlay(viewer.player.getUniqueId(), placed);
        PlacedDisplay.PublicPoses from = own != null ? privateLook(own, 0) : placed.lookPoses(this.tick, 0, restLoops(viewer, placed));
        Object packet = from == null ? null : placed.followPacket(this.nms, near.yaw, near.pitch, from, placed.model.lookAt.over);
        if (packet != null) {
            this.nms.send(viewer.player, packet);
        }
    }

    /**
     * Where the parts of the {@code look-at} of a block are, unturned, for a player an animation is played for alone.
     */
    private PlacedDisplay.PublicPoses privateLook(PrivatePlay play, int minimum) {
        return play.placed.privatePoses(play.animation, play.lastFrame, this.tick - play.startedAt, play.lookFrom, minimum);
    }

    /**
     * Whether an animation that takes the parts of the {@code look-at} of a block away from a player plays for him: one
     * everyone sees, other than a loop, or one played for him alone, that moves them without keeping them looking at
     * him (see {@link DisplayModel#composesLook}).
     */
    private boolean suspends(PlacedDisplay placed, Viewer viewer) {
        if (placed.publicChecked != placed.publicStamp || this.tick >= placed.publicRecheckAt) {
            // the same for every player who sees the block: worked out again only when an animation everyone sees
            // starts or ends, or one waiting for its first tick gets there
            boolean[] moves = placed.model.movesLook;
            boolean[] keeps = placed.model.composesLook;
            placed.publicChecked = placed.publicStamp;
            placed.publicRecheckAt = Integer.MAX_VALUE;
            placed.suspending = false;
            for (int i = 0; i < moves.length && i < placed.startedAt.length; i++) {
                if (!moves[i] || keeps[i] || placed.startedAt[i] < 0) {
                    continue;
                }
                if (placed.startedAt[i] > this.tick) {
                    placed.publicRecheckAt = Math.min(placed.publicRecheckAt, placed.startedAt[i]);
                    continue;
                }
                placed.suspending = true;
                break;
            }
        }
        if (placed.suspending) {
            return true;
        }
        if (placed.privateChecked == placed.privateStamp && this.tick < placed.privateRecheckAt && !placed.privateSuspending) {
            // nothing played for one of them takes the parts: no player needs looking for
            return false;
        }
        boolean[] moves = placed.model.movesLook;
        boolean[] keeps = placed.model.composesLook;
        if (placed.privateChecked != placed.privateStamp || this.tick >= placed.privateRecheckAt) {
            // whether an animation played for one of them takes the parts from him (else no player needs looking for):
            // worked out again only when one starts or ends, or one waiting to start does
            placed.privateChecked = placed.privateStamp;
            placed.privateRecheckAt = Integer.MAX_VALUE;
            placed.privateSuspending = false;
            for (UUID id : placed.privateFor) {
                PrivatePlay play = privatePlay(id, placed);
                if (play == null || play.animation >= moves.length || !moves[play.animation] || keeps[play.animation]) {
                    continue;
                }
                if (play.startedAt > this.tick) {
                    placed.privateRecheckAt = Math.min(placed.privateRecheckAt, play.startedAt);
                    continue;
                }
                placed.privateSuspending = true;
                break;
            }
        }
        if (placed.privateSuspending && placed.privateFor.contains(viewer.player.getUniqueId())) {
            PrivatePlay play = privatePlay(viewer.player.getUniqueId(), placed);
            return play != null && play.startedAt <= this.tick && play.animation < moves.length && moves[play.animation] && !keeps[play.animation];
        }
        return false;
    }

    /**
     * A player came within the radius of an {@code approach} animation of a block: it plays for him alone, unless
     * it did less than its {@code cooldown} ago at this block, or another animation plays for him on it.
     */
    private void approach(Viewer viewer, PlacedDisplay placed, int animation) {
        UUID id = viewer.player.getUniqueId();
        if (!placed.privateFor.isEmpty() && placed.privateFor.contains(id)) {
            return;
        }
        if (placed.approach(id, animation, System.currentTimeMillis())) {
            startPrivate(viewer.player, placed, animation, true);
        }
    }

    /**
     * Plays the frames due at this tick: those of the loops of the blocks someone sees, all in step, those of the
     * animations a click, a placement or a command started for everyone, and those commands play for some players.
     */
    private void animate() {
        if (!this.flashing.isEmpty()) {
            endFlashes();
        }
        if (!this.privatePlays.isEmpty()) {
            animatePrivate();
        }
        // an error of one model does not stop the others
        for (PlacedDisplay placed : this.spinning) {
            try {
                spin(placed);
            } catch (RuntimeException e) {
                failed(placed, e);
            }
        }
        for (PlacedDisplay placed : this.looping) {
            try {
                loop(placed);
            } catch (RuntimeException e) {
                failed(placed, e);
            }
        }
        for (Iterator<PlacedDisplay> iterator = this.playing.iterator(); iterator.hasNext(); ) {
            PlacedDisplay placed = iterator.next();
            boolean active = false;
            try {
                active = playStarted(placed);
            } catch (RuntimeException e) {
                failed(placed, e);
                java.util.Arrays.fill(placed.startedAt, -1);
                placed.publicStamp++;
            }
            if (!active) {
                iterator.remove();
            }
        }
    }

    /**
     * Said once a model: it would come back every tick.
     */
    private void failed(PlacedDisplay placed, RuntimeException e) {
        if (this.reportedModels.add("animate " + placed.modelName)) {
            this.plugin.getLogger().log(Level.WARNING, "Could not animate the custom block " + placed.modelName, e);
        }
    }

    /**
     * Sends the parts of a wheel further when one of their glides ends, back for another half turn with the first one: nothing else is sent of it
     * meanwhile. The players whose game cannot do that are sent it turned, pose by pose.
     */
    private void wheel(PlacedDisplay placed, Spin spin) {
        for (boolean late : new boolean[]{false, true}) {
            Object packet = spin.left(late, this.tick) == spin.step ? placed.wheelPacket(this.nms, late, this.tick) : null;
            if (packet != null) {
                for (Viewer viewer : placed.viewers) {
                    if (viewer.glides && !isCalmed(viewer, placed)) {
                        Object length = placed.wheelLengthPacket(this.nms, viewer, late);
                        if (length != null) {
                            this.nms.send(viewer.player, length);
                        }
                        this.nms.send(viewer.player, packet);
                    }
                }
            }
        }
        int step = spin.poseStep();
        if (this.tick % step == 0) {
            Object poses = null;
            for (Viewer viewer : placed.viewers) {
                if (!viewer.glides && !isCalmed(viewer, placed)) {
                    poses = poses == null ? placed.wheelPoses(this.nms, (long) this.tick + step, step) : poses;
                    this.nms.send(viewer.player, poses);
                }
            }
        }
    }

    /**
     * Puts a wheel at once where it is now for a player, and on its way, or at rest.
     */
    private void turnWheel(Viewer viewer, PlacedDisplay placed, boolean turning) {
        if (viewer.glides) {
            this.nms.send(viewer.player, turning ? placed.wheelResumePacket(this.nms, this.tick) : placed.wheelRestPacket(this.nms));
            if (turning) {
                placed.meetsWheel(viewer, this.tick);
            }
        } else {
            this.nms.send(viewer.player, placed.wheelRestPacket(this.nms));
            this.nms.send(viewer.player, placed.wheelPoses(this.nms, turning ? this.tick : 0, 0));
        }
    }

    private void spin(PlacedDisplay placed) {
        Spin spin = placed.model.spin;
        if (spin != null && spin.wheel()) {
            wheel(placed, spin);
        } else if (spin != null && spin.starts(this.tick) && !placed.viewers.isEmpty()) {
            // where the spin has them in a step: the clients glide there meanwhile
            Object packet = placed.spinPacket(this.nms, spin.angle((long) this.tick + spin.step));
            for (Viewer viewer : placed.viewers) {
                if (!isCalmed(viewer, placed)) {
                    this.nms.send(viewer.player, packet);
                }
            }
        }
    }

    private void loop(PlacedDisplay placed) {
        List<DisplayAnimation> animations = placed.model.animations;
        for (int i = 0; i < animations.size(); i++) {
            DisplayAnimation animation = animations.get(i);
            if (animation.trigger == DisplayAnimation.Trigger.LOOP) {
                play(placed, i, animation, animation.startingAt[this.tick % animation.duration]);
                sound(placed, animation, this.tick % animation.duration);
                sparks(placed, i, animation, this.tick % animation.duration, null);
                flash(placed, i, animation, this.tick % animation.duration, null);
            }
        }
    }

    /**
     * @return whether an animation of the block, started for everyone, still plays
     */
    private boolean playStarted(PlacedDisplay placed) {
        List<DisplayAnimation> animations = placed.model.animations;
        boolean active = false;
        for (int i = 0; i < animations.size() && i < placed.startedAt.length; i++) {
            if (placed.startedAt[i] < 0) {
                continue;
            }
            DisplayAnimation animation = animations.get(i);
            int elapsed = this.tick - placed.startedAt[i];
            if (elapsed >= 0 && elapsed <= animation.duration) {
                play(placed, i, animation, animation.startingAt[elapsed]);
                sound(placed, animation, elapsed);
                sparks(placed, i, animation, elapsed, null);
                flash(placed, i, animation, elapsed, null);
            }
            if (elapsed >= animation.duration) {
                placed.startedAt[i] = -1;
                placed.publicStamp++;
                // the parts it took from the loops go back to them
                rejoinLoops(placed, i);
            } else {
                active = true;
            }
        }
        return active;
    }

    /**
     * An animation everyone sees (a click, a command played for all) has ended: the parts it moved that a loop moves
     * too, whose frames the loops kept from everyone while it played, glide back to where the loops have them (or with
     * their frame when it is still on its way), for each player who sees the block and gets its frames, as they do for a
     * player once an animation played for him alone ends. Those another one still plays stay with it; those turned
     * towards a player stay so. The whole model as well, when it and a loop both move it.
     */
    private void rejoinLoops(PlacedDisplay placed, int index) {
        if (!placed.loops() || placed.viewers.isEmpty()) {
            return;
        }
        if (placed.model.animations.get(index).rooted && placed.carrierId >= 0 && !placed.rootBusy(this.tick)
                && placed.model.animations.stream().anyMatch(loop -> loop.rooted && loop.trigger == DisplayAnimation.Trigger.LOOP)) {
            carrierToLoops(placed, REJOIN_TICKS);
        }
        boolean[] looped = placed.model.looped;
        boolean[] busy = placed.busyParts(this.tick);
        // the parts not given back: all but those it moved that a loop moves too, and no other animation plays
        boolean[] skip = null;
        for (int part : placed.model.animations.get(index).touched) {
            if (looped[part] && (busy == null || !busy[part])) {
                if (skip == null) {
                    skip = new boolean[placed.entityIds.length];
                    java.util.Arrays.fill(skip, true);
                }
                skip[part] = false;
            }
        }
        if (skip == null) {
            return;
        }
        LookAt lookAt = placed.model.lookAt;
        boolean look = false;
        for (int p = 0; lookAt != null && p < lookAt.parts.length; p++) {
            look |= !skip[lookAt.parts[p]];
        }
        // where it left them: one it shows that the loop hides now, or the other way round, changes at once
        org.bukkit.util.Transformation[] held = placed.endPoses(index);
        List<DisplayAnimation> animations = placed.model.animations;
        for (Viewer viewer : placed.viewers) {
            if (!placed.privateFor.isEmpty() && placed.privateFor.contains(viewer.player.getUniqueId())) {
                // he gets the loops once the animation played for him ends
                continue;
            }
            Nearby near = lookAt == null ? null : viewer.near(placed);
            boolean looking = near != null && near.looking;
            // within the radius with his look taken by the animation: turned to him again at the next tick, from the loop
            boolean unturned = looking || near != null && near.gazing;
            Object calm = isCalmed(viewer, placed) ? placed.calmPacket(this.nms, REJOIN_TICKS, unturned, skip, held) : null;
            if (calm != null) {
                // back to rest for the loops his reduced effects still
                this.nms.send(viewer.player, calm);
            }
            for (int i = 0; i < animations.size(); i++) {
                DisplayAnimation loop = animations.get(i);
                if (loop.trigger != DisplayAnimation.Trigger.LOOP || isIdle(viewer, placed, i)) {
                    continue;
                }
                if (loop.distance > 0 && !plays(viewer, placed, i)) {
                    if (BooleanConfigValue.LOOP_DISTANCE_FREEZE && touches(loop, skip)) {
                        // too far for its frames: the whole loop where it stands now, still, its parts together
                        Object still = placed.loopPosePacket(this.nms, 1L << i, this.tick, unturned, busy);
                        if (still != null) {
                            this.nms.send(viewer.player, still);
                        }
                    }
                    continue;
                }
                Object packet = placed.rejoinPacket(this.nms, i, this.tick % loop.duration, REJOIN_TICKS, unturned, skip, held);
                if (packet != null) {
                    this.nms.send(viewer.player, packet);
                }
            }
            if (looking && look && placed.model.turnsFromFrames) {
                // turned towards him, where the loops that keep them looking have them now
                this.nms.send(viewer.player, placed.turnPacket(this.nms, near.yaw, near.pitch, REJOIN_TICKS, this.tick, restLoops(viewer, placed)));
            }
        }
    }

    /**
     * The frames and sounds due at this tick of the animations played for single players: only they get them.
     */
    private void animatePrivate() {
        for (Iterator<Map.Entry<UUID, List<PrivatePlay>>> entries = this.privatePlays.entrySet().iterator(); entries.hasNext(); ) {
            Map.Entry<UUID, List<PrivatePlay>> entry = entries.next();
            Viewer viewer = this.viewers.get(entry.getKey());
            Player player = viewer != null ? viewer.player : Bukkit.getPlayer(entry.getKey());
            for (Iterator<PrivatePlay> iterator = entry.getValue().iterator(); iterator.hasNext(); ) {
                PrivatePlay play = iterator.next();
                DisplayAnimation animation = play.placed.model.animations.get(play.animation);
                int elapsed = this.tick - play.startedAt;
                // most ticks of an animation start no frame and play no sound nor particle: nothing to look up then
                if (elapsed >= 0 && elapsed < animation.duration
                        && (animation.startingAt[elapsed] != null || animation.sparksAt[elapsed] != null || animation.notesAt[elapsed] != null
                        || animation.flashesAt[elapsed] != null)) {
                    boolean sees = viewer != null && viewer.shown.contains(play.placed);
                    // sounds come from the block: heard in its world only, and by those it is sent to when it has a
                    // visible-if
                    boolean hears = player != null && player.getWorld() == play.placed.world && (sees || !play.placed.model.conditional())
                            && (animation.soundRange <= 0 || play.placed.heardBy(player, animation.soundRange));
                    int[] starting = animation.startingAt[elapsed];
                    // an animation that keeps the parts of the look-at looking at him: its frames reach them turned
                    Nearby turned = sees && play.placed.model.lookAt != null && play.placed.model.composesLook[play.animation] && viewer.lookedAtBy(play.placed)
                            ? viewer.near(play.placed) : null;
                    if (starting != null) {
                        for (int frame : starting) {
                            Object packet = sees ? play.placed.framePacket(this.nms, play.animation, frame, turned != null) : null;
                            if (packet != null) {
                                this.nms.send(viewer.player, packet);
                            }
                            if (turned != null) {
                                Object look = play.placed.turnedFramePacket(this.nms, play.animation, frame, turned.yaw, turned.pitch);
                                if (look != null) {
                                    this.nms.send(viewer.player, look);
                                }
                            }
                            DisplayAnimation.Frame played = animation.frames[frame];
                            if (played.root() != null && play.placed.carrierId >= 0) {
                                if (sees) {
                                    boolean withGlide = play.carrierGlide != played.glide();
                                    long[] from = viewer.strays.getOrDefault(play.placed, play.placed.carrierFrom);
                                    this.nms.send(viewer.player, play.placed.rootFramePacket(this.nms, play.animation, frame, withGlide, from));
                                    viewer.strays.put(play.placed, play.placed.rootFrameFrom(play.animation, frame));
                                    play.carrierGlide = played.glide();
                                }
                                play.rootMoved = true;
                                play.rootTarget = played.root();
                            }
                            if (hears && played.sound() != null) {
                                player.playSound(play.placed.base(), played.sound(), played.volume(), played.pitch());
                            }
                            play.lastFrame = frame;
                        }
                    }
                    if (sees && animation.sparksAt[elapsed] != null) {
                        sparks(play.placed, play.animation, animation, elapsed, viewer);
                    }
                    if (sees) {
                        flash(play.placed, play.animation, animation, elapsed, viewer);
                    }
                    int[] due = animation.notesAt[elapsed];
                    if (hears && due != null) {
                        for (int note : due) {
                            DisplayAnimation.Note played = animation.notes[note];
                            player.playSound(play.placed.base(), played.sound(), played.volume(), played.pitch());
                        }
                    }
                }
                if (elapsed >= animation.duration) {
                    iterator.remove();
                    end(entry.getKey(), play);
                }
            }
            if (entry.getValue().isEmpty()) {
                entries.remove();
            }
        }
    }

    /**
     * Shows the particles of an animation due at a tick of it: to a player it is played for alone, or to those who see
     * the block and get its frames (not those watching an animation of their own on it, nor those too far for a loop
     * with a distance). Where the model's point is, as the block is turned, moved and sized, with the whole model when
     * its frames have moved it.
     *
     * @param only the player it is played for alone, null for everyone
     */
    private void sparks(PlacedDisplay placed, int index, DisplayAnimation animation, int at, @Nullable Viewer only) {
        int[] due = animation.sparksAt[at];
        if (due == null || placed.viewers.isEmpty()) {
            return;
        }
        int most = (int) Math.max(0, Math.min(Integer.MAX_VALUE, me.general_breddok.blockdisplaycreator.file.config.value.LongConfigValue.ANIMATION_PARTICLES_MAX));
        for (int spark : due) {
            DisplayAnimation.Spark shown = animation.sparks[spark];
            if (only != null) {
                PrivatePlay play = privatePlay(only.player.getUniqueId(), placed);
                // where the whole model is for him: where his animation took it, or where it was when it started
                org.joml.Vector3f root = play != null && (play.rootMoved || play.rootTarget != null) ? play.rootTarget
                        : placed.rootTarget(this.tick, restLoops(only, placed));
                spark(only, placed, shown, root, most);
                continue;
            }
            for (Viewer viewer : placed.viewers) {
                if (!placed.privateFor.isEmpty() && placed.privateFor.contains(viewer.player.getUniqueId())
                        || (animation.distance > 0 || viewer.reduced) && !plays(viewer, placed, index)) {
                    continue;
                }
                spark(viewer, placed, shown, placed.model.hasCarrier() ? placed.rootTarget(this.tick, restLoops(viewer, placed)) : null, most);
            }
        }
    }

    /**
     * Shows (or hides) for some ticks the parts of the flashes of an animation that start at a tick of it: to a player it is
     * played for alone, or to those who get its frames.
     *
     * @param only the player it is played for alone, null for everyone
     */
    private void flash(PlacedDisplay placed, int index, DisplayAnimation animation, int at, @Nullable Viewer only) {
        int[] due = animation.flashesAt[at];
        if (due == null || placed.viewers.isEmpty()) {
            return;
        }
        List<Viewer> seers = new ArrayList<>();
        if (only != null) {
            seers.add(only);
        } else {
            for (Viewer viewer : placed.viewers) {
                if ((placed.privateFor.isEmpty() || !placed.privateFor.contains(viewer.player.getUniqueId()))
                        && (animation.distance <= 0 && !viewer.reduced || plays(viewer, placed, index))) {
                    seers.add(viewer);
                }
            }
        }
        if (seers.isEmpty()) {
            return;
        }
        for (int flash : due) {
            DisplayAnimation.Flash shown = animation.flashes[flash];
            for (Viewer viewer : seers) {
                flash(placed, viewer, shown, false);
            }
            this.flashing.add(new Flashing(placed, shown, this.tick + shown.ticks(), seers));
        }
    }

    private void flash(PlacedDisplay placed, Viewer viewer, DisplayAnimation.Flash flash, boolean back) {
        LookAt lookAt = placed.model.lookAt;
        PrivatePlay own = placed.privateFor.isEmpty() ? null : privatePlay(viewer.player.getUniqueId(), placed);
        Object moving = null;
        if (lookAt != null && viewer.lookedAtBy(placed)) {
            // the head and all it wears, turning towards him or moved by a frame: together from here on, to the same place in
            // the time they had left
            Nearby near = viewer.near(placed);
            int left = Math.max(0, near.sentAt + lookAt.over - this.tick);
            PlacedDisplay.PublicPoses from = own != null ? privateLook(own, left) : placed.lookPoses(this.tick, left, restLoops(viewer, placed));
            if (left > 0 || onTheWay(from)) {
                moving = placed.turnPacket(this.nms, near.yaw, near.pitch, left, from, left > 0);
                if (left > 0 && placed.lasting(from, left)) {
                    near.resumeAt = this.tick + left;
                }
            }
        } else if (own == null) {
            PlacedDisplay.PublicPoses from = placed.publicPoses(flash.parts(), this.tick, 0, restLoops(viewer, placed));
            if (onTheWay(from)) {
                moving = placed.posesPacket(this.nms, flash.parts(), from);
            }
        }
        this.nms.send(viewer.player, placed.flashPacket(this.nms, flash, back, moving));
    }

    private static boolean onTheWay(PlacedDisplay.@Nullable PublicPoses poses) {
        for (int p = 0; poses != null && p < poses.ticks().length; p++) {
            if (poses.ticks()[p] > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Puts back the parts of the flashes whose time is over, for the players who were sent them and still see the block, whatever
     * became of the animation: an eyelid never stays closed.
     */
    private void endFlashes() {
        for (Iterator<Flashing> iterator = this.flashing.iterator(); iterator.hasNext(); ) {
            Flashing flashing = iterator.next();
            if (this.tick < flashing.until) {
                continue;
            }
            iterator.remove();
            for (Viewer viewer : flashing.viewers) {
                if (viewer.shown.contains(flashing.placed) && this.viewers.get(viewer.player.getUniqueId()) == viewer) {
                    flash(flashing.placed, viewer, flashing.flash, true);
                }
            }
        }
    }

    private void spark(Viewer viewer, PlacedDisplay placed, DisplayAnimation.Spark spark, @Nullable org.joml.Vector3f root, int most) {
        double[] at = placed.modelPoint(spark.position(), root);
        double[] spread = placed.modelSpread(spark.offset());
        int count = Math.min(spark.count(), most);
        if (spark.data() == null) {
            viewer.player.spawnParticle(spark.particle(), at[0], at[1], at[2], count, spread[0], spread[1], spread[2], spark.speed());
        } else {
            viewer.player.spawnParticle(spark.particle(), at[0], at[1], at[2], count, spread[0], spread[1], spread[2], spark.speed(), spark.data());
        }
    }

    private void sound(PlacedDisplay placed, DisplayAnimation animation, int at) {
        int[] due = animation.notesAt[at];
        if (due == null) {
            return;
        }
        for (int note : due) {
            DisplayAnimation.Note played = animation.notes[note];
            playSound(placed, placed.model.animations.indexOf(animation), animation, played.sound(), played.volume(), played.pitch());
        }
    }

    private void play(PlacedDisplay placed, int index, DisplayAnimation animation, int[] starting) {
        if (starting == null) {
            return;
        }
        // a loop leaves to an animation everyone sees that plays (a click) the parts it moves: none of its frames go
        // for them until it ends, then they come back to the loop gliding (see rejoinLoops)
        boolean[] busy = animation.trigger == DisplayAnimation.Trigger.LOOP && this.playing.contains(placed) ? placed.busyParts(this.tick) : null;
        // the whole model too, when it moves it
        boolean rootHeld = busy != null && animation.rooted && placed.rootBusy(this.tick);
        boolean loop = animation.trigger == DisplayAnimation.Trigger.LOOP;
        // players whose parts of this loop were just put back get none of its frames for a few ticks (see HOLD_TICKS)
        boolean holding = loop && !this.comingBack.isEmpty();
        for (int frame : starting) {
            // the frames of a loop go as what they change from the previous one (see DisplayModel#deltas)
            Object packet = placed.viewers.isEmpty() ? null : loop ? placed.loopFramePacket(this.nms, index, frame, false, busy)
                    : placed.framePacket(this.nms, index, frame, false, busy);
            if (packet != null) {
                Object unturned = null;
                for (Viewer viewer : placed.viewers) {
                    // a player watching an animation played for them alone gets the others' frames once it ends
                    if (!placed.privateFor.isEmpty() && placed.privateFor.contains(viewer.player.getUniqueId())) {
                        continue;
                    }
                    if ((animation.distance > 0 || viewer.reduced) && !plays(viewer, placed, index)) {
                        // too far from the block for this loop, or stilled by his reduced effects
                        continue;
                    }
                    if (holding && held(viewer, placed, index)) {
                        continue;
                    }
                    if (placed.model.lookAt != null && viewer.lookedAtBy(placed)) {
                        // the parts turned towards him stay so: he gets the frame of the others (an animation that moves
                        // them has made them turn back to it, see attend)
                        if (unturned == null) {
                            unturned = loop ? placed.loopFramePacket(this.nms, index, frame, true, busy) : placed.framePacket(this.nms, index, frame, true, busy);
                            if (unturned == null) {
                                unturned = Boolean.FALSE;
                            }
                        }
                        if (unturned != Boolean.FALSE) {
                            this.nms.send(viewer.player, unturned);
                        }
                        if (placed.model.composesLook[index]) {
                            // the animation keeps them looking at him: the frame, turned towards him
                            Nearby near = viewer.near(placed);
                            Object turned = placed.turnedFramePacket(this.nms, index, frame, near.yaw, near.pitch, busy);
                            if (turned != null) {
                                this.nms.send(viewer.player, turned);
                            }
                        }
                        continue;
                    }
                    this.nms.send(viewer.player, packet);
                }
                if (loop) {
                    // every client the frame goes to now holds it
                    placed.settle(index, frame);
                }
            }
            DisplayAnimation.Frame played = animation.frames[frame];
            if (played.root() != null && placed.carrierId >= 0 && !placed.viewers.isEmpty() && !rootHeld) {
                moveCarrierWithoutCalmed(placed, index, frame, played);
            }
            if (played.sound() != null) {
                playSound(placed, index, animation, played.sound(), played.volume(), played.pitch());
            }
            placed.lastFrame[index] = frame;
        }
    }

    /**
     * Sends the players who see a block the move of its carrier a frame moving the whole model makes, with the glide of
     * the frame only when they do not all have it already.
     */
    private void moveCarrier(PlacedDisplay placed, int index, int frame, DisplayAnimation.Frame played) {
        boolean withGlide = placed.carrierGlide != played.glide();
        long[] from = placed.carrierFrom;
        Object packet = placed.rootFramePacket(this.nms, index, frame, withGlide, from);
        boolean skipped = false;
        DisplayAnimation animation = placed.model.animations.get(index);
        boolean holding = animation.distance > 0 && !this.comingBack.isEmpty();
        for (Viewer viewer : placed.viewers) {
            if (!placed.privateFor.isEmpty() && placed.privateFor.contains(viewer.player.getUniqueId())
                    || animation.distance > 0 && !plays(viewer, placed, index) || holding && held(viewer, placed, index)) {
                skipped = true;
                viewer.strays.putIfAbsent(placed, from);
                continue;
            }
            // from where his client has it: he is with the others again after that
            long[] own = viewer.strays.isEmpty() ? null : viewer.strays.remove(placed);
            this.nms.send(viewer.player, own == null || java.util.Arrays.equals(own, from) ? packet
                    : placed.rootFramePacket(this.nms, index, frame, withGlide, own));
        }
        placed.carrierFrom = placed.rootFrameFrom(index, frame);
        if (withGlide) {
            // those left out keep the glide they had
            placed.carrierGlide = skipped ? -1 : played.glide();
        }
    }

    /**
     * Stops drawing a block for those who see it.
     */
    private void hide(PlacedDisplay placed) {
        List<Viewer> viewers = leave(placed);
        if (viewers.isEmpty()) {
            return;
        }
        Object packet = placed.removePacket(this.nms);
        for (Viewer viewer : viewers) {
            if (viewer.player.isOnline()) {
                this.nms.send(viewer.player, packet);
                unsent(viewer, placed);
                hitbox(viewer.player, placed, false);
            }
        }
    }

    /**
     * Ends all that goes with a block as it is drawn: nobody sees it any more, but the clients that drew it are not told.
     *
     * @return the players they are of
     */
    private List<Viewer> leave(PlacedDisplay placed) {
        if (this.gizmos != null) {
            this.gizmos.forget(placed);
        }
        this.looping.remove(placed);
        this.spinning.remove(placed);
        dropPrivatePlays(placed);
        if (placed.model != null && placed.model.conditional()) {
            for (Viewer viewer : this.viewers.values()) {
                viewer.guarded.remove(placed);
                viewer.withheld.remove(placed);
            }
        }
        if (placed.viewers.isEmpty()) {
            return List.of();
        }
        List<Viewer> viewers = List.copyOf(placed.viewers);
        for (Viewer viewer : viewers) {
            viewer.shown.remove(placed);
            viewer.strays.remove(placed);
            viewer.forgetNear(placed);
            if (viewer.veil != null) {
                viewer.veil.changed();
            }
        }
        placed.viewers.clear();
        return viewers;
    }

    /**
     * Drops what a client was shown without telling it: it has already forgotten it, or is gone.
     */
    private void forget(Viewer viewer) {
        boolean online = viewer.player.isOnline();
        for (PlacedDisplay placed : viewer.shown) {
            placed.viewers.remove(viewer);
            if (placed.viewers.isEmpty()) {
                this.looping.remove(placed);
                this.spinning.remove(placed);
            }
            if (placed.hitbox != null && online) {
                hitbox(viewer.player, placed, false);
            }
        }
        viewer.shown.clear();
        if (viewer.veil != null) {
            viewer.veil.clear();
        }
        viewer.guarded.clear();
        viewer.withheld.clear();
        viewer.strays.clear();
        viewer.forgetAllNear();
        viewer.stale = true;
    }

    /**
     * Brings what a player is shown in line with the chunk they stand in.
     */
    private void update(Player player) {
        Viewer viewer = this.viewers.get(player.getUniqueId());
        if (viewer == null || viewer.player != player) {
            if (viewer != null) {
                forget(viewer);
            }
            viewer = new Viewer(player);
            viewer.reduced = this.plugin.getReducedEffects().isReduced(player.getUniqueId());
            this.viewers.put(player.getUniqueId(), viewer);
        }
        if (viewer.veil != null && !(BooleanConfigValue.HIDE_BEHIND_WALLS && viewer.veil.isCurrent(this.plugin, player))) {
            viewer.veil.lift(this.nms, viewer);
            viewer.veil = null;
        }
        if (viewer.veil == null && BooleanConfigValue.HIDE_BEHIND_WALLS) {
            // asked again while the server says nothing: it may start looking through walls at any time
            viewer.veil = WallVeil.of(this.plugin, player);
        }
        Location location = player.getLocation(this.placeHere);
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        int chunkX = location.getBlockX() >> 4;
        int chunkZ = location.getBlockZ() >> 4;
        int y = location.getBlockY();
        if (!world.getUID().equals(viewer.world)) {
            forget(viewer);
        } else if (!viewer.stale && chunkX == viewer.chunkX && chunkZ == viewer.chunkZ && Math.abs(y - viewer.y) < HEIGHT_STEP
                && !hasWalked(viewer, location)) {
            return;
        }
        viewer.lookedFromX = location.getX();
        viewer.lookedFromZ = location.getZ();
        // a block he sees is kept a little further for who walks around the limit, not for who just asked for fewer effects
        int margin = viewer.reduced && viewer.stale ? 0 : HEIGHT_MARGIN;
        viewer.world = world.getUID();
        viewer.chunkX = chunkX;
        viewer.chunkZ = chunkZ;
        viewer.y = y;
        viewer.stale = false;
        // the chunks to look in: those of the model seen from the furthest away
        int radius = Math.max(radius(world), radius(world, this.farthest));

        List<PlacedDisplay> leaving = null;
        for (Iterator<PlacedDisplay> iterator = viewer.shown.iterator(); iterator.hasNext(); ) {
            PlacedDisplay placed = iterator.next();
            if (!inRange(viewer, placed, margin)) {
                iterator.remove();
                placed.viewers.remove(viewer);
                viewer.strays.remove(placed);
                viewer.forgetNear(placed);
                unsent(viewer, placed);
                if (placed.viewers.isEmpty()) {
                    this.looping.remove(placed);
                    this.spinning.remove(placed);
                }
                if (placed.model.conditional()) {
                    viewer.guarded.remove(placed);
                    hitbox(player, placed, false);
                }
                if (leaving == null) {
                    leaving = new ArrayList<>();
                }
                leaving.add(placed);
            }
        }
        if (leaving != null && viewer.veil != null) {
            viewer.veil.changed();
        }
        if (!viewer.withheld.isEmpty()) {
            // the blocks held back from him that are now out of his range are no longer checked
            for (Iterator<PlacedDisplay> iterator = viewer.withheld.iterator(); iterator.hasNext(); ) {
                PlacedDisplay placed = iterator.next();
                if (!inRange(viewer, placed, HEIGHT_MARGIN)) {
                    iterator.remove();
                    viewer.guarded.remove(placed);
                }
            }
        }
        if (leaving != null) {
            int count = 0;
            for (PlacedDisplay placed : leaving) {
                count += placed.allIds.length;
            }
            int[] ids = new int[count];
            int offset = 0;
            for (PlacedDisplay placed : leaving) {
                System.arraycopy(placed.allIds, 0, ids, offset, placed.allIds.length);
                offset += placed.allIds.length;
            }
            this.nms.send(player, this.nms.removePacket(ids));
        }

        showModelsAround(viewer, world, chunkX, chunkZ, radius);
        Map<Long, List<PlacedDisplay>> chunks = this.index.get(world.getUID());
        if (chunks == null || chunks.isEmpty()) {
            return;
        }
        int side = 2 * radius + 1;
        if (chunks.size() < side * side) {
            for (List<PlacedDisplay> list : chunks.values()) {
                PlacedDisplay any = list.isEmpty() ? null : list.get(0);
                if (any != null && inRange(any.chunkX() - chunkX, any.chunkZ() - chunkZ, radius)) {
                    showAll(viewer, list);
                }
            }
        } else {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (inRange(dx, dz, radius)) {
                        List<PlacedDisplay> list = chunks.get(chunkKey(chunkX + dx, chunkZ + dz));
                        if (list != null) {
                            showAll(viewer, list);
                        }
                    }
                }
            }
        }
    }

    /**
     * Sends a player the blocks of a chunk that came in his range.
     */
    private void showAll(Viewer viewer, List<PlacedDisplay> list) {
        boolean sent = false;
        for (PlacedDisplay placed : list) {
            if (!inRange(viewer, placed, 0) || viewer.shown.contains(placed) || viewer.withheld.contains(placed)) {
                continue;
            }
            if (!sent && !chunkSent(viewer.player, placed.chunkX(), placed.chunkZ())) {
                // the terrain first: a player who just arrived gets the decorations of a chunk once he has the chunk
                viewer.stale = true;
                return;
            }
            sent = true;
            reach(viewer, placed);
        }
    }

    // Paper only: whether the server has sent a chunk to the player yet
    private static final java.lang.reflect.Method CHUNK_SENT = chunkSentMethod();

    private static java.lang.reflect.Method chunkSentMethod() {
        try {
            return Player.class.getMethod("isChunkSent", long.class);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    private static boolean chunkSent(Player player, int chunkX, int chunkZ) {
        if (CHUNK_SENT == null) {
            return true;
        }
        try {
            return (boolean) CHUNK_SENT.invoke(player, (long) chunkX & 0xffffffffL | ((long) chunkZ & 0xffffffffL) << 32);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    private static boolean inRange(int dx, int dz, int radius) {
        return dx * dx + dz * dz <= radius * radius + radius;
    }

    /**
     * Whether a player is close enough to a custom block to be sent it: by the chunks between them and, when its
     * file sets a {@code display.view-distance}, {@code view-above} or {@code view-below}, by their difference in
     * height too. Clients draw a model with a view distance only within that many blocks in every direction: without
     * this, a block in a cave was sent, with every frame of its animations, to the players standing above it.
     *
     * @param margin how many more blocks of height a block already shown is kept for, so that a player moving around
     *               the limit does not get it again and again
     */
    private boolean inRange(Viewer viewer, PlacedDisplay placed, int margin) {
        if (!inRange(placed.chunkX() - viewer.chunkX, placed.chunkZ() - viewer.chunkZ, radius(placed))) {
            return false;
        }
        if (placed.model == null) {
            return true;
        }
        int height = viewer.y - placed.y;
        int limit = height >= 0 ? placed.viewAbove() : placed.viewBelow();
        if (isSentCloser(viewer, placed)) {
            if (!isClose(viewer, placed, margin)) {
                return false;
            }
            limit = limit < 0 ? limit : this.plugin.getReducedEffects().distance(limit);
        }
        return limit < 0 || Math.abs(height) <= limit + margin;
    }

    /**
     * How many chunks away a custom block is shown: as far as its model asks, or as the world tracks display
     * entities, within the chunks the server sends.
     */
    private int radius(PlacedDisplay placed) {
        return placed.model == null || placed.viewDistance() <= 0 ? radius(placed.world) : radius(placed.world, placed.viewDistance());
    }

    private static int radius(World world, int blocks) {
        return blocks <= 0 ? 0 : Math.max(1, Math.min((blocks + 15) >> 4, world.getViewDistance()));
    }

    /**
     * How many chunks away a custom block is shown: the distance the server tracks display entities at in this
     * world, within the chunks it sends.
     */
    private int radius(World world) {
        Integer range = this.ranges.get(world.getName());
        if (range == null) {
            range = range(world);
            this.ranges.put(world.getName(), range);
        }
        return range;
    }

    private static int range(World world) {
        return Math.max(1, Math.min((displayTrackingRange(world) + 15) >> 4, world.getViewDistance()));
    }

    /**
     * The distance, in blocks, the server tracks display entities at in this world. Up to 26.3 it is in
     * spigot.yml; since 26.4 Paper keeps it in the world's own configuration (entities.tracking-range.display).
     */
    private static int displayTrackingRange(World world) {
        try {
            YamlConfiguration spigot = Bukkit.spigot().getConfig();
            return spigot.getInt("world-settings." + world.getName() + ".entity-tracking-range.display",
                    spigot.getInt("world-settings.default.entity-tracking-range.display", 128));
        } catch (NoSuchMethodError | UnsupportedOperationException ignored) {
            // 26.4: no spigot.yml any more
        }
        try {
            Object level = world.getClass().getMethod("getHandle").invoke(world);
            Object config = level.getClass().getMethod("paperConfig").invoke(level);
            Object entities = config.getClass().getField("entities").get(config);
            Object trackingRange = entities.getClass().getField("trackingRange").get(entities);
            return trackingRange.getClass().getField("display").getInt(trackingRange);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return 128;
        }
    }

    /**
     * How far, in blocks, a block without a distance of its own is sent in a world.
     */
    int defaultViewBlocks(World world) {
        return radius(world) * 16;
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    // ---------- Players with reduced effects ----------

    /**
     * A player asked for fewer effects, or for all of them again (see {@link ReducedEffects}). What he sees is not sent to him
     * again: in one frame, the parts of the loops go to rest, or back where these have them now. The blocks out of his new
     * distance go, or come, at the next look at where he is.
     */
    synchronized void effects(Player player, boolean reduced) {
        Viewer viewer = this.viewers.get(player.getUniqueId());
        if (viewer == null || viewer.player != player || viewer.reduced == reduced) {
            // not sent anything yet: he starts as he chose
            return;
        }
        viewer.reduced = reduced;
        viewer.stale = true;
        this.nms.gather();
        try {
            for (PlacedDisplay placed : viewer.shown) {
                if (reduced) {
                    calm(viewer, placed);
                } else {
                    wake(viewer, placed);
                }
            }
        } finally {
            this.nms.release();
        }
    }

    /**
     * Whether the loops and the spin of a block are stilled for a player: he asked for fewer effects, the block has them (an
     * administrator may have stopped them), and it is not a model shown to him alone, which he asked for (a preview).
     */
    private static boolean isCalmed(Viewer viewer, PlacedDisplay placed) {
        return viewer.reduced && placed.loops() && (placed.shownFor == null || placed.shownFor.only == null);
    }

    /**
     * The loops of a block (bit i for the animation i) his reduced effects keep from a player: their parts are at rest on his
     * client, {@link DisplayModel#AT_REST} among them. 0 for the other players.
     */
    private static long idleLoops(Viewer viewer, PlacedDisplay placed) {
        return isCalmed(viewer, placed) && placed.model.idleLoops != 0 ? placed.model.idleLoops | DisplayModel.AT_REST : 0L;
    }

    private static boolean isIdle(Viewer viewer, PlacedDisplay placed, int animation) {
        return viewer.reduced && animation < 63 && (idleLoops(viewer, placed) & 1L << animation) != 0;
    }

    /**
     * Whether a player hears a loop his reduced effects still: within its {@code distance}, as the others.
     */
    private static boolean hearsIdle(Viewer viewer, PlacedDisplay placed, int animation) {
        Nearby near = viewer.near(placed);
        return isIdle(viewer, placed, animation) && near != null && (near.loopsIn & 1L << animation) != 0;
    }

    /**
     * Whether a player is not sent, for his reduced effects, a loop that moves the whole model: nor the glides its frames give
     * the carrier, whose own is then not known.
     */
    private static boolean hasOwnGlide(Viewer viewer, PlacedDisplay placed) {
        return viewer.reduced && placed.carrierId >= 0 && (idleLoops(viewer, placed) & placed.model.rootedLoops) != 0;
    }

    /**
     * The glide a player's client has for the teleports of the carrier of a block, -1 when it is not known.
     */
    private static int heldGlide(Viewer viewer, PlacedDisplay placed) {
        return hasOwnGlide(viewer, placed) ? -1 : placed.carrierGlide;
    }

    /**
     * {@link #moveCarrier}, without the players whose reduced effects keep the loop from them: they are no viewers of the
     * block for that frame, which tells nothing of the glide they have. A frame they get (a click) finds them with the glide
     * of the others.
     */
    private void moveCarrierWithoutCalmed(PlacedDisplay placed, int index, int frame, DisplayAnimation.Frame played) {
        List<Viewer> calmed = null;
        for (Viewer viewer : placed.viewers) {
            if (hasOwnGlide(viewer, placed)) {
                calmed = calmed == null ? new ArrayList<>(2) : calmed;
                calmed.add(viewer);
            }
        }
        if (calmed == null) {
            moveCarrier(placed, index, frame, played);
            return;
        }
        if ((placed.model.idleLoops & 1L << index) == 0) {
            for (Viewer viewer : calmed) {
                if (placed.carrierGlide >= 0 && !placed.privateFor.contains(viewer.player.getUniqueId())) {
                    this.nms.send(viewer.player, this.nms.dataPacket(placed.carrierId, this.nms.teleportDurationValues(placed.carrierGlide)));
                }
            }
            moveCarrier(placed, index, frame, played);
            return;
        }
        for (Viewer viewer : calmed) {
            // his client goes on counting the small moves of the carrier from where it has it
            viewer.strays.putIfAbsent(placed, placed.carrierFrom);
        }
        placed.viewers.removeAll(calmed);
        try {
            if (!placed.viewers.isEmpty()) {
                moveCarrier(placed, index, frame, played);
            }
        } finally {
            placed.viewers.addAll(calmed);
        }
    }

    /**
     * Puts at rest, at once, what the loops of a block moved for a player who is no longer sent them. The parts an animation
     * plays go there once it ends (see {@link #calmAfter} and {@link #rejoinLoops}).
     */
    private void calm(Viewer viewer, PlacedDisplay placed) {
        if (!isCalmed(viewer, placed)) {
            return;
        }
        DisplayModel model = placed.model;
        long idle = idleLoops(viewer, placed);
        if (idle != 0) {
            // none of them is to be put back for him any more
            this.comingBack.removeIf(back -> back.viewer == viewer && back.placed == placed);
            PrivatePlay own = placed.privateFor.isEmpty() ? null : privatePlay(viewer.player.getUniqueId(), placed);
            boolean[] skip = this.playing.contains(placed) ? placed.busyParts(this.tick) : null;
            boolean rootTaken = placed.rootBusy(this.tick);
            if (own != null) {
                DisplayAnimation played = model.animations.get(own.animation);
                skip = new boolean[placed.entityIds.length];
                for (int part : played.touched) {
                    skip[part] = true;
                }
                rootTaken = played.rooted;
                own.atRest = idle;
                for (int p = 0; own.lookFrom != null && p < own.lookFrom.length; p++) {
                    int part = model.lookAt.parts[p];
                    if (model.idled[part] && !skip[part]) {
                        own.lookFrom[p] = null;
                    }
                }
            }
            boolean looking = viewer.lookedAtBy(placed);
            Object rest = placed.calmPacket(this.nms, 0, looking, skip, null);
            if (rest != null) {
                this.nms.send(viewer.player, rest);
            }
            if (looking && (model.lookingLoops & idle) != 0) {
                // turned to him again, from their rest
                viewer.near(placed).looking = false;
            }
            if (hasOwnGlide(viewer, placed) && !rootTaken) {
                org.joml.Vector3f target = placed.rootTarget(this.tick, idle);
                this.nms.send(viewer.player, placed.carrierMove(this.nms, target, 0, -1, -1));
                viewer.carrierAt(placed, target);
                if (own != null) {
                    own.rootTarget = target;
                }
            }
        }
        if (placed.spins() && placed.model.spin.wheel()) {
            turnWheel(viewer, placed, false);
        } else if (placed.spins()) {
            this.nms.send(viewer.player, placed.spinJumpPacket(this.nms, 0f, 0));
        }
    }

    /**
     * Puts back what the loops of a block move for a player sent them again, as for one who comes back within the distance of
     * a loop (see {@link #comeBack}); once it ends when an animation plays for him alone (see {@link #wakenAfter}).
     */
    private void wake(Viewer viewer, PlacedDisplay placed) {
        if (!placed.loops() || placed.shownFor != null && placed.shownFor.only != null) {
            return;
        }
        // without loop-distance-freeze, one with a distance he is not within stays at rest
        long loops = placed.model.idleLoops & ~restLoops(viewer, placed);
        if (loops != 0 && !placed.privateFor.contains(viewer.player.getUniqueId())) {
            shareGlide(viewer, placed);
            comeBack(viewer, placed, loops);
            if (viewer.lookedAtBy(placed) && (placed.model.lookingLoops & loops) != 0) {
                viewer.near(placed).looking = false;
            }
        }
        if (placed.spins()) {
            if (placed.model.spin.wheel()) {
                turnWheel(viewer, placed, true);
            } else {
                this.nms.send(viewer.player, placed.spinJumpPacket(this.nms, placed.model.spin.angle(this.tick), placed.model.spin.step));
            }
            this.spinning.add(placed);
        }
    }

    /**
     * Gives a player sent again the loops that move the whole model the glide the others have for its carrier.
     */
    private void shareGlide(Viewer viewer, PlacedDisplay placed) {
        if (placed.carrierId >= 0 && placed.carrierGlide >= 0 && (placed.model.idleLoops & placed.model.rootedLoops) != 0) {
            this.nms.send(viewer.player, this.nms.dataPacket(placed.carrierId, this.nms.teleportDurationValues(placed.carrierGlide)));
        }
    }

    /**
     * The parts an animation played for a player alone, to its end, leaves to {@link #calmAfter}: those of the loops his
     * reduced effects still. Null for none.
     */
    private boolean @Nullable [] calmedAfter(Viewer viewer, PrivatePlay play) {
        return idleLoops(viewer, play.placed) != 0 && play.lastFrame == play.placed.model.animations.get(play.animation).frames.length - 1
                ? play.placed.model.idled : null;
    }

    /**
     * An animation played for a player with reduced effects ended: the parts the loops take back for the others glide to
     * rest, rather than being put there at once. The block is sent to him from less far again.
     */
    private void calmAfter(Viewer viewer, PrivatePlay play, boolean turned) {
        viewer.stale |= viewer.reduced;
        if (calmedAfter(viewer, play) == null) {
            return;
        }
        boolean[] skip = new boolean[play.placed.entityIds.length];
        java.util.Arrays.fill(skip, true);
        for (int part : play.placed.model.animations.get(play.animation).touched) {
            skip[part] = false;
        }
        Object rest = play.placed.calmPacket(this.nms, REJOIN_TICKS, turned, skip, play.placed.endPoses(play.animation));
        if (rest != null) {
            this.nms.send(viewer.player, rest);
        }
    }

    /**
     * The loops (bit i for the animation i) kept at rest for a player while an animation played for him alone, and sent to him
     * again since: put back once it has ended.
     */
    private long wakenAfter(Viewer viewer, PrivatePlay play) {
        if (play.atRest == 0 || viewer.reduced || !play.placed.loops()) {
            return 0L;
        }
        shareGlide(viewer, play.placed);
        return play.atRest & ~DisplayModel.AT_REST & ~skipLoops(viewer, play.placed);
    }

    /**
     * Whether a player with reduced effects is sent a block from less far than the others: not a model shown to him alone, nor
     * a block an animation plays on for him alone.
     */
    private static boolean isSentCloser(Viewer viewer, PlacedDisplay placed) {
        return viewer.reduced && (placed.shownFor == null || placed.shownFor.only == null)
                && (placed.privateFor.isEmpty() || !placed.privateFor.contains(viewer.player.getUniqueId()));
    }

    /**
     * Whether a block is within the distance a player with reduced effects is sent it from: in blocks, where the others are
     * sent it by whole chunks, as most of what a small computer has to draw stands in the chunks around it.
     *
     * @param margin more than 0 for a block he sees: it goes a little further than it came
     */
    private boolean isClose(Viewer viewer, PlacedDisplay placed, int margin) {
        int distance = this.plugin.getReducedEffects().distance(placed.viewDistance() > 0 ? placed.viewDistance() : defaultViewBlocks(placed.world))
                + (margin > 0 ? WALKED : 0);
        double dx = placed.baseX + placed.shift[0] - viewer.lookedFromX;
        double dz = placed.baseZ + placed.shift[2] - viewer.lookedFromZ;
        return dx * dx + dz * dz <= (double) distance * distance;
    }

    /**
     * How many blocks a player with reduced effects goes before what he is shown is worked out again.
     */
    private static final int WALKED = 4;

    private static boolean hasWalked(Viewer viewer, Location to) {
        double dx = to.getX() - viewer.lookedFromX;
        double dz = to.getZ() - viewer.lookedFromZ;
        return viewer.reduced && dx * dx + dz * dz >= WALKED * WALKED;
    }

    // ---------- Bookkeeping ----------

    private static String registryKey(World world, int chunkX, int chunkZ) {
        return world.getName() + ";" + chunkX + ";" + chunkZ;
    }

    private void register(World world, int chunkX, int chunkZ) {
        if (this.registry.putIfAbsent(registryKey(world, chunkX, chunkZ), Boolean.FALSE) == null) {
            this.registryDirty = true;
        }
    }

    private void unregister(World world, int chunkX, int chunkZ) {
        if (this.registry.remove(registryKey(world, chunkX, chunkZ)) != null) {
            this.registryDirty = true;
        }
    }

    /**
     * The file is shared with the island decoration counts, which add to each chunk the custom blocks it holds (see
     * {@link me.general_breddok.blockdisplaycreator.island.ChunkRegistryLine}): they read and write it.
     */
    private void loadRegistry() {
        IslandDecorations decorations = this.plugin.getIslandDecorations();
        if (decorations != null) {
            // a chunk listed twice (a line written by an older plugin beside a counted one) waits to be wiped if either says so
            decorations.readRegistry((chunk, reset) -> this.registry.merge(chunk, reset, Boolean::logicalOr));
        }
    }

    /**
     * @param now whether to write it at once (the plugin is being disabled), rather than soon, off the main thread
     */
    private void saveRegistry(boolean now) {
        IslandDecorations decorations = this.plugin.getIslandDecorations();
        if (decorations == null) {
            return;
        }
        if (now) {
            decorations.saveNow(this.registry);
        } else {
            decorations.saveSoon(this.registry);
        }
    }

    /**
     * One line for a whole batch of chunks rather than one per block.
     */
    private void scheduleSummary() {
        if (this.summaryScheduled) {
            return;
        }
        this.summaryScheduled = true;
        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            synchronized (this) {
                this.summaryScheduled = false;
                if (this.converted > 0) {
                    this.plugin.getLogger().info("Converted " + this.converted + " placed custom block(s) to packet display"
                            + (this.moved > 0 ? " (" + this.moved + " kept the place of their entities)" : ""));
                }
                if (this.restored > 0) {
                    this.plugin.getLogger().info("Gave " + this.restored + " placed custom block(s) their display entities back");
                }
                if (this.hitboxes > 0) {
                    this.plugin.getLogger().info("Refreshed the hitbox of " + this.hitboxes + " placed custom block(s) from their files");
                }
                if (this.lightened > 0) {
                    this.plugin.getLogger().info("Smoothed the animations of " + this.lightened + " custom block(s): " + this.updatesAfter
                            + " pose updates a turn instead of the " + this.updatesBefore + " their files write");
                }
                this.reader.execute(ModelReader.AHEAD, this.reader::saveCache);
                this.lightened = 0;
                this.updatesBefore = 0;
                this.updatesAfter = 0;
                this.converted = 0;
                this.moved = 0;
                this.restored = 0;
                this.hitboxes = 0;
            }
        }, 200L);
    }
}
