package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Has a player's client stop drawing the blocks that walls hide from him.
 * <p>
 * The server says which ones: DivineMC looks through walls for its own entities, and for the boxes plugins give it ({@code HiddenBoxes},
 * reached by name: on a server that does not have it, or has it off, every block is drawn). It answers early enough for a block to be drawn
 * before the player turns the corner that hid it, whatever his ping.
 * <p>
 * A hidden block keeps its entities on the client: only how far they are drawn goes to nothing, then back. It is a few bytes a part, and a
 * block that comes into view is there at once, its animations where they are.
 * <p>
 * Used by the thread that ticks the renderer.
 */
final class WallVeil {

    /**
     * The methods of {@code org.bxteam.divinemc.visibility.HiddenBoxes}, null when the server has none.
     */
    private record Server(MethodHandle of, MethodHandle watch, MethodHandle forget, MethodHandle forgetAll, MethodHandle isHidden, MethodHandle takeChanged) {

        @Nullable
        static Server find() {
            try {
                Class<?> boxes = Class.forName("org.bxteam.divinemc.visibility.HiddenBoxes", true, Player.class.getClassLoader());
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                return new Server(
                        lookup.findStatic(boxes, "of", MethodType.methodType(boxes, Plugin.class, Player.class))
                                .asType(MethodType.methodType(Object.class, Plugin.class, Player.class)),
                        lookup.findVirtual(boxes, "watch", MethodType.methodType(void.class, int.class, double.class, double.class, double.class,
                                double.class, double.class, double.class)).asType(MethodType.methodType(void.class, Object.class, int.class, double.class,
                                double.class, double.class, double.class, double.class, double.class)),
                        lookup.findVirtual(boxes, "forget", MethodType.methodType(void.class, int.class))
                                .asType(MethodType.methodType(void.class, Object.class, int.class)),
                        lookup.findVirtual(boxes, "forgetAll", MethodType.methodType(void.class)).asType(MethodType.methodType(void.class, Object.class)),
                        lookup.findVirtual(boxes, "isHidden", MethodType.methodType(boolean.class, int.class))
                                .asType(MethodType.methodType(boolean.class, Object.class, int.class)),
                        lookup.findVirtual(boxes, "takeChanged", MethodType.methodType(int[].class)).asType(MethodType.methodType(int[].class, Object.class)));
            } catch (ReflectiveOperationException | LinkageError e) {
                return null;
            }
        }
    }

    @Nullable
    private static final Server SERVER = Server.find();

    private final Object boxes;
    /**
     * The blocks the server watches for him, with the id it knows each by, that of its first entity; and the other way round.
     */
    private final Map<PlacedDisplay, Integer> watched = new HashMap<>();
    private final Map<Integer, PlacedDisplay> byId = new HashMap<>();
    private final Set<PlacedDisplay> hidden = new HashSet<>();
    private final Set<PlacedDisplay> moved = new HashSet<>(2);
    /**
     * The hidden blocks his client was sent again: it draws them, and nothing about them changes on the side of the server.
     */
    private final Set<PlacedDisplay> drawnAgain = new HashSet<>(2);
    private boolean stale = true;

    private WallVeil(Object boxes) {
        this.boxes = boxes;
    }

