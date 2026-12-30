package me.general_breddok.blockdisplaycreator.render;

import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockRotation;
import me.general_breddok.blockdisplaycreator.rotation.snapper.YawSnapper;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * A placed custom block whose display entities exist on the clients only.
 * <p>
 * Its position and rotation are the ones the block would give its real entities: they follow from where and how
 * it was placed, unless the block was placed elsewhere than on the centre of its block or its entities had been
 * moved before being replaced, in which case the placement is stored with the block.
 */
final class PlacedDisplay {

    final World world;
    final int x;
    final int y;
    final int z;
    final String modelName;
    final CustomBlockRotation rotation;
    final List<DisplayRenderer.Viewer> viewers = new ArrayList<>(2);
    /**
     * The model shown for another plugin this draws, null for a placed block (see {@link DisplayRenderer#show}): it
     * stands where it was shown, turned by the exact yaw it was given, and nothing of it is in the world.
     */
    DisplayRenderer.ShownModel shownFor;
    /**
     * The players a command plays an animation of the block for: until it ends, they get none of the frames the
     * others see.
     */
    final java.util.Set<UUID> privateFor = new java.util.HashSet<>(2);
    /**
     * The interactions and collisions of a block whose model has a {@code display.visible-if}: hidden from every
     * player but those it is sent to. Null for the other blocks.
     */
    UUID[] hitbox;

    /**
     * Where the block was placed: the point its interactions and collisions are laid out around.
     */
    double baseX;
    double baseY;
    double baseZ;
    /**
     * Where its display entities stand and how they are turned, when it differs from what its rotation gives.
     */
    double[] fixedPose;
    /**
     * How an operator moved the block from where its placement puts it: x, y, z in blocks, then yaw and pitch in
     * degrees added to its rotation, then the factor its size was multiplied by. Zeros and a one for a block that
     * stayed as it was placed.
     */
    final double[] shift = {0, 0, 0, 0, 0, 1};
    /**
     * The shift its interactions and collisions were last laid out for.
     */
    final double[] hitboxShift = {0, 0, 0, 0, 0, 1};
    /**
     * Whether its display entities currently glide between positions (an operator is moving it).
     */
    boolean gliding;

    /**
     * What its chunk keeps of it, from when a worker prepared it to when it is shown; null after.
     */
    me.general_breddok.blockdisplaycreator.custom.block.StoredBlock stored;
    DisplayModel model;
    /**
     * What the blocks of its model that stand as it does are sent, null while it is not worked out for them: it then works out
     * what it needs, part by part.
     */
    Stance stance;
    int[] entityIds;
    /**
     * For each animation of the model, the tick it was started at by a click or the placement, -1 while it rests.
     */
    int[] startedAt;
    /**
     * For each animation of the model, the last frame played since the block was shown at rest, -1 for none.
     */
    int[] lastFrame;
    private Object spawnPacket;
    private Object removePacket;
    private Object[][] framePackets;
    /**
     * The frames without the parts of the model's {@code look-at}, for the players they look at.
     */
    private Object[][] unturnedFramePackets;
    private Object[] restPackets;
    /**
     * The frames of the loops that move each part by what the previous frame left (see {@link DisplayModel#deltas}), and
     * the same without the parts of the model's {@code look-at}.
     */
    private Object[][] deltaPackets;
    private Object[][] unturnedDeltaPackets;
    /**
     * For each part whose loop frames are sent as deltas, or left out while they hold it ({@link DisplayModel#loopParts}),
     * whether some client may hold something else than the previous frame of its loop left: it was just sent the part, or a pose of it that is not a frame (the block was shown, put back
     * at rest, taken to where the loops have it, moved or resized), or it was not sent the frames since (an animation
     * played for him alone, a loop too far from him). The next frame of the part is then sent whole, to everyone: a client
     * of the block that was sent it before has a frame that needs nothing more. Null while no part has a delta.
     */
    private boolean[] unsure;
    private int unsureCount;
    /**
     * Whether the block is among those the renderer checks the players close to (its model has a {@code look-at} or
     * an {@code approach} animation, and someone sees it).
     */
    boolean attentive;
    /**
     * Whether an animation everyone sees takes the parts of the {@code look-at} away from the players: worked out for
     * all of them when {@code publicStamp} (counted up whenever such an animation starts or ends, or the model changes)
     * is no longer {@code publicChecked}, or at the tick {@code publicRecheckAt} one gets to its first tick.
     */
    int publicStamp;
    int publicChecked = -1;
    int publicRecheckAt = Integer.MAX_VALUE;
    boolean suspending;
    /**
     * Whether an animation played for one of the players who see the block takes the parts of its {@code look-at}
     * from him: worked out when {@code privateStamp} (counted up whenever such an animation starts or ends, or the model
     * changes) is no longer {@code privateChecked}, or at the tick {@code privateRecheckAt} one waiting to start does.
     */
    int privateStamp;
    int privateChecked = -1;
    int privateRecheckAt = Integer.MAX_VALUE;
    boolean privateSuspending;
    /**
     * Where the pivot of the model's {@code look-at} stands in the world, and the rotation that takes a direction of
     * the world into the model: worked out again once the block is moved. Null until needed.
     */
    private double[] lookCentre;
    private org.joml.Quaterniond lookBack;
    /**
     * By player, for each animation of the model, when its {@code approach} last played for him (milliseconds).
     */
    private java.util.Map<UUID, long[]> approached;
    /**
     * The id of the invisible display the parts of the model ride when its animations move the whole model, -1 for a
     * model without one.
     */
    int carrierId = -1;
    /**
     * The ids of every entity a client is sent for the block: those of the model, then the carrier's.
     */
    int[] allIds;
    /**
     * The glide, in ticks, every player who sees the block has for the teleports of its carrier, -1 when they do not
     * all have the same: a frame moving the whole model sends it only when it changes it.
     */
    int carrierGlide;
    /**
     * Where the clients that were sent every frame moving the whole model count the small moves of the carrier from (see
     * {@link NmsBridge#stepPacket}): where the last of these frames sent it, x, y, z. Those that were not have their own
     * ({@code Viewer#strays}). Null while nobody sees the block.
     */
    long[] carrierFrom;
    private Object passengersPacket;
    /**
     * For each animation, for each of its frames moving the whole model, the move of the carrier, alone then with the glide
     * of the frame, and where each is counted from.
     */
    private Object[][] rootPackets;
    private Object[][] rootGlidePackets;
    private long[][][] rootFroms;
    private long[][][] rootGlideFroms;

