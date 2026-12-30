package me.general_breddok.blockdisplaycreator.listener.world;

import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.commandparser.CommandLine;
import me.general_breddok.blockdisplaycreator.commandparser.LegacyDisplayNbt;
import me.general_breddok.blockdisplaycreator.custom.AutomaticCommandDisplaySummoner;
import com.jeff_media.customblockdata.CustomBlockData;
import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockService;
import java.util.concurrent.atomic.AtomicInteger;
import me.general_breddok.blockdisplaycreator.custom.block.ChunkData;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockKey;
import me.general_breddok.blockdisplaycreator.custom.block.HoverNames;
import me.general_breddok.blockdisplaycreator.custom.block.StoredBlock;
import me.general_breddok.blockdisplaycreator.data.manager.PersistentDataTypes;
import me.general_breddok.blockdisplaycreator.util.Costs;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;

/**
 * Repairs custom blocks placed while their summon command was still written for an older Minecraft version.
 * <p>
 * On Minecraft 26 the old {@code block_state} form is dropped at summon, so every block display of such a block
 * was saved holding air, and its text displays show their JSON source. When the entities of a chunk load, each
 * custom block found is compared with its definition, passenger by passenger, and the missing blocks and texts are
 * put back. A block that is already complete costs one pass over its passengers and changes nothing.
 */
public class DisplayRepairListener implements Listener {

    private final BlockDisplayCreator plugin;
    private final Map<String, List<List<LegacyDisplayNbt.Passenger>>> models = new ConcurrentHashMap<>();
    private final Set<String> unknownBlocks = ConcurrentHashMap.newKeySet();
    private final Map<String, String> signatures = new ConcurrentHashMap<>();
    private final AtomicInteger refreshed = new AtomicInteger();
    private final boolean repairDisplays;

    public DisplayRepairListener(BlockDisplayCreator plugin) {
        this.plugin = plugin;
        this.repairDisplays = LegacyDisplayNbt.serverNeedsModernNbt();
    }