    /**
     * @return null when the server does not look through walls for this player
     */
    @Nullable
    static WallVeil of(Plugin plugin, Player player) {
        // the clients of Bedrock players are not sent these entities as they are
        if (SERVER == null || player.getUniqueId().getMostSignificantBits() == 0) {
            return null;
        }
        try {
            Object boxes = (Object) SERVER.of.invokeExact(plugin, player);
            return boxes == null ? null : new WallVeil(boxes);
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * Whether the server still looks through walls for this player with what was given to it: false once its setting was turned off, or off
     * and on again.
     */
    boolean isCurrent(Plugin plugin, Player player) {
        try {
            return (Object) SERVER.of.invokeExact(plugin, player) == this.boxes;
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * The blocks he is shown are no longer the same.
     */
    void changed() {
        this.stale = true;
    }

    /**
     * His client was just sent a block again: it draws it, whatever it did before.
     */
    void drawn(PlacedDisplay placed) {
        this.stale = true;
        if (this.hidden.remove(placed)) {
            this.drawnAgain.add(placed);
        }
    }

    /**
     * A block he sees was moved, turned or resized: he is shown it until it is looked for where it now is.
     */
    void moved(PlacedDisplay placed) {
        if (this.watched.containsKey(placed)) {
            this.moved.add(placed);
        }
    }

    /**
     * His client forgot everything, or he is gone.
     */
    void clear() {
        this.watched.clear();
        this.byId.clear();
        this.hidden.clear();
        this.moved.clear();
        this.drawnAgain.clear();
        this.stale = true;
        try {
            SERVER.forgetAll.invokeExact(this.boxes);
        } catch (Throwable e) {
            // said at the next tick, if he is still there
        }
    }

    int hidden() {
        return this.hidden.size();
    }

    /**
     * Sends him what changed since the last tick.
     */
    void tick(NmsBridge nms, DisplayRenderer.Viewer viewer) {
        if (this.stale) {
            this.stale = false;
            follow(viewer);
        }
        if (!this.moved.isEmpty()) {
            for (PlacedDisplay placed : this.moved) {
                Integer id = this.watched.get(placed);
                if (id != null) {
                    watch(placed, id);
                }
            }
            this.moved.clear();
        }
        int[] changed;
        try {
            changed = (int[]) SERVER.takeChanged.invokeExact(this.boxes);
        } catch (Throwable e) {
            throw failure(e);
        }
        if (changed.length == 0 && this.drawnAgain.isEmpty()) {
            return;
        }
        List<Object> packets = new ArrayList<>();
        for (int id : changed) {
            PlacedDisplay placed = this.byId.get(id);
            if (placed != null) {
                veil(nms, placed, id, packets);
            }
        }
        for (PlacedDisplay placed : this.drawnAgain) {
            Integer id = this.watched.get(placed);
            if (id != null) {
                veil(nms, placed, id, packets);
            }
        }
        this.drawnAgain.clear();
        if (!packets.isEmpty()) {
            nms.send(viewer.player, nms.bundle(packets));
        }
    }

    /**
     * Brings what his client draws of a block in line with what the server says of it.
     */
    private void veil(NmsBridge nms, PlacedDisplay placed, int id, List<Object> packets) {
        boolean hide = isHidden(id);
        if (hide ? this.hidden.add(placed) : this.hidden.remove(placed)) {
            veil(nms, placed, hide, packets);
        }
    }

    /**
     * Shows him everything again: walls are no longer looked through.
     */
    void lift(NmsBridge nms, DisplayRenderer.Viewer viewer) {
        // all of them, not only those known to be hidden: what was being sent when something failed may not have been noted
        List<Object> packets = new ArrayList<>();
        for (PlacedDisplay placed : this.watched.keySet()) {
            if (viewer.shown.contains(placed)) {
                veil(nms, placed, false, packets);
            }
        }
        if (!packets.isEmpty() && viewer.player.isOnline()) {
            nms.send(viewer.player, nms.bundle(packets));
        }
        clear();
    }

    private boolean isHidden(int id) {
        try {
            return (boolean) SERVER.isHidden.invokeExact(this.boxes, id);
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * Watches the blocks he is shown, and them only.
     */
    private void follow(DisplayRenderer.Viewer viewer) {
        for (Iterator<Map.Entry<PlacedDisplay, Integer>> iterator = this.watched.entrySet().iterator(); iterator.hasNext(); ) {
            Map.Entry<PlacedDisplay, Integer> entry = iterator.next();
            PlacedDisplay placed = entry.getKey();
            if (!viewer.shown.contains(placed) || placed.entityIds[0] != entry.getValue()) {
                iterator.remove();
                this.byId.remove(entry.getValue());
                this.hidden.remove(placed);
                try {
                    SERVER.forget.invokeExact(this.boxes, (int) entry.getValue());
                } catch (Throwable e) {
                    throw failure(e);
                }
            }
        }
        for (PlacedDisplay placed : viewer.shown) {
            // what another plugin shows to him alone is its own business: it may well be where he looks from elsewhere
            if ((placed.shownFor == null || !placed.shownFor.isForOne()) && placed.entityIds.length > 0 && !this.watched.containsKey(placed) && watch(placed, placed.entityIds[0])) {
                this.watched.put(placed, placed.entityIds[0]);
                this.byId.put(placed.entityIds[0], placed);
            }
        }
    }

    private boolean watch(PlacedDisplay placed, int id) {
        double[] box = placed.filled();
        if (box == null) {
            return false;
        }
        try {
            SERVER.watch.invokeExact(this.boxes, id, box[0], box[1], box[2], box[3], box[4], box[5]);
            return true;
        } catch (Throwable e) {
            throw failure(e);
        }
    }

    /**
     * What has a client stop drawing a block, or draw it again.
     */
    private static void veil(NmsBridge nms, PlacedDisplay placed, boolean hide, List<Object> packets) {
        List<?> nothing = hide ? nms.viewRangeValue(0f) : null;
        float[] ranges = placed.model.viewRanges;
        float last = Float.NaN;
        List<?> values = null;
        for (int part = 0; part < ranges.length; part++) {
            if (ranges[part] < 0) {
                continue;
            }
            if (hide) {
                values = nothing;
            } else if (ranges[part] != last) {
                last = ranges[part];
                values = nms.viewRangeValue(last);
            }
            if (values != null) {
                packets.add(nms.dataPacket(placed.entityIds[part], values));
            }
        }
    }

    private static RuntimeException failure(Throwable e) {
        return new IllegalStateException("The server no longer tells what walls hide", e);
    }
}