    PlacedDisplay(World world, int x, int y, int z, String modelName, CustomBlockRotation rotation) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.modelName = modelName;
        this.rotation = rotation;
        this.baseX = x + 0.5;
        this.baseY = y;
        this.baseZ = z + 0.5;
    }

    int chunkX() {
        return this.x >> 4;
    }

    int chunkZ() {
        return this.z >> 4;
    }

    Location base() {
        return new Location(this.world, this.baseX, this.baseY, this.baseZ);
    }

    /**
     * Whether a player stands close enough to hear the sounds of an animation of the block: within its
     * {@code sound-range} of where the block is seen, an operator's moves included.
     */
    boolean heardBy(Player player, double range) {
        Location at = player.getLocation();
        if (at.getWorld() != this.world) {
            return false;
        }
        double dx = at.getX() - this.baseX - this.shift[0];
        double dy = at.getY() - this.baseY - this.shift[1];
        double dz = at.getZ() - this.baseZ - this.shift[2];
        return dx * dx + dy * dy + dz * dz <= range * range;
    }

    boolean isOffCentre() {
        return Math.abs(this.baseX - (this.x + 0.5)) > 1.0E-4 || Math.abs(this.baseY - this.y) > 1.0E-4 || Math.abs(this.baseZ - (this.z + 0.5)) > 1.0E-4;
    }

    /**
     * Gives the block a model, and entity ids to show it with.
     */
    void bind(DisplayModel model, NmsBridge nms) {
        int[] ids = new int[model.elements.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = nms.nextEntityId();
        }
        bind(model, ids, model.hasCarrier() ? nms.nextEntityId() : -1);
    }

    /**
     * Makes, for nobody, what a player who comes to see the block is sent: it as he gets it, then the frames of its animations.
     */
    void rehearse(DisplayModel model, NmsBridge nms) {
        bind(model, new int[model.elements.size()], model.hasCarrier() ? 0 : -1);
        spawnPacket(nms, null, 0, model.spin != null ? 0 : STILL);
        if (model.spin != null && model.spin.wheel()) {
            wheelPacket(nms, false, 0);
            wheelPacket(nms, true, 0);
            wheelPoses(nms, 0, 0);
        }
        for (int a = 0; a < model.animations.size(); a++) {
            try {
                rehearse(nms, a);
            } catch (RuntimeException e) {
                throw new ModelReader.Unplayable(model.animations.get(a).name, e);
            }
        }
        removePacket(nms);
    }

    private void rehearse(NmsBridge nms, int a) {
        DisplayAnimation animation = this.model.animations.get(a);
        boolean loop = animation.trigger == DisplayAnimation.Trigger.LOOP;
        if (loop && a < 64) {
            loopPosePacket(nms, 1L << a, 0, false, null);
        }
        for (int f = 0; f < animation.frames.length; f++) {
            if (loop) {
                loopFramePacket(nms, a, f, false, null);
                settle(a, f);
            } else {
                framePacket(nms, a, f);
            }
        }
    }

    /**
     * Gives the block the model and the entity ids of another one shown to the same players: a placement preview that
     * moves keeps its entities, and is teleported instead of being created again.
     */
    void bindAs(PlacedDisplay shown) {
        bind(shown.model, shown.entityIds, shown.carrierId);
    }

    private void bind(DisplayModel model, int[] ids, int carrier) {
        this.model = model;
        this.stance = model.stance(way());
        this.entityIds = ids;
        if (carrier >= 0) {
            this.carrierId = carrier;
            this.allIds = java.util.Arrays.copyOf(this.entityIds, this.entityIds.length + 1);
            this.allIds[this.entityIds.length] = this.carrierId;
        } else {
            this.carrierId = -1;
            this.allIds = this.entityIds;
        }
        this.carrierGlide = model.carrierGlide;
        this.passengersPacket = null;
        this.rootPackets = new Object[model.animations.size()][];
        this.rootGlidePackets = new Object[model.animations.size()][];
        this.rootFroms = new long[model.animations.size()][][];
        this.rootGlideFroms = new long[model.animations.size()][][];
        this.carrierFrom = null;
        this.spawnPacket = null;
        this.wheelPackets = null;
        this.removePacket = null;

        int animations = model.animations.size();
        this.startedAt = new int[animations];
        this.lastFrame = new int[animations];
        this.framePackets = new Object[animations][];
        this.unturnedFramePackets = new Object[animations][];
        this.deltaPackets = new Object[animations][];
        this.unturnedDeltaPackets = new Object[animations][];
        this.restPackets = new Object[animations];
        resetUnsure();
        java.util.Arrays.fill(this.startedAt, -1);
        java.util.Arrays.fill(this.lastFrame, -1);
        this.lookCentre = null;
        this.lookBack = null;
        this.lowered = null;
        this.publicStamp++;
        this.privateStamp++;
        // the animations may be others, in another order
        this.approached = null;
    }

    /**
     * Gives the block the same model with other frames for its animations (its entities stay): the packets of the
     * old frames are dropped, and an animation that ended keeps its end pose for players arriving.
     */
    void rebindAnimations(DisplayModel model) {
        for (int i = 0; i < this.lastFrame.length && i < model.animations.size(); i++) {
            if (this.lastFrame[i] >= 0) {
                DisplayAnimation.Frame[] before = this.model.animations.get(i).frames;
                DisplayAnimation.Frame[] after = model.animations.get(i).frames;
                int at = before[Math.min(this.lastFrame[i], before.length - 1)].at();
                int last = -1;
                while (last + 1 < after.length && after[last + 1].at() <= at) {
                    last++;
                }
                this.lastFrame[i] = this.lastFrame[i] == before.length - 1 ? after.length - 1 : last;
            }
        }
        this.model = model;
        this.stance = model.stance(way());
        this.lowered = null;
        this.publicStamp++;
        this.privateStamp++;
        this.framePackets = new Object[model.animations.size()][];
        this.unturnedFramePackets = new Object[model.animations.size()][];
        this.deltaPackets = new Object[model.animations.size()][];
        this.unturnedDeltaPackets = new Object[model.animations.size()][];
        this.restPackets = new Object[model.animations.size()];
        this.rootPackets = new Object[model.animations.size()][];
        this.rootGlidePackets = new Object[model.animations.size()][];
        this.rootFroms = new long[model.animations.size()][][];
        this.rootGlideFroms = new long[model.animations.size()][][];
        // the clients hold the frames of the animations as they were
        resetUnsure();
    }

    /**
     * Every part a loop moves is unsure: its next frame goes whole.
     */
    private void resetUnsure() {
        this.unsure = this.model.deltas == null ? null : new boolean[this.entityIds.length];
        this.unsureCount = 0;
        unsureAll();
    }

    /**
     * Notes that some clients may hold something else for every part than what its previous frame left.
     */
    void unsureAll() {
        if (this.unsure != null) {
            for (int part = 0; part < this.unsure.length; part++) {
                if (this.model.loopParts[part] && !this.unsure[part]) {
                    this.unsure[part] = true;
                    this.unsureCount++;
                }
            }
        }
    }

    /**
     * Notes that some clients may hold something else for some parts than what their previous frame left.
     */
    private void unsure(int[] parts) {
        if (this.unsure != null) {
            for (int part : parts) {
                unsure(part);
            }
        }
    }

    private void unsure(int part) {
        if (this.unsure != null && this.model.loopParts[part] && !this.unsure[part]) {
            this.unsure[part] = true;
            this.unsureCount++;
        }
    }

    /**
     * The frame of a loop has been sent to everyone it goes to: the parts it moves are sure again.
     */
    void settle(int animation, int frame) {
        if (this.unsureCount > 0) {
            int[] parts = this.model.animations.get(animation).frames[frame].parts();
            byte[] masks = this.model.deltas[animation][frame];
            for (int i = 0; i < parts.length; i++) {
                if (this.unsure[parts[i]] && masks[i] != DisplayModel.HELD_UNEVEN) {
                    this.unsure[parts[i]] = false;
                    this.unsureCount--;
                }
            }
        }
    }

    /**
     * The packet that takes the parts an animation moves back to rest over some ticks (at once for 0).
     */
    Object restPacket(NmsBridge nms, int animation, int ticks) {
        if (ticks <= 0) {
            return restPacket(nms, animation);
        }
        return restPacket(nms, animation, ticks, false);
    }

    /**
     * @param unturned without the parts of the model's {@code look-at}: for a player they look at, who gets them turned
     * @return null when nothing is left to send
     */
    Object restPacket(NmsBridge nms, int animation, int ticks, boolean unturned) {
        return restPacket(nms, animation, ticks, unturned, null);
    }

    /**
     * @param skip the parts left out, null for none
     */
    Object restPacket(NmsBridge nms, int animation, int ticks, boolean unturned, boolean @org.jetbrains.annotations.Nullable [] skip) {
        LookAt lookAt = unturned ? this.model.lookAt : null;
        if (lookAt == null && ticks <= 0 && skip == null) {
            return restPacket(nms, animation);
        }
        int[] touched = this.model.animations.get(animation).touched;
        unsure(touched);
        List<Object> parts = new ArrayList<>(touched.length);
        for (int part : touched) {
            if (lookAt != null && lookAt.turns(part) || skip != null && skip[part]) {
                continue;
            }
            org.bukkit.util.Transformation rest = this.model.elements.get(part).transformation();
            List<?> values = nms.poseValues(rest.getTranslation(), rest.getLeftRotation(), rest.getScale(), rest.getRightRotation(), Math.max(0, ticks));
            parts.add(nms.dataPacket(this.entityIds[part], sent(nms, part, values)));
        }
        return parts.isEmpty() && (lookAt != null || skip != null) ? null : nms.bundle(parts);
    }

    /**
     * The packet that puts the parts an animation moves back at rest at once.
     */
    Object restPacket(NmsBridge nms, int animation) {
        unsure(this.model.animations.get(animation).touched);
        if (this.restPackets[animation] == null) {
            int[] touched = this.model.animations.get(animation).touched;
            List<Object> parts = new ArrayList<>(touched.length);
            for (int part : touched) {
                org.bukkit.util.Transformation rest = this.model.elements.get(part).transformation();
                List<?> values = nms.poseValues(rest.getTranslation(), rest.getLeftRotation(), rest.getScale(), rest.getRightRotation(), 0);
                parts.add(nms.dataPacket(this.entityIds[part], sent(nms, part, values)));
            }
            this.restPackets[animation] = nms.bundle(parts);
        }
        return this.restPackets[animation];
    }

    /**
     * Stands for a frame that has nothing to send, among the packets kept.
     */
    private static final Object NOTHING = new Object();

    /**
     * The packet that starts the parts of a frame towards their pose: for each part, the start and the duration of the
     * interpolation and the fields of its transformation some pose of the model changes ({@link DisplayModel#varying}).
     * The client keeps the others, which every pose packet gives the same value. A part that never leaves its rest is
     * left out.
     *
     * @return null when the frame moves nothing
     */
    Object framePacket(NmsBridge nms, int animation, int frame) {
        return framePacket(nms, animation, frame, false);
    }

    /**
     * The parts the animations everyone sees, other than the loops, move while they play (a click, a command played for
     * all): the loops send none of their frames for them until these end, then take them back gliding. Null when none
     * plays.
     */
    @org.jetbrains.annotations.Nullable
    boolean[] busyParts(int tick) {
        boolean[] busy = null;
        List<DisplayAnimation> animations = this.model.animations;
        for (int a = 0; a < animations.size() && a < this.startedAt.length; a++) {
            if (this.startedAt[a] < 0 || this.startedAt[a] > tick || animations.get(a).trigger == DisplayAnimation.Trigger.LOOP) {
                continue;
            }
            if (busy == null) {
                busy = new boolean[this.entityIds.length];
            }
            for (int part : animations.get(a).touched) {
                busy[part] = true;
            }
        }
        return busy;
    }

    /**
     * @param unturned without the parts of the model's {@code look-at}: for a player they look at
     */
    Object framePacket(NmsBridge nms, int animation, int frame, boolean unturned) {
        return framePacket(nms, animation, frame, unturned, null);
    }

    /**
     * @param skip the parts left out (see {@link #busyParts}), null for none: the packet is then made afresh
     */
    Object framePacket(NmsBridge nms, int animation, int frame, boolean unturned, boolean @org.jetbrains.annotations.Nullable [] skip) {
        LookAt lookAt = unturned ? this.model.lookAt : null;
        if (skip != null) {
            DisplayAnimation.Frame played = this.model.animations.get(animation).frames[frame];
            List<Object> parts = new ArrayList<>(played.parts().length);
            for (int i = 0; i < played.parts().length; i++) {
                int part = played.parts()[i];
                int varying = this.model.varying[part];
                if (varying != 0 && !skip[part] && (lookAt == null || !lookAt.turns(part))) {
                    parts.add(nms.dataPacket(this.entityIds[part], wholeValues(nms, animation, frame, i)));
                }
            }
            return parts.isEmpty() ? null : nms.bundle(parts);
        }
        Object[][] all = lookAt != null ? this.unturnedFramePackets : this.framePackets;
        Object[] packets = all[animation];
        if (packets == null) {
            packets = all[animation] = new Object[this.model.animations.get(animation).frames.length];
        }
        if (packets[frame] == null) {
            DisplayAnimation.Frame played = this.model.animations.get(animation).frames[frame];
            List<Object> parts = new ArrayList<>(played.parts().length);
            for (int i = 0; i < played.parts().length; i++) {
                int part = played.parts()[i];
                int varying = this.model.varying[part];
                if (varying != 0 && (lookAt == null || !lookAt.turns(part))) {
                    parts.add(nms.dataPacket(this.entityIds[part], wholeValues(nms, animation, frame, i)));
                }
            }
            packets[frame] = parts.isEmpty() ? NOTHING : nms.bundle(parts);
        }
        return packets[frame] == NOTHING ? null : packets[frame];
    }

    /**
     * The packet that starts the parts of a frame of a loop towards their pose, as {@link #framePacket}, but each part is
     * sent only the fields the frame changes from the previous frame of the loop that moved it ({@link DisplayModel#deltas}):
     * a client that holds that frame is left with exactly the pose of this one. A part some client may not hold it for
     * (see {@code unsure}) is sent whole. Only the loops are sent so: the frames of the other animations, and those of a
     * loop without deltas, are those of {@link #framePacket}.
     * <p>
     * Whoever sends it calls {@link #settle} once every client it goes to has been sent it.
     *
     * @param skip the parts left out (see {@link #busyParts}), null for none
     * @return null when the frame moves nothing
     */
    Object loopFramePacket(NmsBridge nms, int animation, int frame, boolean unturned, boolean @org.jetbrains.annotations.Nullable [] skip) {
        byte[] masks = this.model.deltas == null || this.model.deltas[animation] == null ? null : this.model.deltas[animation][frame];
        if (masks == null) {
            return framePacket(nms, animation, frame, unturned, skip);
        }
        LookAt lookAt = unturned ? this.model.lookAt : null;
        DisplayAnimation.Frame played = this.model.animations.get(animation).frames[frame];
        boolean mixed = false;
        if (this.unsureCount > 0) {
            for (int part : played.parts()) {
                mixed |= this.unsure[part];
            }
        }
        if (skip != null || mixed) {
            // made afresh: the parts a client may not hold go whole
            return loopFrame(nms, animation, frame, masks, lookAt, skip, mixed);
        }
        Object[][] all = lookAt != null ? this.unturnedDeltaPackets : this.deltaPackets;
        Object[] packets = all[animation];
        if (packets == null) {
            packets = all[animation] = new Object[this.model.animations.get(animation).frames.length];
        }
        if (packets[frame] == null) {
            Object packet = loopFrame(nms, animation, frame, masks, lookAt, null, false);
            packets[frame] = packet == null ? NOTHING : packet;
        }
        return packets[frame] == NOTHING ? null : packets[frame];
    }

    private Object loopFrame(NmsBridge nms, int animation, int frame, byte[] masks, @org.jetbrains.annotations.Nullable LookAt lookAt,
                             boolean @org.jetbrains.annotations.Nullable [] skip, boolean wholeWhenUnsure) {
        DisplayAnimation.Frame played = this.model.animations.get(animation).frames[frame];
        List<Object> parts = new ArrayList<>(played.parts().length);
        for (int i = 0; i < played.parts().length; i++) {
            int part = played.parts()[i];
            int varying = this.model.varying[part];
            if (varying != 0 && (skip == null || !skip[part]) && (lookAt == null || !lookAt.turns(part))) {
                boolean whole = wholeWhenUnsure && this.unsure[part];
                if (!whole && DisplayModel.isHeld(masks[i])) {
                    // it is there already
                    continue;
                }
                parts.add(nms.dataPacket(this.entityIds[part], whole ? wholeValues(nms, animation, frame, i)
                        : this.stance != null ? this.stance.delta[animation][frame][i] : nms.frameValues(sent(nms, part, played.moving()[i]), masks[i])));
            }
        }
        return parts.isEmpty() ? null : nms.bundle(parts);
    }

    /**
     * The packet that puts a client that just received the block at rest where an animation has taken it: the
     * poses of its frames up to the given one, applied at once.
     * <p>
     * A pose is a whole transformation, so each part only needs the last one a frame gave it: one packet per part
     * at most, where replaying every frame would send frames × parts packets (8340 for a model of 139 parts turned
     * in 60 frames, past what a client takes in a bundle).
     */
    Object catchUpPacket(NmsBridge nms, int animation, int lastFrame) {
        return catchUpPacket(nms, animation, lastFrame, false);
    }

    /**
     * @param unturned without the parts of the model's {@code look-at}, for a player they look at
     * @return null when nothing is left to send
     */
    Object catchUpPacket(NmsBridge nms, int animation, int lastFrame, boolean unturned) {
        return catchUpPacket(nms, animation, lastFrame, unturned, null);
    }

    /**
     * @param skip the parts left out, null for none
     */
    Object catchUpPacket(NmsBridge nms, int animation, int lastFrame, boolean unturned, boolean @org.jetbrains.annotations.Nullable [] skip) {
        DisplayAnimation.Frame[] frames = this.model.animations.get(animation).frames;
        // the parts no frame up to the last one has moved stay as they are
        unsure(this.model.animations.get(animation).touched);
        boolean[] posed = skip == null ? new boolean[this.entityIds.length] : skip.clone();
        if (unturned && this.model.lookAt != null) {
            for (int part : this.model.lookAt.parts) {
                posed[part] = true;
            }
        }
        List<Object> parts = new ArrayList<>();
        for (int frame = lastFrame; frame >= 0; frame--) {
            DisplayAnimation.Frame played = frames[frame];
            for (int i = played.parts().length - 1; i >= 0; i--) {
                int part = played.parts()[i];
                if (!posed[part]) {
                    posed[part] = true;
                    parts.add(nms.dataPacket(this.entityIds[part], jumpValues(nms, animation, frame, i)));
                }
            }
        }
        return parts.isEmpty() && (unturned || skip != null) ? null : nms.bundle(parts);
    }

    /**
     * The packet that hands the parts of a loop back to it for a player an animation was played for alone: each part
     * glides from where that animation left it to the pose the loop gives it now, and gets there with the parts the
     * other players see when theirs are still on the way, or in {@code minimum} ticks. Each part takes the last frame
     * of the loop that moved it, in this round or at the end of the one before, so no part waits for its next frame.
     *
     * @param phase the tick of the loop it is at
     * @return null when the loop moves nothing
     */
    Object rejoinPacket(NmsBridge nms, int animation, int phase, int minimum) {
        return rejoinPacket(nms, animation, phase, minimum, false);
    }

    /**
     * @param unturned without the parts of the model's {@code look-at}, for a player they look at
     */
    Object rejoinPacket(NmsBridge nms, int animation, int phase, int minimum, boolean unturned) {
        return rejoinPacket(nms, animation, phase, minimum, unturned, null);
    }

    /**
     * @param skip the parts left out, null for none
     */
    Object rejoinPacket(NmsBridge nms, int animation, int phase, int minimum, boolean unturned,
                        boolean @org.jetbrains.annotations.Nullable [] skip) {
        return rejoinPacket(nms, animation, phase, minimum, unturned, skip, null);
    }

    /**
     * @param held for each part, the pose the clients hold it in now (null for one not known), null for none known: a
     *             part shown there and hidden where the loop has it now, or the other way round, is put there at once
     *             (gliding would shrink it or grow it, an object and its double with the glint seen together), and stays
     *             there until the next frame of the loop that moves it
     */
    Object rejoinPacket(NmsBridge nms, int animation, int phase, int minimum, boolean unturned,
                        boolean @org.jetbrains.annotations.Nullable [] skip, org.bukkit.util.Transformation @org.jetbrains.annotations.Nullable [] held) {
        DisplayAnimation loop = this.model.animations.get(animation);
        DisplayAnimation.Frame[] frames = loop.frames;
        // a part none of the frames reached stays where it was
        unsure(loop.touched);
        boolean[] posed = skip == null ? new boolean[this.entityIds.length] : skip.clone();
        if (unturned && this.model.lookAt != null) {
            for (int part : this.model.lookAt.parts) {
                posed[part] = true;
            }
        }
        List<Object> parts = new ArrayList<>();
        int last = -1;
        while (last + 1 < frames.length && frames[last + 1].at() <= phase) {
            last++;
        }
        // the frames of this round, latest first, then those of the end of the round before
        for (int k = 0; k < frames.length; k++) {
            int frame = last - k;
            int start;
            if (frame >= 0) {
                start = frames[frame].at();
            } else {
                frame += frames.length;
                start = frames[frame].at() - loop.duration;
            }
            DisplayAnimation.Frame played = frames[frame];
            int left = start + played.over() - phase;
            int ticks = Math.max(minimum, left);
            for (int i = played.parts().length - 1; i >= 0; i--) {
                int part = played.parts()[i];
                if (posed[part]) {
                    continue;
                }
                posed[part] = true;
                org.bukkit.util.Transformation target = played.targets()[i];
                List<?> values = target == null ? played.jumping()[i]
                        : nms.poseValues(target.getTranslation(), target.getLeftRotation(), target.getScale(), target.getRightRotation(), ticks);
                if (target != null && held != null && held[part] != null) {
                    // where the loop has it now: as far along its frame as the other clients draw it
                    org.bukkit.util.Transformation now = target;
                    boolean growing = false;
                    if (left > 0 && played.over() > 0) {
                        org.bukkit.util.Transformation from = poseBefore(frames, last, k, part, target);
                        if (from != null) {
                            now = DisplayModel.between(from, target, 1f - left / (float) played.over());
                            // a frame that grows it out of nothing, or shrinks it away, goes on doing so
                            growing = this.model.shows(part, from) != this.model.shows(part, target);
                        }
                    }
                    if (!growing && this.model.shows(part, held[part]) != this.model.shows(part, now)) {
                        values = nms.poseValues(now.getTranslation(), now.getLeftRotation(), now.getScale(), now.getRightRotation(), 0);
                    }
                }
                parts.add(nms.dataPacket(this.entityIds[part], sent(nms, part, values)));
            }
        }
        return parts.isEmpty() ? null : nms.bundle(parts);
    }

    /**
     * Where an animation that played to its end left the parts it moves: for each, the pose of the last frame that moved
     * it (the latest to start; of those starting together, the last in the file). Null for a part it does not move, or
     * whose pose the server could not split.
     */
    org.bukkit.util.Transformation[] endPoses(int animation) {
        DisplayAnimation.Frame[] frames = this.model.animations.get(animation).frames;
        org.bukkit.util.Transformation[] out = new org.bukkit.util.Transformation[this.entityIds.length];
        int[] at = new int[this.entityIds.length];
        java.util.Arrays.fill(at, Integer.MIN_VALUE);
        for (DisplayAnimation.Frame frame : frames) {
            for (int i = 0; i < frame.parts().length; i++) {
                int part = frame.parts()[i];
                if (frame.at() >= at[part]) {
                    at[part] = frame.at();
                    out[part] = frame.targets()[i];
                }
            }
        }
        return out;
    }

    /**
     * The rest of some parts, as poses the clients hold them in (see {@link #rejoinPacket}): those of {@code parts}, null
     * for the others.
     */
    org.bukkit.util.Transformation[] restPoses(int[] parts) {
        org.bukkit.util.Transformation[] out = new org.bukkit.util.Transformation[this.entityIds.length];
        for (int part : parts) {
            out[part] = this.model.elements.get(part).transformation();
        }
        return out;
    }

    /**
     * Notes that some client may hold the parts of some loops (bit i for the animation i) otherwise than their previous
     * frame left them: their next frames go whole.
     */
    void unsureLoops(long loops) {
        for (; loops != 0; loops &= loops - 1) {
            unsure(this.model.animations.get(Long.numberOfTrailingZeros(loops)).touched);
        }
    }

    /**
     * The packet that puts the parts of some loops (bit i for the animation i) at once where they have them at a tick, for
     * a client that holds them still ({@code loop-distance-freeze}), as a still picture that no frame follows: each part
     * at the pose of the last frame that moved it, in this round or at the end of the one before, as {@link #rejoinPacket}
     * finds it.
     *
     * @param skip the parts left out, null for none
     * @return null when nothing is left to send
     */
    Object loopPosePacket(NmsBridge nms, long loops, int tick, boolean unturned, boolean @org.jetbrains.annotations.Nullable [] skip) {
        return loopPosePacket(nms, loops, tick, unturned, skip, null, 0);
    }

    /**
     * The same for a client that gets the frames from then on: a part whose frame has more than {@code beyond} ticks to go
     * at that tick, or starts at it, is put as far along it as a client that got every frame draws it, and the rest of its
     * way is left to {@link #rejoinPacket} with a minimum of 0 at that tick (to the frame itself, for one starting then);
     * one whose frame ends sooner is put at its pose early, where the frame after it starts from.
     *
     * @param following receives the parts put along their frame, null for the still picture
     */
    Object loopPosePacket(NmsBridge nms, long loops, int tick, boolean unturned, boolean @org.jetbrains.annotations.Nullable [] skip,
                          boolean @org.jetbrains.annotations.Nullable [] following, int beyond) {
        List<Object> parts = new ArrayList<>();
        for (; loops != 0; loops &= loops - 1) {
            loopPoses(nms, Long.numberOfTrailingZeros(loops), tick, unturned, skip, following, beyond, parts);
        }
        return parts.isEmpty() ? null : nms.bundle(parts);
    }

    private void loopPoses(NmsBridge nms, int animation, int tick, boolean unturned, boolean @org.jetbrains.annotations.Nullable [] skip,
                           boolean @org.jetbrains.annotations.Nullable [] following, int beyond, List<Object> out) {
        DisplayAnimation loop = this.model.animations.get(animation);
        DisplayAnimation.Frame[] frames = loop.frames;
        int phase = tick % loop.duration;
        unsure(loop.touched);
        boolean[] posed = skip == null ? new boolean[this.entityIds.length] : skip.clone();
        if (unturned && this.model.lookAt != null) {
            for (int part : this.model.lookAt.parts) {
                posed[part] = true;
            }
        }
        int last = -1;
        while (last + 1 < frames.length && frames[last + 1].at() <= phase) {
            last++;
        }
        // the frames of this round, latest first, then those of the end of the round before
        for (int k = 0; k < frames.length; k++) {
            int frame = last - k;
            int start;
            if (frame >= 0) {
                start = frames[frame].at();
            } else {
                frame += frames.length;
                start = frames[frame].at() - loop.duration;
            }
            DisplayAnimation.Frame played = frames[frame];
            int left = start + played.over() - phase;
            for (int i = played.parts().length - 1; i >= 0; i--) {
                int part = played.parts()[i];
                if (posed[part]) {
                    continue;
                }
                posed[part] = true;
                List<?> values = null;
                org.bukkit.util.Transformation target = played.targets()[i];
                if (following != null && (left > beyond || left == played.over() && left > 0) && target != null) {
                    org.bukkit.util.Transformation from = poseBefore(frames, last, k, part, target);
                    if (from != null) {
                        // where the frame has it by then: the client glides on from there once sent the rest of it
                        org.bukkit.util.Transformation now = DisplayModel.between(from, target, 1f - left / (float) played.over());
                        values = nms.poseValues(now.getTranslation(), now.getLeftRotation(), now.getScale(), now.getRightRotation(), 0);
                        following[part] = true;
                    }
                }
                out.add(nms.dataPacket(this.entityIds[part], values == null ? jumpValues(nms, animation, frame, i) : sent(nms, part, values)));
            }
        }
    }

    /**
     * Where a part went from towards the frame of a loop counted {@code k} back from the last one started (see
     * {@link #loopPoses}): the pose of the frame before that moved it, in this round or at the end of the one before; the
     * pose it goes to when no other frame moves it. Null for a pose the server could not split.
     */
    @org.jetbrains.annotations.Nullable
    private org.bukkit.util.Transformation poseBefore(DisplayAnimation.Frame[] frames, int last, int k, int part, org.bukkit.util.Transformation target) {
        for (int b = k + 1; b < frames.length; b++) {
            int frame = last - b;
            if (frame < 0) {
                frame += frames.length;
            }
            int j = java.util.Arrays.binarySearch(frames[frame].parts(), part);
            if (j >= 0) {
                return frames[frame].targets()[j];
            }
        }
        return target;
    }

    /**
     * The values that start a part of a frame towards its pose: those of the frame as the block stands, without the fields no pose of the
     * part changes. These are left out once the values are sized and raised, which adds a missing scale or translation.
     *
     * @param i the place of the part in the frame
     */
    private List<?> wholeValues(NmsBridge nms, int animation, int frame, int i) {
        if (this.stance != null) {
            return this.stance.whole[animation][frame][i];
        }
        DisplayAnimation.Frame played = this.model.animations.get(animation).frames[frame];
        int part = played.parts()[i];
        return nms.varyingValues(sent(nms, part, played.moving()[i]), this.model.varying[part]);
    }

    /**
     * The values that put a part of a frame in its pose at once, as the block stands.
     */
    private List<?> jumpValues(NmsBridge nms, int animation, int frame, int i) {
        if (this.stance != null) {
            return this.stance.jump[animation][frame][i];
        }
        DisplayAnimation.Frame played = this.model.animations.get(animation).frames[frame];
        return sent(nms, played.parts()[i], played.jumping()[i]);
    }

    /**
     * How the block stands: what it is sent is the same for all those of its model that stand so (see {@link Stance}).
     */
    Stance.Way way() {
        List<Float> pitches = new ArrayList<>(this.model.pitches.length);
        for (float summoned : this.model.pitches) {
            float tipped = (float) pose(summoned)[4];
            pitches.add(this.model.lift > 0 || tipped == 0 ? tipped : 1f);
        }
        return new Stance.Way(this.fixedPose != null, scale(), pitches);
    }

    /**
     * A block of the same model placed, turned and sized as this one, that shares nothing that changes with it: for another thread to work
     * out what this one is sent.
     */
    PlacedDisplay twin(DisplayModel model) {
        PlacedDisplay twin = new PlacedDisplay(this.world, this.x, this.y, this.z, this.modelName, this.rotation);
        twin.baseX = this.baseX;
        twin.baseY = this.baseY;
        twin.baseZ = this.baseZ;
        twin.fixedPose = this.fixedPose;
        twin.shownFor = this.shownFor;
        System.arraycopy(this.shift, 0, twin.shift, 0, this.shift.length);
        twin.model = model;
        return twin;
    }

    /**
     * Whether an entity of the block is shown with its culling box: the block stands on its block, as placed.
     */
    boolean upright(DisplayModel.Element element) {
        return element.upright() != null && this.fixedPose == null && pose(element.pitch())[4] == 0;
    }

    /**
     * How much lower than the block an entity of it stands, in blocks of the world (0 for none): what its culling
     * box needs, when it has one.
     */
    double sink(int part) {
        DisplayModel.Element element = this.model.elements.get(part);
        return element.sink() > 0 && upright(element) ? element.sink() * scale() : 0;
    }

    /**
     * Synced values of an entity of the block, as its clients are sent them: multiplied by the size of the block,
     * raised by as much as the entity stands lower than the block, and lowered by as much as the carrier it rides
     * stands higher than the model ({@link DisplayModel#lift}); turned back as much as its entity is, for a part of a wheel or one that
     * hangs, from the point its entity stands at.
     */
    List<?> sent(NmsBridge nms, int part, List<?> values) {
        DisplayModel.Element element = this.model.elements.get(part);
        if (wheeled(part)) {
            values = nms.turnedValues(values, this.model.spin.setting(this.model.spin.late(part)));
        } else if (hangs(part)) {
            Spin spin = this.model.spin;
            values = spin.pivot == null ? values : nms.offsetValues(values, new org.joml.Vector3f(spin.pivot).negate());
            values = spin.axis == Spin.Axis.Z ? nms.turnedValues(values, spin.setting()) : values;
        }
        if (element.sink() > 0 && upright(element)) {
            values = nms.raisedValues(values, element.sink());
        }
        if (this.model.lift > 0 && this.model.carried(part)) {
            values = nms.offsetValues(values, lowered(part));
        }
        return scale() == 1 ? values : nms.scaledValues(values, (float) scale());
    }

    /**
     * For each entity riding the carrier, how its translation is moved so that it is drawn where it would be without
     * the lift of the carrier: down the model's vertical axis, in the entity's own axes (an entity summoned with
     * another pitch than the first one is turned otherwise). Null until needed.
     */
    private org.joml.Vector3f[] lowered;

    private org.joml.Vector3f lowered(int part) {
        if (this.lowered == null) {
            org.joml.Vector3f[] all = new org.joml.Vector3f[this.model.elements.size()];
            double carrierPitch = pose(this.model.elements.get(0).pitch())[4];
            for (int i = 0; i < all.length; i++) {
                if (!this.model.carried(i)) {
                    continue;
                }
                // the carrier turned as the first entity, this one as itself: the lift goes back along the carrier's
                // vertical axis seen from this entity
                double delta = carrierPitch - pose(this.model.elements.get(i).pitch())[4];
                org.joml.Vector3f down = new org.joml.Vector3f(0, -this.model.lift, 0);
                if (Math.abs(delta) > 1.0E-6) {
                    new org.joml.Quaternionf().rotationX((float) Math.toRadians(delta)).transform(down);
                }
                all[i] = down;
            }
            this.lowered = all;
        }
        return this.lowered[part];
    }

    /**
     * Position (x, y, z) then rotation (yaw, pitch) of the display entities, as the block's rotation gives them to
     * real entities. The pitch only holds for an entity summoned without one.
     */
    double[] pose(float summonedPitch) {
        double[] placed = placedPose(summonedPitch);
        if (!isShifted()) {
            return placed;
        }
        return new double[]{placed[0] + this.shift[0], placed[1] + this.shift[1], placed[2] + this.shift[2],
                Location.normalizeYaw((float) (placed[3] + this.shift[3])), Location.normalizePitch((float) (placed[4] + this.shift[4]))};
    }

    /**
     * The box of the world that holds what the block draws, at rest and all along its animations: its smallest corner, then its largest.
     * Null when it cannot be known (see {@link DisplayModel#filled()}).
     */
    double @org.jetbrains.annotations.Nullable [] filled() {
        float[] box = this.model.filled();
        if (box == null) {
            return null;
        }
        double[] pose = pose(this.model.elements.get(0).pitch());
        org.joml.Quaterniond turned = orientation(pose[3], pose[4]);
        double scale = scale();
        double[] filled = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        org.joml.Vector3d corner = new org.joml.Vector3d();
        for (int i = 0; i < 8; i++) {
            turned.transform(corner.set((i & 1) == 0 ? box[0] : box[3], (i & 2) == 0 ? box[1] : box[4], (i & 4) == 0 ? box[2] : box[5]).mul(scale));
            corner.add(pose[0], pose[1], pose[2]);
            filled[0] = Math.min(filled[0], corner.x);
            filled[1] = Math.min(filled[1], corner.y);
            filled[2] = Math.min(filled[2], corner.z);
            filled[3] = Math.max(filled[3], corner.x);
            filled[4] = Math.max(filled[4], corner.y);
            filled[5] = Math.max(filled[5], corner.z);
        }
        return filled;
    }

    /**
     * How an entity turned by a yaw and a pitch (degrees) is oriented: the yaw about the vertical axis, then the
     * pitch about the entity's own X axis.
     */
    static org.joml.Quaterniond orientation(double yaw, double pitch) {
        return new org.joml.Quaterniond().rotationYXZ(-Math.toRadians(yaw), Math.toRadians(pitch), 0);
    }

    /**
     * The point the block turns around when an operator turns it: the middle of what it draws.
     */
    org.joml.Vector3d pivot(float summonedPitch) {
        double[] pose = pose(summonedPitch);
        org.joml.Vector3d middle = this.model.centre().mul(scale());
        orientation(pose[3], pose[4]).transform(middle);
        return middle.add(pose[0], pose[1], pose[2]);
    }

    /**
     * How far along a line of sight the box around what the block draws is entered, in blocks, or -1 when the line
     * misses it (what lies behind the starting point does not count).
     *
     * @param from      where the line starts, in the world
     * @param direction its direction, of length 1
     */
    double reach(org.joml.Vector3d from, org.joml.Vector3d direction) {
        double[] pose = pose(this.model.elements.get(0).pitch());
        org.joml.Quaterniond back = orientation(pose[3], pose[4]).invert();
        double size = scale();
        // in the model's own axes, at size 1: a point of the line is start + t × step, t in blocks of the world
        org.joml.Vector3d start = back.transform(new org.joml.Vector3d(from).sub(pose[0], pose[1], pose[2])).div(size);
        org.joml.Vector3d step = back.transform(new org.joml.Vector3d(direction)).div(size);
        float[] box = this.model.bounds();
        double near = 0;
        double far = Double.MAX_VALUE;
        for (int axis = 0; axis < 3; axis++) {
            double s = start.get(axis);
            double d = step.get(axis);
            if (Math.abs(d) < 1.0E-12) {
                if (s < box[axis] || s > box[axis + 3]) {
                    return -1;
                }
                continue;
            }
            double first = (box[axis] - s) / d;
            double second = (box[axis + 3] - s) / d;
            near = Math.max(near, Math.min(first, second));
            far = Math.min(far, Math.max(first, second));
            if (near > far) {
                return -1;
            }
        }
        return near;
    }

    /**
     * How far along a line of sight the first part of the block is entered, in blocks: what each part really draws at
     * rest, not the box around them all (a line passing between the legs of a statue meets nothing). -1 when the line
     * meets no part before a distance.
     *
     * @param from      where the line starts, in the world
     * @param direction its direction, of length 1
     * @param within    the distance beyond which nothing counts
     */
    double hit(org.joml.Vector3d from, org.joml.Vector3d direction, double within) {
        double[] pose = pose(this.model.elements.get(0).pitch());
        org.joml.Quaterniond back = orientation(pose[3], pose[4]).invert();
        double size = scale();
        // in the model's own axes, at size 1: a point of the line is start + t × step, t in blocks of the world
        org.joml.Vector3d start = back.transform(new org.joml.Vector3d(from).sub(pose[0], pose[1], pose[2])).div(size);
        org.joml.Vector3d step = back.transform(new org.joml.Vector3d(direction)).div(size);
        // the box around everything it draws first: most lines miss it
        double box = DisplayModel.enters(start, step, this.model.bounds());
        if (box < 0 || box >= within) {
            return -1;
        }
        return this.model.hit(start, step, within);
    }

    /**
     * Whether the block has a click box: its file's, or one an administrator drew, unless he took them away.
     */
    boolean clickable() {
        if (this.settings != null && this.settings.noClickBox) {
            return false;
        }
        return this.settings != null && this.settings.clickBox != null || this.model != null && this.model.clickable;
    }

    boolean isShifted() {
        for (int i = 0; i < 5; i++) {
            if (Math.abs(this.shift[i]) > 1.0E-6) {
                return true;
            }
        }
        return Math.abs(this.shift[5] - 1) > 1.0E-6;
    }

    /**
     * The factor the size of the block was multiplied by: 1 for a block that kept its size.
     */
    double scale() {
        return this.shift[5];
    }

    // ---------- What an administrator set on this block alone ----------

    /**
     * What an administrator set on this block, on top of its file: null for a block that follows its file.
     */
    @org.jetbrains.annotations.Nullable
    BlockSettings settings;

    /**
     * How far, in blocks, players are sent the block: what an administrator set on it, else what its file says (0 for
     * the distance the world tracks display entities at).
     */
    int viewDistance() {
        return this.settings != null && this.settings.viewDistance >= 0 ? this.settings.viewDistance : this.model.viewDistance;
    }

    /**
     * How many blocks above it players are still sent it, -1 for no limit. A distance set on the block counts upwards
     * and downwards too.
     */
    int viewAbove() {
        return this.settings != null && this.settings.viewDistance > 0 ? this.settings.viewDistance : this.model.viewAbove;
    }

    int viewBelow() {
        return this.settings != null && this.settings.viewDistance > 0 ? this.settings.viewDistance : this.model.viewBelow;
    }

    /**
     * Whether the loops of its file play on this block.
     */
    boolean loops() {
        return this.model.loops && (this.settings == null || this.settings.loops);
    }

    /**
     * Whether the model stands upright as it was summoned, neither tipped by an operator nor hung on a wall.
     */
    boolean standsUpright() {
        return Math.abs(pose(this.model.elements.get(0).pitch())[4] - this.model.elements.get(0).pitch()) < 1.0E-6;
    }

    /**
     * The point of the model a change of size keeps in place, in the model's own axes at its file's size: the middle
     * of its floor for a model standing upright (it grows from where it stands, neither sinking into the ground nor
     * floating), else the middle of what it draws.
     */
    org.joml.Vector3d sizeAnchor() {
        org.joml.Vector3d centre = this.model.centre();
        return standsUpright() ? new org.joml.Vector3d(centre.x, 0, centre.z) : centre;
    }

    /**
     * Where, in the world, a point of the model (in its own axes at its file's size) stands now.
     */
    org.joml.Vector3d worldPoint(org.joml.Vector3d local) {
        double[] pose = pose(this.model.elements.get(0).pitch());
        org.joml.Vector3d point = new org.joml.Vector3d(local).mul(scale());
        orientation(pose[3], pose[4]).transform(point);
        return point.add(pose[0], pose[1], pose[2]);
    }

    /**
     * The shift that gives the block another size, keeping its {@link #sizeAnchor()} where it stands.
     */
    double[] shiftForSize(double size) {
        float pitch = this.model.elements.get(0).pitch();
        org.joml.Vector3d anchor = sizeAnchor();
        org.joml.Vector3d fixed = worldPoint(anchor);
        double[] base = placedPose(pitch);
        double[] pose = pose(pitch);
        org.joml.Vector3d moved = orientation(pose[3], pose[4]).transform(new org.joml.Vector3d(anchor).mul(size));
        return new double[]{fixed.x - moved.x - base[0], fixed.y - moved.y - base[1], fixed.z - moved.z - base[2], this.shift[3], this.shift[4], size};
    }

    /**
     * Puts the shift of the hitbox entities back to none.
     */
    void resetHitboxShift() {
        java.util.Arrays.fill(this.hitboxShift, 0);
        this.hitboxShift[5] = 1;
    }

    /**
     * Moves the block, and forgets the packets built for where it was.
     */
    void shift(double x, double y, double z, double yaw, double pitch) {
        shift(x, y, z, yaw, pitch, this.shift[5]);
    }

    void shift(double x, double y, double z, double yaw, double pitch, double scale) {
        boolean resized = Math.abs(scale - this.shift[5]) > 1.0E-9;
        this.shift[0] = x;
        this.shift[1] = y;
        this.shift[2] = z;
        this.shift[3] = yaw;
        this.shift[4] = pitch;
        this.shift[5] = scale;
        this.stance = this.model == null ? null : this.model.stance(way());
        this.spawnPacket = null;
        this.wheelPackets = null;
        this.lookCentre = null;
        this.lookBack = null;
        this.lowered = null;
        if (this.rootPackets != null) {
            // the carrier goes to other places
            java.util.Arrays.fill(this.rootPackets, null);
            java.util.Arrays.fill(this.rootGlidePackets, null);
        }
        if ((resized || this.model != null && (this.model.sinks || this.model.lift > 0)) && this.framePackets != null) {
            // the poses of the frames were multiplied by the old size, raised for a block standing upright, or lowered in
            // the carrier for the way the block was turned
            java.util.Arrays.fill(this.framePackets, null);
            java.util.Arrays.fill(this.unturnedFramePackets, null);
            java.util.Arrays.fill(this.deltaPackets, null);
            java.util.Arrays.fill(this.unturnedDeltaPackets, null);
            java.util.Arrays.fill(this.restPackets, null);
            // the clients hold the poses of the old size, and are sent the parts at rest at the new one
            unsureAll();
        }
    }

    // ---------- Parts turned towards a player (look-at) ----------

    /**
     * Where the pivot of the model's {@code look-at} stands in the world: x, y, z.
     */
    double[] lookCentre() {
        if (this.lookCentre == null) {
            LookAt lookAt = this.model.lookAt;
            double[] pose = pose(this.model.elements.get(lookAt.parts[0]).pitch());
            org.joml.Quaterniond orientation = orientation(pose[3], pose[4]);
            // the entity of a lowered part stands lower, its translation raised as much: they cancel out
            org.joml.Vector3d pivot = orientation.transform(new org.joml.Vector3d(lookAt.pivot.x, lookAt.pivot.y, lookAt.pivot.z).mul(scale()));
            this.lookCentre = new double[]{pose[0] + pivot.x, pose[1] + pivot.y, pose[2] + pivot.z};
            this.lookBack = orientation.invert();
        }
        return this.lookCentre;
    }

    /**
     * Where the pivot of the model's {@code look-at} stands in the world at a tick, x, y, z: moved with the whole model
     * when its parts ride the carrier, by where the frames everyone sees have taken it.
     *
     * @param out receives the position
     */
    double[] lookCentre(int tick, long skipLoops, double[] out) {
        double[] centre = lookCentre();
        out[0] = centre[0];
        out[1] = centre[1];
        out[2] = centre[2];
        if (this.model.carried(this.model.lookAt.parts[0])) {
            org.joml.Vector3f offset = rootTarget(tick, skipLoops);
            if (offset != null) {
                // the lift of the carrier is not a move of the model: its parts are lowered as much in it
                double[] moved = carrierAt(offset);
                double[] still = carrierAt(null);
                out[0] += moved[0] - still[0];
                out[1] += moved[1] - still[1];
                out[2] += moved[2] - still[2];
            }
        }
        return out;
    }

    /**
     * The rotation that takes a direction of the world into the model, as its entities are turned.
     */
    org.joml.Quaterniond lookBack() {
        lookCentre();
        return this.lookBack;
    }

    // ---------- The whole model moved at once (root frames) ----------

    /**
     * Where the frames everyone sees have taken the whole model at a tick, in the model's axes (blocks at its scale),
     * or null when none moved it: the last frame doing so of an animation everyone sees that plays (a click), else of a
     * loop (by its tick), else of an animation played since the block was last at rest (by its last frame played);
     * later animations of the file first among the same, as the parts are caught up.
     */
    org.joml.Vector3f rootTarget(int tick) {
        return rootTarget(tick, 0L);
    }

    /**
     * @param skipLoops the loops (bit i for the animation i) left out: those not played for a player
     */
    org.joml.Vector3f rootTarget(int tick, long skipLoops) {
        org.joml.Vector3f target = null;
        int best = 0;
        List<DisplayAnimation> animations = this.model.animations;
        for (int a = 0; a < animations.size(); a++) {
            DisplayAnimation animation = animations.get(a);
            boolean loop = animation.trigger == DisplayAnimation.Trigger.LOOP;
            if (!animation.rooted || loop && (!loops() || a < 64 && (skipLoops & 1L << a) != 0)) {
                // an administrator may have stopped the loops of this block, or this one is not played for him
                continue;
            }
            org.joml.Vector3f after = loop ? animation.rootAfter(tick, -1) : animation.rootAfter(-1, this.lastFrame[a]);
            // a click playing goes before the loops, a loop before what ended
            int rank = loop ? 2 : a < this.startedAt.length && this.startedAt[a] >= 0 && this.startedAt[a] <= tick ? 3 : 1;
            if (rank == 1 && this.model.atRest(skipLoops) && (skipLoops & this.model.rootedLoops) != 0) {
                // back at rest since, where a loop he is not sent would have taken it
                continue;
            }
            if (after != null && rank >= best) {
                target = after;
                best = rank;
            }
        }
        return target;
    }

    /**
     * Whether an animation everyone sees that moves the whole model plays, other than the loops (a click, a command
     * played for all): the loops send none of their frames moving it until it ends, then it glides back to them.
     */
    boolean rootBusy(int tick) {
        List<DisplayAnimation> animations = this.model.animations;
        for (int a = 0; a < animations.size() && a < this.startedAt.length; a++) {
            DisplayAnimation animation = animations.get(a);
            if (animation.rooted && animation.trigger != DisplayAnimation.Trigger.LOOP && this.startedAt[a] >= 0 && this.startedAt[a] <= tick) {
                return true;
            }
        }
        return false;
    }

    /**
     * Where the carrier stands in the world for the whole model moved by an offset (null for none): the offset turned
     * and sized as the model is, the carrier raised along the model's vertical axis by its {@link DisplayModel#lift}.
     */
    double[] carrierAt(org.joml.Vector3f offset) {
        double[] pose = pose(this.model.elements.get(0).pitch());
        float lift = this.model.lift;
        if (offset == null && lift == 0) {
            return pose;
        }
        org.joml.Vector3d moved = offset == null ? new org.joml.Vector3d(0, lift, 0) : new org.joml.Vector3d(offset.x, offset.y + (double) lift, offset.z);
        orientation(pose[3], pose[4]).transform(moved.mul(scale()));
        return new double[]{pose[0] + moved.x, pose[1] + moved.y, pose[2] + moved.z, pose[3], pose[4]};
    }

    /**
     * Where a point of the model (in its axes at its scale, blocks from where the block stands) is in the world: turned,
     * moved and sized as the block is, with the whole model when its root frames have moved it ({@code root}, null for
     * not).
     */
    double[] modelPoint(org.joml.Vector3f local, org.joml.Vector3f root) {
        double[] pose = pose(this.model.elements.get(0).pitch());
        org.joml.Vector3d point = new org.joml.Vector3d(local.x, local.y, local.z);
        if (root != null && this.model.hasCarrier()) {
            point.add(root.x, root.y, root.z);
        }
        orientation(pose[3], pose[4]).transform(point.mul(scale()));
        return new double[]{pose[0] + point.x, pose[1] + point.y, pose[2] + point.z};
    }

    /**
     * How far particles spread each way in the world for a spread in the model's axes: turned as the block is (a
     * spread along the world's axes, so the box around it) and sized.
     */
    double[] modelSpread(org.joml.Vector3f local) {
        double[] pose = pose(this.model.elements.get(0).pitch());
        org.joml.Quaterniond turn = orientation(pose[3], pose[4]);
        double[] out = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            org.joml.Vector3d along = new org.joml.Vector3d(axis == 0 ? local.x : 0, axis == 1 ? local.y : 0, axis == 2 ? local.z : 0);
            turn.transform(along);
            out[0] += Math.abs(along.x);
            out[1] += Math.abs(along.y);
            out[2] += Math.abs(along.z);
        }
        double size = scale();
        out[0] *= size;
        out[1] *= size;
        out[2] *= size;
        return out;
    }

    /**
     * Where the carrier stands for the whole model moved by an offset, as its small moves count it.
     */
    long[] carrierUnits(org.joml.Vector3f offset) {
        double[] at = carrierAt(offset);
        return new long[]{Math.round(at[0] * NmsBridge.STEP), Math.round(at[1] * NmsBridge.STEP), Math.round(at[2] * NmsBridge.STEP)};
    }

    /**
     * The packet that sends the carrier where a frame moving the whole model aims it, over the glide of the frame (put first
     * when the client does not have it): a small move from where the client counts them, or its whole place when it is too far.
     *
     * @param from where the client counts the small moves of the carrier from
     */
    Object rootFramePacket(NmsBridge nms, int animation, int frame, boolean withGlide, long[] from) {
        int frames = this.model.animations.get(animation).frames.length;
        Object[][] all = withGlide ? this.rootGlidePackets : this.rootPackets;
        long[][][] froms = withGlide ? this.rootGlideFroms : this.rootFroms;
        if (all[animation] == null) {
            all[animation] = new Object[frames];
            froms[animation] = new long[frames][];
        }
        if (all[animation][frame] != null && java.util.Arrays.equals(froms[animation][frame], from)) {
            return all[animation][frame];
        }
        DisplayAnimation.Frame played = this.model.animations.get(animation).frames[frame];
        long[] to = carrierUnits(played.aim());
        Object move = from == null ? null : nms.stepPacket(this.carrierId, to[0] - from[0], to[1] - from[1], to[2] - from[2]);
        if (move == null) {
            double[] at = carrierAt(played.aim());
            move = nms.placePacket(this.carrierId, at[0], at[1], at[2], (float) at[3], (float) at[4]);
        }
        Object packet = withGlide ? nms.bundle(List.of(nms.dataPacket(this.carrierId, nms.teleportDurationValues(played.glide())), move)) : move;
        all[animation][frame] = packet;
        froms[animation][frame] = from;
        return packet;
    }

    /**
     * Where a client counts the small moves of the carrier from once it was sent {@link #rootFramePacket}.
     */
    long[] rootFrameFrom(int animation, int frame) {
        return carrierUnits(this.model.animations.get(animation).frames[frame].aim());
    }

    /**
     * The packet that takes the carrier somewhere over some ticks, for a client that has a given glide, and gives it
     * another one after (the one the others have), when needed. The client counts its small moves from there.
     *
     * @param holds   the glide the client has, -1 when it is not known
     * @param restore the glide it is given after, -1 for none
     */
    Object carrierMove(NmsBridge nms, org.joml.Vector3f offset, int ticks, int holds, int restore) {
        List<Object> packets = new ArrayList<>(3);
        if (holds != ticks) {
            packets.add(nms.dataPacket(this.carrierId, nms.teleportDurationValues(ticks)));
        }
        double[] at = carrierAt(offset);
        packets.add(nms.placePacket(this.carrierId, at[0], at[1], at[2], (float) at[3], (float) at[4]));
        if (restore >= 0 && restore != ticks) {
            packets.add(nms.dataPacket(this.carrierId, nms.teleportDurationValues(restore)));
        }
        return nms.bundle(packets);
    }

    private Object passengersPacket(NmsBridge nms) {
        if (this.passengersPacket == null) {
            int count = 0;
            for (int i = 0; i < this.entityIds.length; i++) {
                if (this.model.carried(i)) {
                    count++;
                }
            }
            int[] riders = new int[count];
            for (int i = 0, n = 0; i < this.entityIds.length; i++) {
                if (this.model.carried(i)) {
                    riders[n++] = this.entityIds[i];
                }
            }
            this.passengersPacket = nms.passengersPacket(this.carrierId, riders);
        }
        return this.passengersPacket;
    }

    /**
     * The packet that gives the parts of a {@code flash} their item, or takes it from them, for its time or once it is over.
     *
     * @param moving what sends them, and all they move with, the rest of their way from this instant: null when they are still.
     *               A client that is sent an item halfway through a glide would else carry on from further along
     */
    Object flashPacket(NmsBridge nms, DisplayAnimation.Flash flash, boolean back, @org.jetbrains.annotations.Nullable Object moving) {
        List<Object> parts = new ArrayList<>(flash.parts().length + 1);
        if (moving != null) {
            parts.add(moving);
        }
        for (int i = 0; i < flash.parts().length; i++) {
            parts.add(nms.dataPacket(this.entityIds[flash.parts()[i]], back ? flash.back()[i] : flash.there()[i]));
        }
        return nms.bundle(parts);
    }

    /**
     * The packet that turns the parts of the model's {@code look-at} by a yaw and a pitch from their rest, over the
     * given ticks.
     */
    Object turnPacket(NmsBridge nms, float yaw, float pitch, int ticks) {
        return turnPacket(nms, yaw, pitch, ticks, -1, 0L);
    }

    /**
     * The packet that turns the parts of the model's {@code look-at} by a yaw and a pitch: from their rest, or, when
     * frames keep moving them for the players they look at (the loops with {@code loop: true}, the animations with
     * {@code look-at: true}), from where those frames have them at a tick (see {@link #publicPoses}), reaching it with
     * them when a frame is on its way.
     *
     * @param tick      the tick, -1 for the rest pose
     * @param skipLoops the loops (bit i for the animation i) this player is not sent
     */
    Object turnPacket(NmsBridge nms, float yaw, float pitch, int ticks, int tick, long skipLoops) {
        return turnPacket(nms, yaw, pitch, ticks, tick < 0 ? null : lookPoses(tick, ticks, skipLoops));
    }

    /**
     * Where the parts of the model's {@code look-at} are, unturned, for a player they look at who gets the frames
     * everyone sees: where the frames that keep them looking have them (see {@link #publicPoses}), null for their rest
     * when no frame does.
     *
     * @param skipLoops the loops (bit i for the animation i) this player is not sent
     */
    @org.jetbrains.annotations.Nullable
    PublicPoses lookPoses(int tick, int minimum, long skipLoops) {
        // the loops that move the parts without keeping them turned are not sent for them to a player they look at
        return this.model.turnsFromFrames ? publicPoses(this.model.lookAt.parts, tick, minimum, skipLoops | this.model.unlookedLoops) : null;
    }

    /**
     * Whether two sets of poses of the parts of the model's {@code look-at} put each of them at the same place (null
     * for their rest), to a hundred-thousandth.
     */
    boolean samePlace(@org.jetbrains.annotations.Nullable PublicPoses a, @org.jetbrains.annotations.Nullable PublicPoses b) {
        int[] parts = this.model.lookAt.parts;
        for (int p = 0; p < parts.length; p++) {
            if (a != null && a.targets()[p] == null && a.jumps()[p] != null || b != null && b.targets()[p] == null && b.jumps()[p] != null) {
                // a pose the server could not split
                return false;
            }
            org.bukkit.util.Transformation rest = this.model.elements.get(parts[p]).transformation();
            org.bukkit.util.Transformation x = a == null || a.targets()[p] == null ? rest : a.targets()[p];
            org.bukkit.util.Transformation y = b == null || b.targets()[p] == null ? rest : b.targets()[p];
            if (x != y && !(close(x.getTranslation(), y.getTranslation()) && close(x.getScale(), y.getScale())
                    && close(x.getLeftRotation(), y.getLeftRotation()) && close(x.getRightRotation(), y.getRightRotation()))) {
                return false;
            }
        }
        return true;
    }

    private static boolean close(org.joml.Vector3fc a, org.joml.Vector3fc b) {
        return Math.abs(a.x() - b.x()) < 1.0E-5f && Math.abs(a.y() - b.y()) < 1.0E-5f && Math.abs(a.z() - b.z()) < 1.0E-5f;
    }

    private static boolean close(org.joml.Quaternionfc a, org.joml.Quaternionfc b) {
        return Math.abs(a.x() - b.x()) < 1.0E-5f && Math.abs(a.y() - b.y()) < 1.0E-5f && Math.abs(a.z() - b.z()) < 1.0E-5f
                && Math.abs(a.w() - b.w()) < 1.0E-5f;
    }

    /**
     * The packet that turns the parts of the model's {@code look-at} by a yaw and a pitch from given poses.
     *
     * @param from for each part of the {@code look-at}, the pose it is turned from (null for its rest) and the ticks it
     *             takes to get there; null for their rest, in {@code ticks}
     */
    Object turnPacket(NmsBridge nms, float yaw, float pitch, int ticks, @org.jetbrains.annotations.Nullable PublicPoses from) {
        return turnPacket(nms, yaw, pitch, ticks, from, false);
    }

    /**
     * @param quick whether the parts face the new direction in {@code ticks} (a turn towards a player who moved), even
     *              those a frame takes more than twice as long to get to its pose (a slow tilt of the head): these are
     *              sent where their frame has them by then, turned, and the rest of their way once there (see
     *              {@link #lasting} and {@link #followPacket}); else each gets to its pose turned with its frame
     */
    Object turnPacket(NmsBridge nms, float yaw, float pitch, int ticks, @org.jetbrains.annotations.Nullable PublicPoses from, boolean quick) {
        LookAt lookAt = this.model.lookAt;
        org.joml.Quaternionf turn = lookAt.turn(yaw, pitch);
        org.bukkit.util.Transformation[] bases = new org.bukkit.util.Transformation[lookAt.parts.length];
        int[] durations = new int[bases.length];
        for (int p = 0; p < bases.length; p++) {
            org.bukkit.util.Transformation rest = this.model.elements.get(lookAt.parts[p]).transformation();
            org.bukkit.util.Transformation base = from == null ? null : from.targets()[p];
            int duration = from == null ? ticks : from.ticks()[p];
            if (base == null) {
                // its rest, or a pose the server could not split: turned from its rest
                base = rest;
            } else if (quick && duration > 2 * ticks && from.spans()[p] > 0) {
                // its frame gets there well after the turn: where the frame has it once the turn is done
                float done = 1f - (duration - ticks) / (float) from.spans()[p];
                base = DisplayModel.between(from.froms()[p] == null ? rest : from.froms()[p], base, Math.max(0f, Math.min(1f, done)));
                duration = ticks;
            }
            bases[p] = base;
            durations[p] = duration;
        }
        // around the neck where the head has it, which is not where it is at rest while a frame moves the body under it
        org.joml.Vector3f neck = lookAt.neck(bases[lookAt.head]);
        List<Object> parts = new ArrayList<>(bases.length);
        for (int p = 0; p < bases.length; p++) {
            int part = lookAt.parts[p];
            parts.add(nms.dataPacket(this.entityIds[part], lookValues(nms, part, LookAt.turned(bases[p], turn, neck), durations[p])));
        }
        return nms.bundle(parts);
    }

    /**
     * The synced values that take a part of the model's {@code look-at} to a pose over some ticks, with only the fields
     * some pose of it changes: made so at once when nothing changes them on their way to the client (the block keeps
     * its size, the part is neither lowered for its culling box nor lowered on a lifted carrier), the usual case.
     */
    private List<?> lookValues(NmsBridge nms, int part, org.bukkit.util.Transformation pose, int ticks) {
        int varying = this.model.varying[part];
        DisplayModel.Element element = this.model.elements.get(part);
        if (scale() == 1 && !(element.sink() > 0 && upright(element)) && !(this.model.lift > 0 && this.model.carried(part))) {
            return nms.poseValues(pose.getTranslation(), pose.getLeftRotation(), pose.getScale(), pose.getRightRotation(), ticks, varying);
        }
        List<?> values = nms.poseValues(pose.getTranslation(), pose.getLeftRotation(), pose.getScale(), pose.getRightRotation(), ticks);
        return nms.varyingValues(sent(nms, part, values), varying);
    }

    /**
     * How many times a hit rocked the block: a rock left halfway by a newer hit sends nothing more.
     */
    int rocks;

    /**
     * Whether a hit may rock the model: at rest for everyone, nothing else moving its parts meanwhile (an animation,
     * a loop, a spin, a {@code look-at}, a carrier, an operator moving it, a play for one player).
     */
    boolean rockable() {
        if (this.model == null || this.entityIds == null || this.shownFor != null || this.gliding
                || this.model.lookAt != null || this.carrierId >= 0 || loops() || spins() || !this.privateFor.isEmpty()) {
            return false;
        }
        if (this.startedAt != null) {
            for (int started : this.startedAt) {
                if (started >= 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * The model turned by a rotation of the world around a point of the world, each part getting there in some ticks;
     * its rest pose for a null {@code turn}. Each part is turned in its own axes (a part summoned with another pitch
     * is turned otherwise), around the point as it stands for that part at the block's size.
     */
    Object rockPacket(NmsBridge nms, @org.jetbrains.annotations.Nullable org.joml.Quaterniond turn, org.joml.Vector3d pivot, int ticks) {
        unsureAll();
        List<Object> parts = new ArrayList<>(this.model.elements.size());
        double size = scale();
        for (int part = 0; part < this.model.elements.size(); part++) {
            DisplayModel.Element element = this.model.elements.get(part);
            org.bukkit.util.Transformation rest = element.transformation();
            org.bukkit.util.Transformation pose = rest;
            if (turn != null) {
                double[] at = pose(element.pitch());
                org.joml.Quaterniond back = orientation(at[3], at[4]).conjugate();
                org.joml.Quaterniond local = new org.joml.Quaterniond(back).mul(turn).mul(orientation(at[3], at[4]));
                org.joml.Vector3d centre = back.transform(new org.joml.Vector3d(pivot).sub(at[0], at[1], at[2])).div(size);
                org.joml.Vector3f c = new org.joml.Vector3f((float) centre.x, (float) centre.y, (float) centre.z);
                org.joml.Quaternionf q = new org.joml.Quaternionf((float) local.x, (float) local.y, (float) local.z, (float) local.w);
                org.joml.Vector3f translation = new org.joml.Vector3f(rest.getTranslation()).sub(c).rotate(q).add(c);
                pose = new org.bukkit.util.Transformation(translation, new org.joml.Quaternionf(q).mul(rest.getLeftRotation()),
                        new org.joml.Vector3f(rest.getScale()), new org.joml.Quaternionf(rest.getRightRotation()));
            }
            parts.add(nms.dataPacket(this.entityIds[part], rockValues(nms, part, pose, ticks)));
        }
        return nms.bundle(parts);
    }

    /**
     * The synced values that take a part to a rocked pose: its translation and first rotation only, as its clients are
     * sent them (see {@link #sent}).
     */
    private List<?> rockValues(NmsBridge nms, int part, org.bukkit.util.Transformation pose, int ticks) {
        int varying = DisplayModel.TRANSLATION | DisplayModel.LEFT_ROTATION;
        DisplayModel.Element element = this.model.elements.get(part);
        if (scale() == 1 && !(element.sink() > 0 && upright(element)) && !(this.model.lift > 0 && this.model.carried(part))) {
            return nms.poseValues(pose.getTranslation(), pose.getLeftRotation(), pose.getScale(), pose.getRightRotation(), ticks, varying);
        }
        List<?> values = nms.poseValues(pose.getTranslation(), pose.getLeftRotation(), pose.getScale(), pose.getRightRotation(), ticks);
        return nms.varyingValues(sent(nms, part, values), varying);
    }

    /**
     * Whether a quick turn of some ticks leaves a part of the model's {@code look-at} short of the pose of its frame (see
     * {@link #turnPacket(NmsBridge, float, float, int, PublicPoses, boolean)}): the frame takes more than twice as long.
     */
    boolean lasting(@org.jetbrains.annotations.Nullable PublicPoses from, int ticks) {
        for (int p = 0; from != null && p < from.targets().length; p++) {
            if (from.targets()[p] != null && from.ticks()[p] > 2 * ticks && from.spans()[p] > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * The packet that sends the parts of the model's {@code look-at} still on their way to the pose of a frame there,
     * turned by a yaw and a pitch, over the rest of the frame's time: what follows a quick turn. Null when none is.
     *
     * @param from   where the frames have the parts, worked out with a {@code minimum} of 0
     * @param beyond the parts whose frame gets there in this many ticks or less are left as they are: the quick turn
     *               took them there with their frame
     */
    @org.jetbrains.annotations.Nullable
    Object followPacket(NmsBridge nms, float yaw, float pitch, PublicPoses from, int beyond) {
        LookAt lookAt = this.model.lookAt;
        org.joml.Quaternionf turn = null;
        org.joml.Vector3f neck = lookAt.neck(from.targets()[lookAt.head]);
        List<Object> parts = null;
        for (int p = 0; p < lookAt.parts.length; p++) {
            org.bukkit.util.Transformation target = from.targets()[p];
            if (target == null || from.ticks()[p] <= beyond) {
                continue;
            }
            if (turn == null) {
                turn = lookAt.turn(yaw, pitch);
                parts = new ArrayList<>(lookAt.parts.length);
            }
            int part = lookAt.parts[p];
            org.bukkit.util.Transformation pose = LookAt.turned(target, turn, neck);
            parts.add(nms.dataPacket(this.entityIds[part], lookValues(nms, part, pose, from.ticks()[p])));
        }
        return parts == null ? null : nms.bundle(parts);
    }

    /**
     * The packet that sends the parts of the model's {@code look-at} a frame moves, turned by a yaw and a pitch around
     * the neck, over the frame's time: what a player they look at gets of a frame of an animation that keeps them
     * looking at him (a loop with {@code loop: true}, one with {@code look-at: true}). Null when the frame moves none of
     * them.
     */
    Object turnedFramePacket(NmsBridge nms, int animation, int frame, float yaw, float pitch) {
        return turnedFramePacket(nms, animation, frame, yaw, pitch, null);
    }

    /**
     * @param skip the parts left out (see {@link #busyParts}), null for none
     */
    Object turnedFramePacket(NmsBridge nms, int animation, int frame, float yaw, float pitch, boolean @org.jetbrains.annotations.Nullable [] skip) {
        LookAt lookAt = this.model.lookAt;
        DisplayAnimation.Frame played = this.model.animations.get(animation).frames[frame];
        org.joml.Quaternionf turn = null;
        List<Object> parts = null;
        for (int i = 0; i < played.parts().length; i++) {
            int part = played.parts()[i];
            org.bukkit.util.Transformation target = played.targets()[i];
            if (!lookAt.turns(part) || target == null || this.model.varying[part] == 0 || skip != null && skip[part]) {
                continue;
            }
            if (turn == null) {
                turn = lookAt.turn(yaw, pitch);
                parts = new ArrayList<>(lookAt.parts.length);
            }
            org.bukkit.util.Transformation pose = LookAt.turned(target, turn, this.model.neck(animation, frame));
            parts.add(nms.dataPacket(this.entityIds[part], lookValues(nms, part, pose, played.over())));
        }
        return parts == null ? null : nms.bundle(parts);
    }

    /**
     * Where some parts are for the players who get every frame: for each, the pose of the last frame that moved it, of
     * an animation everyone sees that plays (a click), else of a loop (in this round, or at the end of the one before),
     * else of an animation played since the block was last at rest; later animations of the file first among the same.
     * A part gets there with the others when its frame is still on the way, in {@code minimum} ticks at least.
     *
     * @param skipLoops the loops (bit i for the animation i) left out
     */
    PublicPoses publicPoses(int[] parts, int tick, int minimum, long skipLoops) {
        List<DisplayAnimation> animations = this.model.animations;
        PublicPoses out = PublicPoses.of(parts.length);
        java.util.Arrays.fill(out.ticks(), minimum);
        // for each part, what gave its pose: 3 an animation playing, 2 a loop, 1 one that ended, 0 none (its rest)
        byte[] rank = new byte[parts.length];
        for (int a = 0; a < animations.size(); a++) {
            DisplayAnimation animation = animations.get(a);
            DisplayAnimation.Frame[] frames = animation.frames;
            boolean loop = animation.trigger == DisplayAnimation.Trigger.LOOP;
            if (loop && (!loops() || a < 64 && (skipLoops & 1L << a) != 0)) {
                // an administrator stopped the loops of this block, or this one is not played for him: at rest
                continue;
            }
            // the tick of the animation, -1 for one that is not playing (its frames have arrived)
            int phase = loop ? tick % animation.duration : this.startedAt[a] >= 0 && this.startedAt[a] <= tick ? tick - this.startedAt[a] : -1;
            byte by = (byte) (loop ? 2 : phase >= 0 ? 3 : 1);
            int last;
            if (loop) {
                last = -1;
                while (last + 1 < frames.length && frames[last + 1].at() <= phase) {
                    last++;
                }
            } else {
                last = Math.min(this.lastFrame[a], frames.length - 1);
                if (last < 0) {
                    continue;
                }
            }
            for (int p = 0; p < parts.length; p++) {
                if (rank[p] > by) {
                    // a click playing goes before the loops, a loop before what ended
                    continue;
                }
                if (by == 1 && this.model.atRest(skipLoops) && this.model.idled[parts[p]]) {
                    // back at rest since, where a loop he is not sent would have taken it
                    continue;
                }
                // the last frame that moved the part, then, when it is still on its way, the one before: where it went from
                boolean found = false;
                for (int k = 0; k < frames.length; k++) {
                    int frame = last - k;
                    int start;
                    if (frame >= 0) {
                        start = frames[frame].at();
                    } else if (loop) {
                        frame += frames.length;
                        start = frames[frame].at() - animation.duration;
                    } else {
                        break;
                    }
                    int j = java.util.Arrays.binarySearch(frames[frame].parts(), parts[p]);
                    if (j < 0) {
                        continue;
                    }
                    if (found) {
                        out.froms()[p] = frames[frame].targets()[j];
                        break;
                    }
                    found = true;
                    rank[p] = by;
                    int left = phase >= 0 ? start + frames[frame].over() - phase : 0;
                    out.targets()[p] = frames[frame].targets()[j];
                    out.jumps()[p] = frames[frame].jumping()[j];
                    out.ticks()[p] = Math.max(minimum, left);
                    out.spans()[p] = frames[frame].over();
                    // the only frame moving it in a loop: it went from there; else from rest
                    out.froms()[p] = loop ? out.targets()[p] : null;
                    if (left <= minimum) {
                        break;
                    }
                }
            }
        }
        return out;
    }

    /**
     * Where the parts of the model's {@code look-at} are for a player an animation is played for alone, unturned: for
     * each, the pose of the last frame of that animation that moved it, getting there with its frame when it is still on
     * the way ({@code minimum} ticks at least), else where it was when the animation started.
     *
     * @param lastFrame the last frame of the animation played, -1 for none
     * @param elapsed   the tick of the animation
     * @param from      for each part of the {@code look-at}, its pose when the animation started, null for its rest; null
     *                  for all at rest
     */
    PublicPoses privatePoses(int animation, int lastFrame, int elapsed, org.bukkit.util.Transformation @org.jetbrains.annotations.Nullable [] from,
                             int minimum) {
        int[] parts = this.model.lookAt.parts;
        PublicPoses out = PublicPoses.of(parts.length);
        java.util.Arrays.fill(out.ticks(), minimum);
        DisplayAnimation.Frame[] frames = this.model.animations.get(animation).frames;
        for (int p = 0; p < parts.length; p++) {
            boolean moved = false;
            boolean before = false;
            for (int frame = Math.min(lastFrame, frames.length - 1); frame >= 0; frame--) {
                int j = java.util.Arrays.binarySearch(frames[frame].parts(), parts[p]);
                if (j < 0) {
                    continue;
                }
                if (moved) {
                    // where it went from
                    out.froms()[p] = frames[frame].targets()[j];
                    before = true;
                    break;
                }
                moved = true;
                int left = frames[frame].at() + frames[frame].over() - elapsed;
                out.targets()[p] = frames[frame].targets()[j];
                out.jumps()[p] = frames[frame].jumping()[j];
                out.ticks()[p] = Math.max(minimum, left);
                out.spans()[p] = frames[frame].over();
                if (left <= minimum) {
                    break;
                }
            }
            if (!moved && from != null) {
                out.targets()[p] = from[p];
            } else if (moved && !before && from != null) {
                out.froms()[p] = from[p];
            }
        }
        return out;
    }

    /**
     * Where {@link #publicPoses} puts some parts: for each, its pose (null with {@code jumps} set when the server could
     * not split it, both null for its rest) and the ticks it takes to get there; and for a part whose frame is still on
     * its way, the pose it went from (null for its rest) and the ticks the frame takes in all.
     */
    record PublicPoses(org.bukkit.util.Transformation[] targets, List<?>[] jumps, int[] ticks, org.bukkit.util.Transformation[] froms, int[] spans) {

        static PublicPoses of(int parts) {
            return new PublicPoses(new org.bukkit.util.Transformation[parts], new List<?>[parts], new int[parts], new org.bukkit.util.Transformation[parts],
                    new int[parts]);
        }
    }

    /**
     * The packet that takes some parts gliding to where the others see them (see {@link #publicPoses}).
     */
    Object publicPacket(NmsBridge nms, int[] parts, int tick, int minimum) {
        return publicPacket(nms, parts, tick, minimum, 0L);
    }

    /**
     * @param skipLoops the loops (bit i for the animation i) this player is not sent: their parts go to rest
     */
    Object publicPacket(NmsBridge nms, int[] parts, int tick, int minimum, long skipLoops) {
        return posesPacket(nms, parts, publicPoses(parts, tick, minimum, skipLoops));
    }

    /**
     * The packet that takes some parts gliding to given poses, unturned.
     */
    Object posesPacket(NmsBridge nms, int[] parts, PublicPoses poses) {
        unsure(parts);
        List<Object> packets = new ArrayList<>(parts.length);
        for (int p = 0; p < parts.length; p++) {
            org.bukkit.util.Transformation target = poses.targets()[p] != null || poses.jumps()[p] != null ? poses.targets()[p]
                    : this.model.elements.get(parts[p]).transformation();
            List<?> values = target == null ? poses.jumps()[p]
                    : nms.poseValues(target.getTranslation(), target.getLeftRotation(), target.getScale(), target.getRightRotation(), poses.ticks()[p]);
            packets.add(nms.dataPacket(this.entityIds[parts[p]], sent(nms, parts[p], values)));
        }
        return nms.bundle(packets);
    }

    // ---------- Animations played on approach ----------

    /**
     * Whether an {@code approach} animation may play for a player now, its cooldown over since it last played for
     * him at this block; if so, it is noted as played now.
     */
    boolean approach(UUID player, int animation, long now) {
        long cooldown = this.model.animations.get(animation).cooldown;
        if (this.approached == null) {
            this.approached = new java.util.HashMap<>();
        }
        long[] times = this.approached.get(player);
        if (times != null && times.length > animation && times[animation] != 0 && now - times[animation] < cooldown) {
            return false;
        }
        if (times == null || times.length <= animation) {
            if (this.approached.size() >= 64) {
                forgetApproaches(now);
            }
            times = times == null ? new long[this.model.animations.size()] : java.util.Arrays.copyOf(times, this.model.animations.size());
            this.approached.put(player, times);
        }
        times[animation] = now;
        return true;
    }

    /**
     * Forgets the players whose cooldowns are all over: those who went away do not stay in memory.
     */
    private void forgetApproaches(long now) {
        this.approached.values().removeIf(times -> {
            for (int i = 0; i < times.length && i < this.model.animations.size(); i++) {
                if (times[i] != 0 && now - times[i] < this.model.animations.get(i).cooldown) {
                    return false;
                }
            }
            return true;
        });
    }

    /**
     * The shift to store with the block, or null for a block that stayed where it was placed.
     */
    String shiftText() {
        if (!isShifted()) {
            return null;
        }
        return String.format(Locale.ROOT, "%s;%s;%s;%s;%s;%s", this.shift[0], this.shift[1], this.shift[2], this.shift[3], this.shift[4], this.shift[5]);
    }

    /**
     * Reads back what {@link #shiftText()} stored; the hitbox entities are taken to be laid out for it.
     */
    void shiftText(String stored) {
        if (stored == null || stored.isEmpty()) {
            return;
        }
        String[] parts = stored.split(";");
        if (parts.length < 5) {
            return;
        }
        try {
            double[] read = {0, 0, 0, 0, 0, 1};
            for (int i = 0; i < Math.min(6, parts.length); i++) {
                read[i] = Double.parseDouble(parts[i]);
            }
            shift(read[0], read[1], read[2], read[3], read[4], read[5]);
            System.arraycopy(read, 0, this.hitboxShift, 0, 6);
        } catch (NumberFormatException ignored) {
            // an unreadable shift leaves the block where it was placed
        }
    }

    /**
     * The yaw the rotation of the block snaps to by the sides of its model, the direction and the model it was worked
     * out for: a model of 360 sides takes a search through 360 angles, done again only when one of them changes.
     */
    private float snappedYaw;
    private float snappedFrom = Float.NaN;
    private volatile DisplayModel snappedFor;

    private float snappedYaw() {
        float direction = this.rotation.getDirection();
        if (this.snappedFor != this.model || Float.compare(this.snappedFrom, direction) != 0) {
            this.snappedYaw = new YawSnapper(this.model.sidesCount).getClosestAngle(direction);
            this.snappedFrom = direction;
            this.snappedFor = this.model;
        }
        return this.snappedYaw;
    }

    /**
     * Where the block stands and how it is turned before any shift of an operator.
     */
    double[] placedPose(float summonedPitch) {
        if (this.fixedPose != null) {
            return this.fixedPose;
        }
        double px = this.baseX;
        double py = this.baseY;
        double pz = this.baseZ;
        float yaw;
        float pitch;
        BlockFace face = this.rotation.getAttachedFace();
        if (face == BlockFace.UP || face == BlockFace.DOWN) {
            // a model shown for another plugin takes any angle, whatever the sides of its file
            yaw = this.shownFor != null ? this.rotation.getDirection() : snappedYaw();
            pitch = Location.normalizePitch(summonedPitch);
        } else {
            pitch = 90;
            switch (face) {
                case WEST -> {
                    yaw = 90;
                    px += 0.499;
                }
                case NORTH -> {
                    yaw = 180;
                    pz += 0.499;
                }
                case EAST -> {
                    yaw = 270;
                    px -= 0.499;
                }
                case SOUTH -> {
                    yaw = 0;
                    pz -= 0.499;
                }
                default -> yaw = 0;
            }
            py += 0.5;
        }
        yaw = Location.normalizeYaw(yaw);
        if (this.model.translationYaw != 0 || this.model.translationPitch != 0) {
            yaw = Location.normalizeYaw(yaw + this.model.translationYaw);
            pitch = Location.normalizePitch(pitch + this.model.translationPitch);
        }
        return new double[]{px, py, pz, yaw, pitch};
    }

    /**
     * The packet that makes a client create every display entity of the block, in one frame, with the whole model
     * moved by an offset when it rides a carrier: the carrier, its parts where it stands (a part riding it is drawn
     * from where it stands), then the parts seated on it.
     *
     * @param offset where the frames moving the whole model have taken it for this client, null for nowhere
     * @param glide  the glide the carrier is given for its teleports
     */
    Object spawnPacket(NmsBridge nms, org.joml.Vector3f offset, int glide) {
        return spawnPacket(nms, offset, glide, STILL);
    }

    /**
     * The tick of a block whose {@code spin} does not turn its parts.
     */
    static final long STILL = Long.MIN_VALUE;

    /**
     * @param tick the tick its {@code spin} has turned its spinning parts to, {@link #STILL} for not at all: they are
     *             created turned so, and given the glide of the spin
     */
    Object spawnPacket(NmsBridge nms, org.joml.Vector3f offset, int glide, long tick) {
        Spin spin = this.model.spin;
        boolean spinning = tick != STILL && spin != null;
        unsureAll();
        if (!this.model.hasCarrier() && !spinning) {
            return spawnPacket(nms);
        }
        List<DisplayModel.Element> elements = this.model.elements;
        List<Object> packets = new ArrayList<>(elements.size() * 2 + 3);
        double[] at = this.model.hasCarrier() ? carrierAt(offset) : null;
        if (at != null) {
            packets.add(nms.spawnPacket(this.carrierId, at[0], at[1], at[2], (float) at[4], (float) at[3], this.model.carrierType));
            packets.add(nms.dataPacket(this.carrierId, nms.teleportDurationValues(Math.max(0, glide))));
        }
        Light light = new Light();
        for (int i = 0; i < elements.size(); i++) {
            DisplayModel.Element element = elements.get(i);
            double[] pose = pose(element.pitch());
            boolean riding = this.model.carried(i);
            double sink = riding ? 0 : sink(i);
            boolean turning = spinning && spin.turns(i);
            boolean wheel = turning && spin.wheel();
            float[] facing = turning && !wheel ? facing(i, pose, spin.angle(tick)) : facing(i, pose);
            float yaw = facing[0];
            double[] stand = riding ? at : stand(i, pose);
            packets.add(nms.spawnPacket(this.entityIds[i], stand[0], stand[1], stand[2], wheel ? spin.pitch(spin.late(i), tick) : facing[1], yaw, element.type()));
            if (turning) {
                // a client glides the rotations of the spin over the time between two
                packets.add(nms.dataPacket(this.entityIds[i], nms.teleportDurationValues(wheel ? spin.left(spin.late(i), tick) : spin.step)));
            }
            List<?> data = restValues(nms, i, pose, sink > 0, light);
            if (!data.isEmpty()) {
                packets.add(nms.dataPacket(this.entityIds[i], data));
            }
            if (wheel) {
                // on its way
                packets.add(nms.rotationPacket(this.entityIds[i], yaw, spin.next(spin.late(i), tick)));
            }
        }
        if (at != null) {
            packets.add(passengersPacket(nms));
        }
        return nms.bundle(packets);
    }

    // ---------- Parts turning on and on (spin) ----------

    /**
     * Whether the {@code spin} of the model turns parts of this block: it has one, its loops play (an administrator may
     * stop them), and the block stands upright, as summoned (on a wall or tipped, the vertical axis of its parts is no
     * longer the world's, around which a yaw turns them).
     */
    boolean spins() {
        return this.model.spin != null && loops() && Math.abs(pose(this.model.elements.get(0).pitch())[4]) < 1.0E-6;
    }

    /**
     * Whether a part is one of a wheel that stands on its block: its entity is turned and tilted for the axis of the wheel, and what it
     * is sent is turned back as much. On a wall or tipped, it is drawn as any other part.
     */
    boolean wheeled(int part) {
        Spin spin = this.model.spin;
        return spin != null && spin.wheel() && spin.turns(part) && Math.abs(pose(this.model.elements.get(0).pitch())[4]) < 1.0E-6;
    }

    /**
     * Whether a part is one that goes back and forth on a block standing upright: its entity stands at the pivot, and what it is sent is
     * counted from there. On a wall or tipped, it is drawn as any other part.
     */
    boolean hangs(int part) {
        Spin spin = this.model.spin;
        return spin != null && spin.swings() && spin.turns(part) && Math.abs(pose(this.model.elements.get(0).pitch())[4]) < 1.0E-6;
    }

    /**
     * How the entity of a part is turned when nothing turns the part: its yaw, then its pitch.
     *
     * @param pose that of the block for this part (see {@link #pose})
     */
    float[] facing(int part, double[] pose) {
        Spin spin = this.model.spin;
        if (hangs(part)) {
            return new float[]{(float) pose[3] + spin.yaw(), (float) pose[4]};
        }
        if (!wheeled(part)) {
            return new float[]{(float) pose[3], (float) pose[4]};
        }
        return new float[]{(float) pose[3] + spin.yaw(), spin.restPitch(spin.late(part))};
    }

    /**
     * How the entity of a part is turned once its spin, which is not that of a wheel, has turned it by an angle from its rest.
     */
    float[] facing(int part, double[] pose, float angle) {
        float[] facing = facing(part, pose);
        if (!hangs(part)) {
            return new float[]{facing[0] + angle, facing[1]};
        }
        // both rounded as they are sent, for the turn to be even whatever way the block faces
        float turned = Math.round(angle / ROTATION_STEP) * ROTATION_STEP;
        float yaw = (float) Math.floor(facing[0] / ROTATION_STEP) * ROTATION_STEP;
        return this.model.spin.axis == Spin.Axis.Y ? new float[]{yaw + turned, facing[1]} : new float[]{yaw, turned};
    }

    /**
     * The least a rotation sent to a client can change by, in degrees.
     */
    private static final float ROTATION_STEP = 360f / 256f;

    /**
     * Where the entity of a part stands: x, y, z. Where the block does, lower by its {@link #sink}, at the pivot for one that hangs.
     *
     * @param pose that of the block for this part (see {@link #pose})
     */
    double[] stand(int part, double[] pose) {
        double[] at = {pose[0], pose[1] - sink(part), pose[2]};
        if (this.model.spin != null && this.model.spin.pivot != null && hangs(part)) {
            org.joml.Vector3d pivot = orientation(pose[3], pose[4]).transform(new org.joml.Vector3d(this.model.spin.pivot).mul(scale()));
            at[0] += pivot.x;
            at[1] += pivot.y;
            at[2] += pivot.z;
        }
        return at;
    }

    /**
     * What sends the parts of a wheel further, for each glide of their half turn: those that come back a quarter of a turn from the others,
     * then the others. The first one takes them back to where they were half a turn earlier. Always the same as long as the block stands
     * there.
     */
    private Object[][] wheelPackets;

    /**
     * The players who came to see a wheel in the middle of a glide of these parts, and got the rest of it: the next one lasts longer. Those
     * that come back a quarter of a turn from the others, then the others. Null until a wheel is seen.
     */
    @org.jetbrains.annotations.Nullable
    private List<Set<DisplayRenderer.Viewer>> midway;

    /**
     * The packet that sends the parts of a wheel further at the tick one of their glides ends (see {@link Spin#left}).
     *
     * @param late those that come back a quarter of a turn from the others
     * @return null when the wheel has none of them
     */
    @org.jetbrains.annotations.Nullable
    Object wheelPacket(NmsBridge nms, boolean late, long tick) {
        Spin spin = this.model.spin;
        if (this.wheelPackets == null) {
            Object[][] all = new Object[2][spin.half() / spin.step];
            for (int which = 0; which < 2; which++) {
                for (int glide = 0; glide < all[which].length; glide++) {
                    // the ticks of the glides of one kind from its first one
                    long at = (which == 1 ? 0 : spin.half() - spin.half() / 2) + (long) glide * spin.step;
                    List<Object> packets = new ArrayList<>();
                    glide(nms, packets, which == 1, at, glide == 0);
                    all[which][glide] = packets.isEmpty() ? null : nms.bundle(packets);
                }
            }
            this.wheelPackets = all;
        }
        return this.wheelPackets[late ? 1 : 0][spin.since(late, tick) / spin.step];
    }

    /**
     * Sends some parts of a wheel on their way from a tick, put first where they are then for {@code anywhere}.
     */
    private void glide(NmsBridge nms, List<Object> packets, boolean late, long tick, boolean anywhere) {
        Spin spin = this.model.spin;
        List<?> none = nms.teleportDurationValues(0);
        List<?> glide = nms.teleportDurationValues(spin.left(late, tick));
        for (int part : spin.parts) {
            if (spin.late(part) != late) {
                continue;
            }
            float yaw = facing(part, pose(this.model.elements.get(part).pitch()))[0];
            if (anywhere) {
                packets.add(nms.dataPacket(this.entityIds[part], none));
                packets.add(nms.rotationPacket(this.entityIds[part], yaw, spin.pitch(late, tick)));
                packets.add(nms.dataPacket(this.entityIds[part], glide));
            }
            packets.add(nms.rotationPacket(this.entityIds[part], yaw, spin.next(late, tick)));
        }
    }

    /**
     * The packet that puts a wheel at once where it is at a tick and on its way, for a client that may hold it anywhere (see
     * {@link #meetsWheel}).
     */
    Object wheelResumePacket(NmsBridge nms, long tick) {
        List<Object> packets = new ArrayList<>(this.model.spin.parts.length * 4);
        for (boolean late : new boolean[]{false, true}) {
            glide(nms, packets, late, tick, true);
        }
        return nms.bundle(packets);
    }

    /**
     * A player was sent a wheel at a tick, on its way for what is left of its glides: he gets those of the others again from the next.
     */
    void meetsWheel(DisplayRenderer.Viewer viewer, long tick) {
        if (this.midway == null) {
            this.midway = List.of(java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()), java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()));
        }
        for (int late = 0; late < 2; late++) {
            if (this.model.spin.left(late == 1, tick) != this.model.spin.step) {
                this.midway.get(late).add(viewer);
            }
        }
    }

    /**
     * What gives a player who came in the middle of a glide the length of the next ones, once, before {@link #wheelPacket}. Null for the others.
     */
    @org.jetbrains.annotations.Nullable
    Object wheelLengthPacket(NmsBridge nms, DisplayRenderer.Viewer viewer, boolean late) {
        if (this.midway == null || !this.midway.get(late ? 1 : 0).remove(viewer)) {
            return null;
        }
        List<?> glide = nms.teleportDurationValues(this.model.spin.step);
        List<Object> packets = new ArrayList<>();
        for (int part : this.model.spin.parts) {
            if (this.model.spin.late(part) == late) {
                packets.add(nms.dataPacket(this.entityIds[part], glide));
            }
        }
        return packets.isEmpty() ? null : nms.bundle(packets);
    }

    /**
     * The packet that puts a wheel at once at rest, for one that stops.
     */
    Object wheelRestPacket(NmsBridge nms) {
        List<Object> packets = new ArrayList<>(this.model.spin.parts.length * 2);
        List<?> none = nms.teleportDurationValues(0);
        for (int part : this.model.spin.parts) {
            float[] facing = facing(part, pose(this.model.elements.get(part).pitch()));
            packets.add(nms.dataPacket(this.entityIds[part], none));
            packets.add(nms.rotationPacket(this.entityIds[part], facing[0], facing[1]));
        }
        return nms.bundle(packets);
    }

    /**
     * The packet that takes the parts of a wheel where they are at a tick by their transformation, their entity staying as at rest: for a game that
     * cannot glide half a turn (see {@link ClientVersions#glides}). It draws them in a straight line between two of these, as in an animation.
     *
     * @param over the ticks they take to get there
     */
    Object wheelPoses(NmsBridge nms, long tick, int over) {
        Spin spin = this.model.spin;
        org.joml.Quaternionf turn = Spin.turn(spin.axis, spin.angle(tick));
        List<Object> packets = new ArrayList<>(spin.parts.length);
        for (int part : spin.parts) {
            org.bukkit.util.Transformation at = Spin.turned(this.model.elements.get(part).transformation(), turn);
            List<?> values = nms.poseValues(at.getTranslation(), at.getLeftRotation(), at.getScale(), at.getRightRotation(), over);
            packets.add(nms.dataPacket(this.entityIds[part], nms.varyingValues(sent(nms, part, values), DisplayModel.TRANSLATION | DisplayModel.LEFT_ROTATION)));
        }
        return nms.bundle(packets);
    }

    /**
     * The packet that turns the spinning parts by an angle from their rest, in degrees: they glide there over the step
     * of the spin.
     */
    Object spinPacket(NmsBridge nms, float angle) {
        Spin spin = this.model.spin;
        List<Object> packets = new ArrayList<>(spin.parts.length);
        for (int part : spin.parts) {
            float[] facing = facing(part, pose(this.model.elements.get(part).pitch()), angle);
            packets.add(nms.rotationPacket(this.entityIds[part], facing[0], facing[1]));
        }
        return nms.bundle(packets);
    }

    /**
     * The packet that gives the spinning parts the glide of the spin again (an operator's moves give them another).
     */
    Object spinGlidePacket(NmsBridge nms) {
        List<?> values = nms.teleportDurationValues(this.model.spin.step);
        List<Object> packets = new ArrayList<>(this.model.spin.parts.length);
        for (int part : this.model.spin.parts) {
            packets.add(nms.dataPacket(this.entityIds[part], values));
        }
        return nms.bundle(packets);
    }

    /**
     * The light of the block, read once for all the parts that need it.
     */
    private final class Light {
        private int blocks = -1;
        private int sky;

        private void read(double[] pose) {
            if (this.blocks < 0) {
                org.bukkit.block.Block lit = PlacedDisplay.this.world.getBlockAt((int) Math.floor(pose[0]), (int) Math.floor(pose[1]), (int) Math.floor(pose[2]));
                this.blocks = lit.getLightFromBlocks();
                this.sky = lit.getLightFromSky();
            }
        }
    }

    /**
     * The values a part is created with, as the block stands. The culling box of a model is that of a model standing upright on its block.
     *
     * @param lowered whether it stands lower than the block: a client lights an entity where it stands, this one keeps the light of the block
     */
    private List<?> restValues(NmsBridge nms, int part, double[] pose, boolean lowered, Light light) {
        DisplayModel.Element element = this.model.elements.get(part);
        boolean upright = element.upright() != null && this.fixedPose == null && pose[4] == 0;
        if (this.stance == null || !upright) {
            List<?> data = upright ? element.upright() : hung(nms, part);
            if (lowered) {
                light.read(pose);
                data = nms.litValues(data, light.blocks, light.sky);
            }
            return sent(nms, part, data);
        }
        List<?> data = this.stance.rest[part];
        int at = this.stance.lightAt[part];
        if (at < 0) {
            return data;
        }
        light.read(pose);
        Object[] lit = data.toArray();
        lit[at] = nms.lightValue(light.blocks, light.sky);
        return List.of(lit);
    }

    /**
     * The values of a part of a block that does not stand upright (hung on a wall, tipped), with the box of all the block draws as it
     * hangs: that of the model is around an axis that is no longer vertical.
     */
    private List<?> hung(NmsBridge nms, int part) {
        DisplayModel.Element element = this.model.elements.get(part);
        float[] filled = element.drawn() ? this.model.filled() : null;
        float[] box = filled == null ? null : DisplayModel.hungBox(filled, pose(this.model.elements.get(0).pitch())[4], scale(),
                this.model.carried(part) ? this.model.lift * scale() : 0);
        return box == null ? element.data() : nms.withCullingBox(element.data(), box[0], box[1]);
    }

    /**
     * The box of a part as the block now stands, for a client that has it as it stood before.
     */
    List<?> boxValues(NmsBridge nms, int part) {
        DisplayModel.Element element = this.model.elements.get(part);
        return nms.boxValues(sent(nms, part, upright(element) ? element.upright() : hung(nms, part)));
    }

    /**
     * The packet that makes a client create every display entity of the block, in one frame.
     */
    Object spawnPacket(NmsBridge nms) {
        // a client that is sent the block holds its parts at rest
        unsureAll();
        if (this.spawnPacket == null) {
            List<DisplayModel.Element> elements = this.model.elements;
            List<Object> packets = new ArrayList<>(elements.size() * 2);
            Light light = new Light();
            for (int i = 0; i < elements.size(); i++) {
                DisplayModel.Element element = elements.get(i);
                double[] pose = pose(element.pitch());
                double sink = sink(i);
                float[] facing = facing(i, pose);
                double[] stand = stand(i, pose);
                packets.add(nms.spawnPacket(this.entityIds[i], stand[0], stand[1], stand[2], facing[1], facing[0], element.type()));
                List<?> data = restValues(nms, i, pose, sink > 0, light);
                if (!data.isEmpty()) {
                    packets.add(nms.dataPacket(this.entityIds[i], data));
                }
            }
            this.spawnPacket = nms.bundle(packets);
        }
        return this.spawnPacket;
    }

    // ---------- A player with reduced effects ----------

    /**
     * The packet that takes the parts of the loops a player is not sent ({@link DisplayModel#idled}) back to rest: when he
     * stops being sent them, and when an animation that moved them ends, as the loops take them back for the others. His
     * client is the only one it goes to: the frames of the others count on nothing it holds.
     *
     * @param ticks    the time they take to get there, 0 for at once
     * @param unturned without the parts of the model's {@code look-at}: for a player they look at
     * @param skip     the parts left out, null for none
     * @param held     for each part, the pose his client holds it in (null for one not known), null for none known: one
     *                 there already is left out, one shown there and hidden at rest, or the other way round, changes at
     *                 once (see {@link #rejoinPacket})
     * @return null when nothing is left to send
     */
    @org.jetbrains.annotations.Nullable
    Object calmPacket(NmsBridge nms, int ticks, boolean unturned, boolean @org.jetbrains.annotations.Nullable [] skip,
                      org.bukkit.util.Transformation @org.jetbrains.annotations.Nullable [] held) {
        LookAt lookAt = unturned ? this.model.lookAt : null;
        List<Object> parts = new ArrayList<>();
        for (int part = 0; part < this.entityIds.length; part++) {
            int varying = this.model.varying[part];
            if (!this.model.idled[part] || varying == 0 || skip != null && skip[part] || lookAt != null && lookAt.turns(part)) {
                continue;
            }
            org.bukkit.util.Transformation rest = this.model.elements.get(part).transformation();
            org.bukkit.util.Transformation from = held == null ? null : held[part];
            if (from != null && close(from.getTranslation(), rest.getTranslation()) && close(from.getScale(), rest.getScale())
                    && close(from.getLeftRotation(), rest.getLeftRotation()) && close(from.getRightRotation(), rest.getRightRotation())) {
                continue;
            }
            int over = from != null && this.model.shows(part, from) != this.model.shows(part, rest) ? 0 : ticks;
            List<?> values = nms.poseValues(rest.getTranslation(), rest.getLeftRotation(), rest.getScale(), rest.getRightRotation(), over);
            parts.add(nms.dataPacket(this.entityIds[part], nms.varyingValues(sent(nms, part, values), varying)));
        }
        return parts.isEmpty() ? null : nms.bundle(parts);
    }

    /**
     * The packet that turns the spinning parts at once to an angle from their rest, for a client that may hold any glide:
     * one who stops being sent the spin, or is sent it again.
     *
     * @param glide the glide they are given after, 0 for none
     */
    Object spinJumpPacket(NmsBridge nms, float angle, int glide) {
        List<Object> packets = new ArrayList<>(this.model.spin.parts.length * 3);
        for (int part : this.model.spin.parts) {
            float[] facing = facing(part, pose(this.model.elements.get(part).pitch()), angle);
            packets.add(nms.dataPacket(this.entityIds[part], nms.teleportDurationValues(0)));
            packets.add(nms.rotationPacket(this.entityIds[part], facing[0], facing[1]));
            if (glide > 0) {
                packets.add(nms.dataPacket(this.entityIds[part], nms.teleportDurationValues(glide)));
            }
        }
        return nms.bundle(packets);
    }

    /**
     * The packet that teleports the spinning parts where the block stands, turned as at rest: what follows, for a player who
     * is not sent the spin, the teleports of an operator's move, which turn them as far as the spin has them.
     */
    Object spinRestPacket(NmsBridge nms) {
        List<Object> packets = new ArrayList<>(this.model.spin.parts.length);
        for (int part : this.model.spin.parts) {
            double[] pose = pose(this.model.elements.get(part).pitch());
            double[] stand = this.model.carried(part) ? carrierAt(null) : stand(part, pose);
            float[] facing = facing(part, pose);
            packets.add(nms.teleportPacket(this.entityIds[part], stand[0], stand[1], stand[2], facing[0], facing[1]));
        }
        return nms.bundle(packets);
    }

    // ---------- A placement preview ----------

    /**
     * The packets that make a client create the block at rest as a placement preview, each display entity given some
     * more synced values (its outline, its glide): the carrier when the model has one, the parts, then the parts
     * seated on the carrier. Not cached: a preview moves.
     */
    List<Object> previewPackets(NmsBridge nms, List<?> extra) {
        unsureAll();
        List<DisplayModel.Element> elements = this.model.elements;
        List<Object> packets = new ArrayList<>(elements.size() * 2 + 3);
        double[] at = this.model.hasCarrier() ? carrierAt(null) : null;
        if (at != null) {
            packets.add(nms.spawnPacket(this.carrierId, at[0], at[1], at[2], (float) at[4], (float) at[3], this.model.carrierType));
        }
        Light light = new Light();
        for (int i = 0; i < elements.size(); i++) {
            DisplayModel.Element element = elements.get(i);
            double[] pose = pose(element.pitch());
            boolean riding = at != null && this.model.carried(i);
            double sink = riding ? 0 : sink(i);
            float[] facing = facing(i, pose);
            double[] stand = riding ? at : stand(i, pose);
            packets.add(nms.spawnPacket(this.entityIds[i], stand[0], stand[1], stand[2], facing[1], facing[0], element.type()));
            List<?> data = restValues(nms, i, pose, sink > 0, light);
            List<Object> values = new ArrayList<>(data.size() + extra.size());
            values.addAll(data);
            values.addAll(extra);
            packets.add(nms.dataPacket(this.entityIds[i], values));
        }
        if (at != null) {
            packets.add(passengersPacket(nms));
        }
        return packets;
    }

    /**
     * The packets that take a preview shown with the entity ids of this block ({@link #bindAs}) where this block
     * stands, null when they cannot (a model riding a carrier, or one whose culling boxes differ there: on a wall and
     * on a floor): it is then created again.
     */
    @org.jetbrains.annotations.Nullable
    List<Object> previewMoves(NmsBridge nms, PlacedDisplay from) {
        if (this.model.hasCarrier() || this.model != from.model) {
            return null;
        }
        List<DisplayModel.Element> elements = this.model.elements;
        List<Object> packets = new ArrayList<>(elements.size());
        for (int i = 0; i < elements.size(); i++) {
            DisplayModel.Element element = elements.get(i);
            if (upright(element) != from.upright(element) || wheeled(i) != from.wheeled(i) || hangs(i) != from.hangs(i)) {
                return null;
            }
            double[] pose = pose(element.pitch());
            float[] facing = facing(i, pose);
            double[] stand = stand(i, pose);
            packets.add(nms.teleportPacket(this.entityIds[i], stand[0], stand[1], stand[2], facing[0], facing[1]));
        }
        return packets;
    }

    /**
     * Where the first display entity of the block stands and how it is turned: x, y, z, yaw, pitch.
     */
    double[] firstPose() {
        return pose(this.model.elements.get(0).pitch());
    }

    Object removePacket(NmsBridge nms) {
        if (this.removePacket == null) {
            this.removePacket = nms.removePacket(this.allIds);
        }
        return this.removePacket;
    }

    /**
     * The placement to store with the block, or null when it follows from its position and rotation.
     */
    String placement() {
        if (this.fixedPose != null) {
            return String.format(Locale.ROOT, "%s;%s;%s;%s;%s;%s;%s;%s", this.baseX, this.baseY, this.baseZ,
                    this.fixedPose[0], this.fixedPose[1], this.fixedPose[2], (float) this.fixedPose[3], (float) this.fixedPose[4]);
        }
        return isOffCentre() ? String.format(Locale.ROOT, "%s;%s;%s", this.baseX, this.baseY, this.baseZ) : null;
    }

    /**
     * Reads back what {@link #placement()} stored.
     */
    void placement(String stored) {
        if (stored == null || stored.isEmpty()) {
            return;
        }
        String[] parts = stored.split(";");
        try {
            if (parts.length >= 3) {
                this.baseX = Double.parseDouble(parts[0]);
                this.baseY = Double.parseDouble(parts[1]);
                this.baseZ = Double.parseDouble(parts[2]);
            }
            if (parts.length >= 8) {
                this.fixedPose = new double[]{Double.parseDouble(parts[3]), Double.parseDouble(parts[4]), Double.parseDouble(parts[5]),
                        Double.parseDouble(parts[6]), Double.parseDouble(parts[7])};
            }
        } catch (NumberFormatException ignored) {
            // an unreadable placement leaves the block where its position and rotation put it
        }
    }
}