    /**
     * Looks at the entities loaded before this listener existed or before the files of the custom blocks were read.
     */
    public void repairLoaded() {
        this.started = true;
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                this.toCheck.add(new Loaded(chunk, null));
            }
        }
    }

    /**
     * A chunk whose entities are to be looked at.
     *
     * @param entities those that loaded, null for all it holds
     */
    private record Loaded(Chunk chunk, @Nullable List<Entity> entities) {
    }

    /**
     * Full islands load several chunks at once: past this time in a tick, the others are looked at in the ticks after.
     */
    private static final long CHECK_NANOS = 300_000L;
    private final Queue<Loaded> toCheck = new ConcurrentLinkedQueue<>();

    /**
     * Looks at the chunks that loaded, from the first tick on.
     */
    public void start() {
        Bukkit.getScheduler().runTaskTimer(this.plugin, () -> {
            if (this.toCheck.isEmpty()) {
                return;
            }
            long costs = Costs.begin();
            long end = System.nanoTime() + CHECK_NANOS;
            try {
                Loaded next;
                while (System.nanoTime() < end && (next = this.toCheck.poll()) != null) {
                    Chunk chunk = next.chunk();
                    if (chunk.isLoaded() && chunk.isEntitiesLoaded()) {
                        check(chunk, next.entities() == null ? List.of(chunk.getEntities()) : next.entities());
                    }
                }
            } finally {
                Costs.end(Costs.Part.CLICK_BOXES, costs);
            }
        }, 1L, 1L);
    }

    private volatile boolean started;

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        if (!event.getEntities().isEmpty()) {
            this.toCheck.add(new Loaded(event.getChunk(), event.getEntities()));
        }
    }

    private void check(Chunk chunk, List<Entity> entities) {
        List<Entity> displays = null;
        List<Interaction> interactions = null;
        for (Entity entity : entities) {
            if (entity instanceof Display) {
                displays = displays == null ? new ArrayList<>() : displays;
                displays.add(entity);
            } else if (entity instanceof Interaction interaction) {
                interactions = interactions == null ? new ArrayList<>() : interactions;
                interactions.add(interaction);
            }
        }
        if (displays != null) {
            repairAll(displays);
            sweepStray(chunk, displays);
        }
        if (interactions != null) {
            sweepEmptyCarriers(interactions);
            sweepStrayClickBoxes(chunk, interactions);
            for (Interaction interaction : interactions) {
                nameClickBox(interaction);
            }
        }
    }

    private final AtomicInteger named = new AtomicInteger();

    /**
     * Gives a click box that loads the hover name its file now has (none, when it no longer has one): the game
     * shows the custom name of the entity under a player's crosshair, so a placed block shows its name when it is
     * aimed at. Blocks placed before the key existed, or while the file said something else, take it here.
     */
    private void nameClickBox(Interaction box) {
        if (!box.isValid()) {
            return;
        }
        try {
            if (HoverNames.applyToClickBox(box) && this.named.getAndIncrement() == 0) {
                // one line for a whole batch of chunks rather than one per block
                Bukkit.getScheduler().runTaskLater(this.plugin, () -> this.plugin.getLogger().info(
                        "Updated the hover name of " + this.named.getAndSet(0) + " click box(es) from their files"), 200L);
            }
        } catch (RuntimeException e) {
            this.plugin.getLogger().log(Level.WARNING, "Could not name the click box at " + describe(box), e);
        }
    }

    /**
     * The files were read again: gives the click boxes of the loaded chunks the hover name they now have.
     *
     * @param renamed the custom blocks whose file gives them another than before
     */
    public void nameLoadedClickBoxes(Set<String> renamed) {
        if (renamed.isEmpty() || !this.started) {
            // while the plugin starts, repairLoaded names what is loaded once the worlds are ticking
            return;
        }
        me.general_breddok.blockdisplaycreator.island.IslandDecorations decorations = this.plugin.getIslandDecorations();
        decorations.forEachChunk((world, chunkX, chunkZ, blocks) -> {
            if (!decorations.holdsOneOf(world, chunkX, chunkZ, renamed) || !world.isChunkLoaded(chunkX, chunkZ)) {
                return;
            }
            for (StoredBlock block : ChunkData.read(world.getChunkAt(chunkX, chunkZ).getPersistentDataContainer(), chunkX, chunkZ, world.getMinHeight(), world.getMaxHeight(), (at, e) -> {
            })) {
                if (block.name() != null && renamed.contains(block.name())) {
                    for (UUID uuid : block.interactions()) {
                        if (Bukkit.getEntity(uuid) instanceof Interaction box) {
                            nameClickBox(box);
                        }
                    }
                }
            }
        });
    }

    private final AtomicInteger clickBoxes = new AtomicInteger();

    /**
     * Removes the click boxes of custom blocks that no block lists any more: its block is gone (broken without them,
     * moved elsewhere), or it lists other click boxes. A click on one finds its block by the position the box
     * carries, so such a box either does nothing or plays the block's click for a player who should not reach it
     * (a box left out of the list is never hidden by a {@code display.visible-if}). Up to 1.5.4.4-p60 a block whose
     * hitbox was summoned again when it was read kept listing its old boxes, and gained one more box at every read.
     * A block that lists no click box at all (placed by an old version) keeps its boxes.
     */
    private void sweepStrayClickBoxes(Chunk chunk, List<Interaction> entities) {
        List<Entity> stray = null;
        Set<String> listedHere = null;
        for (Interaction entity : entities) {
            if (!entity.isValid() || !entity.getPassengers().isEmpty()
                    || !entity.getPersistentDataContainer().has(CustomBlockKey.INTERACTION_IDENTIFIER, PersistentDataType.STRING)) {
                continue;
            }
            if (listedHere == null) {
                listedHere = listed(chunk.getPersistentDataContainer(), CustomBlockKey.INTERACTION_UUID);
            }
            if (listedHere.contains(entity.getUniqueId().toString())) {
                // a block of the chunk lists it, as for nearly all: where it was placed need not be read, which takes a hundred times as long
                continue;
            }
            Location at = CustomBlockKey.holder(entity).getLocation();
            if (at == null || at.getWorld() == null || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                continue;
            }
            CustomBlockData data = new CustomBlockData(at.getBlock(), this.plugin);
            boolean listed;
            if (!data.has(CustomBlockKey.NAME)) {
                listed = false;
            } else {
                java.util.UUID[] boxes = data.get(CustomBlockKey.INTERACTION_UUID, me.general_breddok.blockdisplaycreator.data.manager.PersistentDataTypes.UUID_ARRAY);
                listed = boxes == null || java.util.Arrays.asList(boxes).contains(entity.getUniqueId());
            }
            if (!listed) {
                if (stray == null) {
                    stray = new java.util.ArrayList<>();
                }
                stray.add(entity);
            }
        }
        if (stray == null) {
            return;
        }
        List<Entity> found = stray;
        // entities are still being added to the world while a chunk loads, and a block read at the same load may
        // summon its click boxes again: both are settled by the next tick, where each box is looked at once more
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            for (Entity entity : found) {
                if (!entity.isValid()) {
                    continue;
                }
                Location at = CustomBlockKey.holder(entity).getLocation();
                if (at == null || at.getWorld() == null || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                    continue;
                }
                CustomBlockData data = new CustomBlockData(at.getBlock(), this.plugin);
                java.util.UUID[] boxes = data.get(CustomBlockKey.INTERACTION_UUID, me.general_breddok.blockdisplaycreator.data.manager.PersistentDataTypes.UUID_ARRAY);
                if (data.has(CustomBlockKey.NAME) && (boxes == null || java.util.Arrays.asList(boxes).contains(entity.getUniqueId()))) {
                    continue;
                }
                entity.remove();
                if (this.clickBoxes.getAndIncrement() == 0) {
                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> this.plugin.getLogger().info(
                            "Removed " + this.clickBoxes.getAndSet(0) + " click box(es) no custom block lists any more"), 200L);
                }
            }
        });
    }

    /**
     * The entities the custom blocks of a chunk list, as text, by its data.
     *
     * @param kind the key they are listed under: their click boxes, their display entities
     */
    public static Set<String> listed(PersistentDataContainer chunk, NamespacedKey kind) {
        Set<String> entities = new HashSet<>();
        ChunkData.forEach(chunk, kind, (key, uuids) -> Collections.addAll(entities, uuids.split(",")));
        return entities;
    }

    private final AtomicInteger carriers = new AtomicInteger();

    /**
     * Removes the interactions a collision rode and lost: no size, no rider, nothing marking them. Older versions
     * left one behind each time a collision's shulker was refused (SuperiorSkyblock2 stops every spawn on an island
     * nobody is active on). It can be neither seen, clicked nor hit, and nothing else summons such an interaction.
     */
    private void sweepEmptyCarriers(List<Interaction> entities) {
        for (Interaction interaction : entities) {
            if (interaction.isValid()
                    && interaction.getInteractionWidth() == 0f && interaction.getInteractionHeight() == 0f
                    && interaction.getPassengers().isEmpty() && !interaction.isInsideVehicle()
                    && interaction.getScoreboardTags().isEmpty() && interaction.getPersistentDataContainer().isEmpty()) {
                interaction.remove();
                if (this.carriers.getAndIncrement() == 0) {
                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> this.plugin.getLogger().info(
                            "Removed " + this.carriers.getAndSet(0) + " empty collision interaction(s) left without their shulker"), 200L);
                }
            }
        }
    }

    private final AtomicInteger swept = new AtomicInteger();

    /**
     * Removes the real display entities of custom blocks that are shown through packets: when a block was converted
     * (or placed since), its entities are not listed in its data any more, so any real display still carrying its
     * name and position is a leftover (an old placement, a partial conversion, a block broken without them). It
     * would show the model a second time, and stay on screen once the block is broken.
     * <p>
     * Where an entity says it was placed takes a hundred times as long to read as the rest: it is on another thread, and only for those
     * no block of the chunk lists.
     */
    private void sweepStray(Chunk chunk, List<Entity> entities) {
        me.general_breddok.blockdisplaycreator.render.DisplayRenderer renderer = this.plugin.getDisplayRenderer();
        if (renderer == null || !renderer.isActive()) {
            return;
        }
        Map<Entity, byte[]> unlisted = new LinkedHashMap<>();
        Set<String> listedHere = null;
        for (Entity entity : entities) {
            PersistentDataContainer held = entity.getPersistentDataContainer();
            if (!(entity instanceof Display) || !held.has(CustomBlockKey.NAME, PersistentDataType.STRING)) {
                continue;
            }
            if (listedHere == null) {
                listedHere = listed(chunk.getPersistentDataContainer(), CustomBlockKey.DISPLAY_UUID);
            }
            byte[] place = listedHere.contains(entity.getUniqueId().toString()) ? null : held.get(CustomBlockKey.LOCATION, PersistentDataType.BYTE_ARRAY);
            if (place != null) {
                unlisted.put(entity, place);
            }
        }
        if (unlisted.isEmpty()) {
            return;
        }
        World world = chunk.getWorld();
        int chunkX = chunk.getX();
        int chunkZ = chunk.getZ();
        PersistentDataContainer copy = ChunkData.copy(chunk.getPersistentDataContainer());
        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            // the blocks of the chunk with display entities of their own
            Set<Location> real = new HashSet<>();
            for (StoredBlock block : ChunkData.read(copy, chunkX, chunkZ, world.getMinHeight(), world.getMaxHeight(), (at, e) -> {
            })) {
                if (block.name() != null && hasDisplays(block.ownCommands(), block.displays())) {
                    real.add(new Location(world, block.x(), block.y(), block.z()));
                }
            }
            Map<Entity, Location> doubtful = new LinkedHashMap<>();
            unlisted.forEach((entity, place) -> {
                Location at = PersistentDataTypes.LOCATION.fromPrimitive(place, copy.getAdapterContext());
                if (at != null && at.getWorld() != null && !real.contains(new Location(at.getWorld(), at.getBlockX(), at.getBlockY(), at.getBlockZ()))) {
                    doubtful.put(entity, at);
                }
            });
            if (!doubtful.isEmpty() && this.plugin.isEnabled()) {
                // entities are still being added to the world while a chunk loads: they go with the next tick
                Bukkit.getScheduler().runTask(this.plugin, () -> doubtful.forEach(this::removeStray));
            }
        });
    }

    private static boolean hasDisplays(boolean ownCommands, java.util.UUID[] listed) {
        return ownCommands || listed != null && listed.length > 0;
    }

    /**
     * Removes a display entity unless the block it was placed for has some of its own.
     */
    private void removeStray(Entity entity, Location at) {
        if (!entity.isValid() || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
            return;
        }
        CustomBlockData data = new CustomBlockData(at.getBlock(), this.plugin);
        if (data.has(CustomBlockKey.NAME) && hasDisplays(data.has(CustomBlockKey.DISPLAY_SPAWN_COMMAND), data.get(CustomBlockKey.DISPLAY_UUID, PersistentDataTypes.UUID_ARRAY))) {
            return;
        }
        BDCCustomBlockService.removeWithPassengers(entity);
        if (this.swept.getAndIncrement() == 0) {
            Bukkit.getScheduler().runTaskLater(this.plugin, () -> this.plugin.getLogger().info(
                    "Removed " + this.swept.getAndSet(0) + " display(s) left by custom blocks shown through packets"), 200L);
        }
    }

    private void repairAll(List<Entity> entities) {
        for (Entity entity : entities) {
            if (entity instanceof Display root && root.getVehicle() == null && !root.getPassengers().isEmpty()) {
                try {
                    repair(root);
                } catch (RuntimeException e) {
                    this.plugin.getLogger().log(Level.WARNING, "Could not check the custom block at " + describe(root), e);
                }
            }
        }
    }

    private void repair(Display root) {
        String name = me.general_breddok.blockdisplaycreator.custom.block.FormerNames.now(
                root.getPersistentDataContainer().get(CustomBlockKey.NAME, PersistentDataType.STRING));
        if (name == null) {
            return;
        }
        checkHitbox(root, name);
        if (!this.repairDisplays) {
            return;
        }
        List<Entity> passengers = root.getPassengers();
        for (List<LegacyDisplayNbt.Passenger> expected : this.models.computeIfAbsent(name, this::model)) {
            if (!matches(expected, passengers)) {
                continue;
            }
            int repaired = 0;
            for (int i = 0; i < expected.size(); i++) {
                Entity passenger = passengers.get(i);
                if (passenger instanceof BlockDisplay display) {
                    repaired += repairBlock(display, expected.get(i).block()) ? 1 : 0;
                } else if (passenger instanceof TextDisplay display) {
                    repaired += repairText(display) ? 1 : 0;
                }
            }
            if (repaired > 0) {
                this.plugin.getLogger().info("Repaired " + repaired + " display(s) of the custom block " + name
                        + " at " + describe(root));
            }
            return;
        }
    }

    /**
     * Compares the interactions and collisions the block was placed with to the ones its file describes now, and
     * has them replaced when they differ. Entities are still being added to the world while a chunk loads: the
     * replacement waits for the next tick.
     */
    private void checkHitbox(Display root, String name) {
        Location location = CustomBlockKey.holder(root).getLocation();
        if (location == null || location.getWorld() == null) {
            return;
        }
        String expected = this.signatures.computeIfAbsent(name, this::signature);
        if (expected.isEmpty()) {
            return;
        }
        CustomBlockData data = new CustomBlockData(location.getBlock(), this.plugin);
        if (!data.has(CustomBlockKey.NAME) || (expected.equals(data.get(CustomBlockKey.HITBOX, PersistentDataType.STRING))
                && !(this.plugin.getCustomBlockService() instanceof BDCCustomBlockService service && service.hasLostCollision(location)))) {
            return;
        }
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            if (!location.getWorld().isChunkLoaded(location.getBlockX() >> 4, location.getBlockZ() >> 4)
                    || !(this.plugin.getCustomBlockService() instanceof BDCCustomBlockService service)) {
                return;
            }
            try {
                if (service.refreshHitbox(location) && this.refreshed.getAndIncrement() == 0) {
                    // one line for a whole batch of chunks rather than one per block
                    Bukkit.getScheduler().runTaskLater(this.plugin, () -> this.plugin.getLogger().info(
                            "Refreshed the hitbox of " + this.refreshed.getAndSet(0) + " placed custom block(s) from their files"), 200L);
                }
            } catch (RuntimeException e) {
                this.plugin.getLogger().log(Level.WARNING, "Could not refresh the hitbox of the custom block at " + describe(root), e);
            }
        });
    }

    private String signature(String name) {
        AbstractCustomBlock definition = this.plugin.getCustomBlockStorage().peek(name);
        return definition == null ? "" : BDCCustomBlockService.hitboxSignature(definition);
    }

    /**
     * Forgets the parsed models: called when the custom block files are read again.
     */
    public void invalidate() {
        this.models.clear();
        this.signatures.clear();
    }

    /**
     * The passengers each summon command of a custom block spawns. Read once per block name.
     */
    private List<List<LegacyDisplayNbt.Passenger>> model(String name) {
        AbstractCustomBlock definition = this.plugin.getCustomBlockStorage().peek(name);
        List<List<LegacyDisplayNbt.Passenger>> model = new ArrayList<>();
        if (definition != null && definition.getDisplaySummoner() instanceof AutomaticCommandDisplaySummoner summoner
                && summoner.getCommands() != null) {
            for (CommandLine command : summoner.getCommands()) {
                model.add(LegacyDisplayNbt.passengers(command.toString()));
            }
        }
        return model;
    }

    /**
     * A model made of several summon commands has several roots: the command of a root is the one listing the same
     * kinds of displays in the same order.
     */
    private boolean matches(List<LegacyDisplayNbt.Passenger> expected, List<Entity> passengers) {
        if (expected.isEmpty() || expected.size() != passengers.size()) {
            return false;
        }
        for (int i = 0; i < expected.size(); i++) {
            String kind = expected.get(i).kind();
            Entity passenger = passengers.get(i);
            boolean same = kind != null && switch (kind) {
                case "block" -> passenger instanceof BlockDisplay;
                case "text" -> passenger instanceof TextDisplay;
                default -> passenger instanceof org.bukkit.entity.ItemDisplay;
            };
            if (!same) {
                return false;
            }
        }
        return true;
    }

    private boolean repairBlock(BlockDisplay display, String block) {
        if (block == null || !display.getBlock().getMaterial().isAir()) {
            return false;
        }
        BlockData data;
        try {
            data = Bukkit.createBlockData(block);
        } catch (IllegalArgumentException e) {
            if (this.unknownBlocks.add(block)) {
                this.plugin.getLogger().warning("Block '" + block + "' of a custom block is not known to this server: its display stays empty");
            }
            return false;
        }
        if (data.getMaterial().isAir()) {
            return false;
        }
        display.setBlock(data);
        return true;
    }

    /**
     * A text display summoned with the old form holds its JSON source as plain text: the component it describes
     * is parsed and set through the server's own Adventure classes, which keeps the font and the colours.
     */
    private boolean repairText(TextDisplay display) {
        String raw = display.getText();
        if (raw == null) {
            return false;
        }
        raw = raw.trim();
        if (!(raw.startsWith("[{\"") && raw.endsWith("]")) && !(raw.startsWith("{\"") && raw.endsWith("}"))) {
            return false;
        }
        try {
            ClassLoader server = Bukkit.class.getClassLoader();
            Class<?> componentClass = server.loadClass("net.kyori.adventure.text.Component");
            Class<?> serializerClass = server.loadClass("net.kyori.adventure.text.serializer.gson.GsonComponentSerializer");
            Object serializer = serializerClass.getMethod("gson").invoke(null);
            Method deserialize = server.loadClass("net.kyori.adventure.text.serializer.ComponentSerializer")
                    .getMethod("deserialize", Object.class);
            Object component = deserialize.invoke(serializer, raw);
            TextDisplay.class.getMethod("text", componentClass).invoke(display, component);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private String describe(Entity entity) {
        Location location = entity.getLocation();
        return location.getBlockX() + " " + location.getBlockY() + " " + location.getBlockZ() + " in " + entity.getWorld().getName();
    }
}
