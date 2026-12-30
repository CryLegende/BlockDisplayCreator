package me.general_breddok.blockdisplaycreator.render;

import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockService;
import me.general_breddok.blockdisplaycreator.entity.GroupSummoner;
import me.general_breddok.blockdisplaycreator.entity.display.TranslationVectorAdjustable;
import me.general_breddok.blockdisplaycreator.rotation.DirectedVector;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the clients need to draw a custom block, read once from its file: the display entities its summon commands
 * create, each with its type and synced data exactly as the server would send them. Read by {@link ModelReader}, off the
 * server thread; it does not change after that.
 */
final class DisplayModel {

    final String name;
    final short sidesCount;
    final float translationYaw;
    final float translationPitch;
    final String hitboxSignature;
    /**
     * How many collisions its file gives a block.
     */
    final int collisions;
    /**
     * Whether its file gives it a click box. One without is picked by what it draws when an operator moves it.
     */
    final boolean clickable;
    final List<Element> elements;
    final List<DisplayAnimation> animations;
    /**
     * Whether something of it moves on and on: one of its animations plays in a loop, or some of its parts spin.
     */
    final boolean loops;
    /**
     * For each entity, whether a loop moves it.
     */
    final boolean[] looped;
    /**
     * Whether one of its entities stands lower than the block when it stands on its block (see {@link Element#sink()}).
     */
    final boolean sinks;
    /**
     * How far, in blocks, players are sent the model: its file's {@code display.view-distance}, 0 for the distance
     * the world tracks display entities at.
     */
    final int viewDistance;
    /**
     * How many blocks above, and below, the block players are sent the model: its file's {@code display.view-above}
     * and {@code display.view-below}, else its view distance, -1 without either (no limit).
     */
    final int viewAbove;
    final int viewBelow;
    /**
     * Its file's {@code display.visible-if}: the conditions a player must meet to be sent the model, empty for a model
     * everyone is sent.
     */
    final List<Condition> visibleIf;
    /**
     * For each entity, the fields of its transformation some pose of it changes ({@link #TRANSLATION},
     * {@link #SCALE}, {@link #LEFT_ROTATION}, {@link #RIGHT_ROTATION}), 0 for an entity that never leaves its rest.
     * <p>
     * A field no pose changes keeps, on every client, the value the entity was sent with: the frames leave it out (see
     * {@link #varying(List, List)}).
     */
    final byte[] varying;
    /**
     * For each animation that is a loop, for each of its frames, for each part the frame moves (in the order of
     * {@link DisplayAnimation.Frame#parts()}), the fields a frame sends that part ({@link #TRANSLATION}, {@link #SCALE},
     * {@link #LEFT_ROTATION}, {@link #RIGHT_ROTATION} and {@link #DURATION}): the fields of its {@link #varying} the
     * frame changes from the previous frame of the same animation that moves the part (the last one for the first, a loop
     * goes round), and the duration when it differs from that frame's, nothing else. At least one field of the
     * transformation always goes (a client works out the pose it interpolates from when one is written, not when only the
     * start is). A client that holds the previous frame has then exactly the pose the whole frame gives; one that does not
     * must be sent the whole frame ({@link PlacedDisplay#loopFramePacket}). A part that other animations move, turn
     * towards a player, or never leaves its rest is sent whole. Null for an animation that is no loop, and for every one
     * with {@code animation-frame-deltas: false}.
     * <p>
     * A frame that holds a part where the loop has already brought it sends that part nothing: {@link #HELD}, or
     * {@link #HELD_UNEVEN}. That goes for the parts other animations move as well ({@link #loopParts}).
     */
    final byte[][][] deltas;
    /**
     * For each entity, whether its loop frames are sent as {@link #deltas}: a loop and no other animation moves it, and
     * nothing turns it towards a player.
     */
    final boolean[] deltaParts;
    /**
     * For each entity, whether one loop moves it, whatever other animations do, and nothing turns it towards a player:
     * its frames are left out while they hold it. A client sent something else for it since (a click, an animation of
     * his own) is sent the next frame whole.
     */
    final boolean[] loopParts;
    /**
     * Its file's {@code look-at}: parts turned towards each player close by, or null.
     */
    final LookAt lookAt;
    /**
     * The indexes of its {@code approach} animations.
     */
    final int[] approaches;
    /**
     * For each animation, whether it moves one of the parts of {@link #lookAt}: unless it keeps them looking at the
     * player ({@link #composesLook}), it then goes first, and the parts look at him again once it ends. Null without a
     * {@code look-at}.
     */
    final boolean[] movesLook;
    /**
     * For each animation moving parts of {@link #lookAt}, whether they keep looking at a player while it plays (see
     * {@link #composesLook(List, LookAt, List)}): a player they look at gets each frame moving them turned towards him,
     * and a turn starts from where its frames have them. Worked out on the animations as written. Null without a
     * {@code look-at}.
     */
    final boolean[] composesLook;
    /**
     * For each animation that keeps them looking, where the neck of the {@code look-at} is once each of its frames has its parts
     * in place (see {@link LookAt#necks}); null, for an animation or a frame, where it is at rest.
     */
    private final org.joml.Vector3f[][] necks;
    /**
     * The loops (bit i for the animation i) that keep the parts of the {@code look-at} looking at a player, and those
     * that move them without: a player they look at gets none of the frames of the latter for them.
     */
    final long lookingLoops;
    final long unlookedLoops;
    /**
     * Whether a frame of some animation reaches the parts of the {@code look-at} of a player they look at: a turn then
     * starts from where the frames have them, else from their rest.
     */
    final boolean turnsFromFrames;
    /**
     * How much higher than the model its carrier stands, in blocks at the model's size, 0 for most models: as much
     * deeper as its {@code root} frames take it under its floor (a crouch before a jump), with a little more. The
     * parts riding the carrier are lowered as much in it, so that they are drawn where they would be: a client lights
     * an entity by the block it stands in, and those standing in the ground would be drawn black.
     */
    final float lift;
    /**
     * How many chunks away from the block a player may be and still be within the radius of its {@code look-at} or of
     * one of its {@code approach} animations, with a chunk to spare for the players moving between two checks of
     * where they are.
     */
    final int attentionChunks;
    /**
     * When one of its animations moves the whole model ({@code root} frames): for each entity, whether it rides the
     * invisible carrier those frames teleport (all but those of {@code root-motion.exclude}). Null for the other
     * models, which are shown without a carrier.
     */
    final boolean[] carried;
    /**
     * The entity type of the carrier: an empty block display, which draws nothing.
     */
    final Object carrierType;
    /**
     * The glide of the carrier its clients are given when they first get it: the length of the first frame moving
     * the whole model, so that a loop of frames of the same length never sends it again.
     */
    final int carrierGlide;
    /**
     * Its file's {@code spin}: parts turning on and on through the yaw of their entities, or null.
     */
    final Spin spin;
    /**
     * Its loops that play only for the players close to the block ({@code distance}): bit i for the animation i (the
     * first 64 animations of the file).
     */
    final long distanceLoops;
    /**
     * The loops (bit i for the animation i) one frame of which takes long: longer than any the curves draw. A player who comes in the
     * middle of it is put where its parts are, rather than where it ends.
     */
    final long slowLoops;
    /**
     * Among them, those that move the whole model.
     */
    final long distanceRooted;
    /**
     * The farthest its frames take the whole model from where it stands (root), in its axes at size 1: how much further
     * than the radius of its {@code look-at} a player may stand from its pivot at rest and still be within it.
     */
    final float rootReach;

    /**
     * The pitches its entities are summoned with, each once: how those of a placed block are tipped follows from them.
     */
    final float[] pitches;
    /**
     * What its blocks that stand upright at the size of its file are sent, nearly all of them. Null until {@link #settle}.
     */
    private volatile Stance standing;
    /**
     * The same for the others (on a wall, moved or sized by an operator), for as long as a block stands so.
     */
    private final Map<Stance.Way, WeakReference<Stance>> stances = new ConcurrentHashMap<>();

    /**
     * How many blocks further than its {@code distance} a player has to go before a loop stops playing for him: one
     * walking along the edge does not see it start and stop over and over.
     */
    static final double LOOP_LEEWAY = 2;

    static final int TRANSLATION = 1;
    static final int SCALE = 2;
    static final int LEFT_ROTATION = 4;
    static final int RIGHT_ROTATION = 8;
    static final int WHOLE_POSE = TRANSLATION | SCALE | LEFT_ROTATION | RIGHT_ROTATION;
    /**
     * The interpolation duration, as a field of a frame beside those of the transformation (see {@link #deltas}).
     */
    static final int DURATION = 16;
    /**
     * A frame that sends a part nothing (see {@link #deltas}).
     */
    static final byte HELD = 0;
    /**
     * The same, for a frame whose duration is not the one the clients hold: one that is sent it whole nevertheless has
     * to be sent the next one whole too.
     */
    static final byte HELD_UNEVEN = 32;

    private DisplayModel(AbstractCustomBlock definition, List<Element> elements, List<DisplayAnimation> animations, int viewDistance,
                         int viewAbove, int viewBelow, List<Condition> visibleIf, byte[] varying, LookAt lookAt, boolean[] composesLook, boolean[] carried,
                         Object carrierType, float lift, Spin spin, float @Nullable [] filled, NmsBridge nms) {
        this.spin = spin;
        this.filled = filled;
        this.viewRanges = viewRanges(nms, elements);
        this.varying = varying;
        this.deltaParts = loopParts(animations, varying, lookAt, elements.size(), true);
        this.loopParts = loopParts(animations, varying, lookAt, elements.size(), false);
        this.deltas = deltas(nms, animations, varying, this.deltaParts, this.loopParts);
        this.lookAt = lookAt;
        this.carried = carried;
        this.carrierType = carrierType;
        this.lift = carried == null ? 0f : lift;
        this.carrierGlide = carrierGlide(animations);
        this.approaches = approaches(animations);
        this.movesLook = movesLook(animations, lookAt);
        this.composesLook = composesLook;
        this.necks = necks(animations, lookAt, composesLook);
        this.lookingLoops = lookLoops(animations, this.movesLook, composesLook, true);
        this.unlookedLoops = lookLoops(animations, this.movesLook, composesLook, false);
        boolean composes = false;
        for (int i = 0; composesLook != null && i < composesLook.length; i++) {
            composes |= composesLook[i];
        }
        this.turnsFromFrames = lookAt != null && (lookAt.keepsLoop || composes);
        this.attentionChunks = attentionChunks(animations, this.approaches, lookAt);
        this.distanceLoops = distanceLoops(animations, false);
        this.slowLoops = slowLoops(animations);
        this.distanceRooted = distanceLoops(animations, true);
        this.rootedLoops = rootedLoops(animations);
        this.idleLoops = idleLoops(animations, elements);
        this.idled = idled(animations, this.idleLoops, elements.size());
        this.rootReach = rootReach(animations);
        this.name = definition.getName();
        this.viewDistance = viewDistance;
        int everyWay = viewDistance > 0 ? viewDistance : -1;
        this.viewAbove = viewAbove < 0 ? everyWay : viewAbove;
        this.viewBelow = viewBelow < 0 ? everyWay : viewBelow;
        this.visibleIf = visibleIf;
        this.sidesCount = definition.getSidesCount();
        this.hitboxSignature = BDCCustomBlockService.hitboxSignature(definition);
        this.collisions = BDCCustomBlockService.expectedCollisions(definition);
        this.clickable = definition.getConfiguredInteractions().stream().anyMatch(interaction -> !BDCCustomBlockService.isUseless(interaction));
        this.elements = elements;
        this.animations = animations;
        this.loops = spin != null || animations.stream().anyMatch(animation -> animation.trigger == DisplayAnimation.Trigger.LOOP);
        this.looped = looped(animations, elements.size());
        this.sinks = elements.stream().anyMatch(element -> element.sink() > 0);
        this.pitches = pitches(elements);

        GroupSummoner<Display> summoner = definition.getDisplaySummoner();
        DirectedVector translation = summoner instanceof TranslationVectorAdjustable adjustable ? adjustable.getTranslation() : null;
        this.translationYaw = translation == null ? 0 : translation.getYaw();
        this.translationPitch = translation == null ? 0 : translation.getPitch();
    }

    /**
     * The same model with other animations (as many, in the same order): its entities do not change.
     */
    DisplayModel withAnimations(List<DisplayAnimation> animations, NmsBridge nms) {
        return new DisplayModel(this, animations, nms);
    }

    private DisplayModel(DisplayModel model, List<DisplayAnimation> animations, NmsBridge nms) {
        this.name = model.name;
        this.sidesCount = model.sidesCount;
        this.translationYaw = model.translationYaw;
        this.translationPitch = model.translationPitch;
        this.hitboxSignature = model.hitboxSignature;
        this.collisions = model.collisions;
        this.clickable = model.clickable;
        this.elements = model.elements;
        this.animations = List.copyOf(animations);
        this.loops = model.loops;
        this.looped = looped(this.animations, model.elements.size());
        this.sinks = model.sinks;
        this.pitches = model.pitches;
        this.viewDistance = model.viewDistance;
        this.viewAbove = model.viewAbove;
        this.viewBelow = model.viewBelow;
        this.visibleIf = model.visibleIf;
        this.bounds = model.bounds;
        // worked out on the animations as written: a curve goes through their poses, it changes no other field
        this.varying = model.varying;
        this.lookAt = model.lookAt;
        this.deltaParts = loopParts(this.animations, this.varying, this.lookAt, model.elements.size(), true);
        this.loopParts = loopParts(this.animations, this.varying, this.lookAt, model.elements.size(), false);
        this.deltas = deltas(nms, this.animations, this.varying, this.deltaParts, this.loopParts);
        this.approaches = approaches(this.animations);
        this.movesLook = movesLook(this.animations, this.lookAt);
        // whether an animation keeps the parts looking stays as worked out on it as written: a lighter one may have left
        // out the frames that made it otherwise
        this.composesLook = model.composesLook;
        this.necks = necks(this.animations, this.lookAt, this.composesLook);
        this.lookingLoops = model.lookingLoops;
        this.unlookedLoops = model.unlookedLoops;
        this.turnsFromFrames = model.turnsFromFrames;
        this.attentionChunks = attentionChunks(this.animations, this.approaches, this.lookAt);
        this.distanceLoops = distanceLoops(this.animations, false);
        this.slowLoops = slowLoops(this.animations);
        this.distanceRooted = distanceLoops(this.animations, true);
        this.carried = model.carried;
        this.carrierType = model.carrierType;
        this.carrierGlide = carrierGlide(this.animations);
        this.lift = model.lift;
        this.rootReach = model.rootReach;
        this.spin = model.spin;
        this.filled = model.filled;
        this.viewRanges = model.viewRanges;
        // as worked out on the animations as written
        this.rootedLoops = model.rootedLoops;
        this.idleLoops = model.idleLoops;
        this.idled = model.idled;
    }

    private static float[] pitches(List<Element> elements) {
        List<Float> pitches = elements.stream().map(Element::pitch).distinct().toList();
        float[] out = new float[pitches.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = pitches.get(i);
        }
        return out;
    }

    /**
     * Works out, where it is read, what the server thread would otherwise work out for the first player who sees it: what a block
     * that stands upright is sent, and the box of what it draws. A block is then drawn once as a player would see it, for nobody: what
     * cannot be sent is told now rather than in a tick, and that tick finds all it runs loaded and compiled.
     *
     * @param world any
     */
    DisplayModel settle(NmsBridge nms, org.bukkit.World world) {
        PlacedDisplay trial = new PlacedDisplay(world, 0, 0, 0, this.name,
                new me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockRotation(org.bukkit.block.BlockFace.UP, 0));
        trial.model = this;
        try {
            this.standing = Stance.of(trial, nms);
            boundsRadius();
            trial.rehearse(this, nms);
        } catch (ModelReader.Unplayable e) {
            throw e;
        } catch (RuntimeException e) {
            // no animation has to do with it: what it is of is worked out, and told, for the players who see it
            this.standing = null;
        }
        return this;
    }

    /**
     * What the blocks that stand a way are sent, null when it is not worked out: a block then works out what it needs of it.
     */
    @org.jetbrains.annotations.Nullable
    Stance stance(Stance.Way way) {
        Stance plain = this.standing;
        if (plain != null && plain.way.equals(way)) {
            return plain;
        }
        WeakReference<Stance> other = this.stances.get(way);
        return other == null ? null : other.get();
    }

    /**
     * What the blocks that stand as this one are sent, worked out when it is not: off the server thread.
     *
     * @param like a block of the model, that no other thread changes meanwhile
     * @return null when it cannot be: the block works out what it needs of it
     */
    @org.jetbrains.annotations.Nullable
    Stance stance(PlacedDisplay like, NmsBridge nms) {
        Stance.Way way = like.way();
        Stance stance = stance(way);
        if (stance == null) {
            try {
                stance = Stance.of(like, nms);
            } catch (RuntimeException e) {
                return null;
            }
            // those no block stands in any more
            this.stances.values().removeIf(kept -> kept.get() == null);
            this.stances.put(way, new WeakReference<>(stance));
        }
        return stance;
    }

    /**
     * Whether a frame sends a part nothing (see {@link #deltas}).
     */
    static boolean isHeld(byte mask) {
        return mask == HELD || mask == HELD_UNEVEN;
    }

    // ---------- What a player with reduced effects is not sent ----------

    /**
     * Its loops a player with reduced effects is not sent ({@link ReducedEffects}), bit i for the animation i: all of them but
     * those that carry a content (see {@link #carriesContent}). His client shows the parts they move at rest. None in a file
     * of 64 animations or more.
     */
    final long idleLoops;
    /**
     * For each entity, whether one of the {@link #idleLoops} moves it, and no other loop.
     */
    final boolean[] idled;
    /**
     * Its loops that move the whole model, with a {@code distance} or not (bit i for the animation i, the first 64).
     */
    final long rootedLoops;
    /**
     * Beside the {@link #idleLoops} among the loops a player is not sent: his client shows what they move at rest whatever
     * else has played, as an animation that ends takes it back there (for the others the loops take it back). The bit of
     * a 64th animation, which a model with {@link #idleLoops} does not have.
     */
    static final long AT_REST = 1L << 63;

    /**
     * Whether, among the loops a player is not sent, some keep what they move at rest (see {@link #AT_REST}).
     */
    boolean atRest(long skipLoops) {
        return this.idleLoops != 0 && (skipLoops & AT_REST) != 0;
    }

    private static long idleLoops(List<DisplayAnimation> animations, List<Element> elements) {
        long loops = 0;
        for (int i = 0; animations.size() < 64 && i < animations.size(); i++) {
            DisplayAnimation animation = animations.get(i);
            if (animation.trigger == DisplayAnimation.Trigger.LOOP && !carriesContent(animation.distance, animation.frames, elements)) {
                loops |= 1L << i;
            }
        }
        return loops;
    }

    private static boolean[] idled(List<DisplayAnimation> animations, long idleLoops, int parts) {
        boolean[] idled = new boolean[parts];
        for (boolean idle : new boolean[]{true, false}) {
            for (int i = 0; idleLoops != 0 && i < animations.size(); i++) {
                if (animations.get(i).trigger == DisplayAnimation.Trigger.LOOP && idle == ((idleLoops & 1L << i) != 0)) {
                    for (int part : animations.get(i).touched) {
                        idled[part] = idle;
                    }
                }
            }
        }
        return idled;
    }

    private static long rootedLoops(List<DisplayAnimation> animations) {
        long loops = 0;
        for (int i = 0; i < animations.size() && i < 64; i++) {
            if (animations.get(i).trigger == DisplayAnimation.Trigger.LOOP && animations.get(i).rooted) {
                loops |= 1L << i;
            }
        }
        return loops;
    }

    /**
     * Whether a loop says something its model does not say at rest: it shows and hides texts (the lines of a character,
     * one after the other), and its file gives it no {@code distance}, which would hold it still for those who stand
     * further. At rest, all its lines would show together, or none. The other loops only bring the model to life: without
     * them it is still what it shows.
     *
     * @param distance its {@code distance}, 0 for none
     */
    static boolean carriesContent(double distance, DisplayAnimation.Frame[] frames, List<Element> elements) {
        for (int f = 0; distance <= 0 && f < frames.length; f++) {
            for (int i = 0; i < frames[f].parts().length; i++) {
                Element element = elements.get(frames[f].parts()[i]);
                Transformation target = frames[f].targets()[i];
                if (isText(element) && (target == null || isLegible(element, target) != isLegible(element, element.transformation()))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * How thick, in front of its origin, a text is taken to be (see {@link #shape}): what nothing else is.
     */
    private static final float TEXT_THICKNESS = 0.1f;

    private static boolean isText(Element element) {
        return element.shape() != null && !element.block() && element.shape()[5] == TEXT_THICKNESS;
    }

    /**
     * Whether a text shows in a pose, rather than being scaled down out of sight (see {@link #SHOWS_NOTHING}).
     */
    private static boolean isLegible(Element text, Transformation pose) {
        org.joml.Vector3f scale = pose.getScale();
        float[] shape = text.shape();
        return Math.min(Math.abs(scale.x) * (shape[3] - shape[0]), Math.abs(scale.y) * (shape[4] - shape[1])) >= SHOWS_NOTHING;
    }

    private static float rootReach(List<DisplayAnimation> animations) {
        float reach = 0f;
        for (DisplayAnimation animation : animations) {
            for (DisplayAnimation.Frame frame : animation.frames) {
                if (frame.root() != null) {
                    reach = Math.max(reach, frame.root().length());
                }
            }
        }
        return reach;
    }

    private static int carrierGlide(List<DisplayAnimation> animations) {
        // the loops first: they play all the time
        for (boolean loops : new boolean[]{true, false}) {
            for (DisplayAnimation animation : animations) {
                if (animation.rooted && (animation.trigger == DisplayAnimation.Trigger.LOOP) == loops) {
                    for (DisplayAnimation.Frame frame : animation.frames) {
                        if (frame.root() != null) {
                            return frame.glide();
                        }
                    }
                }
            }
        }
        return 0;
    }

    /**
     * Whether the model is shown on a carrier that its {@code root} frames move.
     */
    boolean hasCarrier() {
        return this.carried != null;
    }

    /**
     * Whether an entity of the model rides its carrier.
     */
    boolean carried(int part) {
        return this.carried != null && this.carried[part];
    }

    private static int attentionChunks(List<DisplayAnimation> animations, int[] approaches, LookAt lookAt) {
        double reach = 0;
        for (int index : approaches) {
            reach = Math.max(reach, animations.get(index).radius);
        }
        if (lookAt != null) {
            // the pivot may stand to the side of the block: as far as the model is wide, and some more for its size
            reach = Math.max(reach, lookAt.radius + 2 * Math.hypot(lookAt.pivot.x, lookAt.pivot.z));
        }
        for (DisplayAnimation animation : animations) {
            if (animation.distance > 0) {
                reach = Math.max(reach, animation.distance + LOOP_LEEWAY);
            }
        }
        return (int) Math.ceil((reach + 2) / 16) + 1;
    }

    private static long slowLoops(List<DisplayAnimation> animations) {
        long loops = 0;
        for (int i = 0; i < Math.min(64, animations.size()); i++) {
            DisplayAnimation animation = animations.get(i);
            for (DisplayAnimation.Frame frame : animation.frames) {
                if (animation.trigger == DisplayAnimation.Trigger.LOOP && frame.over() > CurveFitter.LONGEST) {
                    loops |= 1L << i;
                }
            }
        }
        return loops;
    }

    private static long distanceLoops(List<DisplayAnimation> animations, boolean rootedOnly) {
        long loops = 0;
        for (int i = 0; i < animations.size() && i < 64; i++) {
            DisplayAnimation animation = animations.get(i);
            if (animation.distance > 0 && (!rootedOnly || animation.rooted)) {
                loops |= 1L << i;
            }
        }
        return loops;
    }

    /**
     * For each entity, whether it moves in some pose, one loop moves it, and no turn towards a player does (those packets
     * set its translation and rotation whatever its frames last gave it).
     *
     * @param alone whether no other animation may move it either
     */
    private static boolean[] loopParts(List<DisplayAnimation> animations, byte[] varying, LookAt lookAt, int parts, boolean alone) {
        int[] loops = new int[parts];
        int[] others = new int[parts];
        for (DisplayAnimation animation : animations) {
            for (int part : animation.touched) {
                (animation.trigger == DisplayAnimation.Trigger.LOOP ? loops : others)[part]++;
            }
        }
        boolean[] out = new boolean[parts];
        for (int part = 0; part < parts; part++) {
            out[part] = loops[part] == 1 && (!alone || others[part] == 0) && varying[part] != 0 && (lookAt == null || !lookAt.turns(part));
        }
        return out;
    }

    /**
     * What each frame of each loop sends each part it moves ({@link #deltas}), null when no part gets less than all.
     */
    private static byte[][][] deltas(NmsBridge nms, List<DisplayAnimation> animations, byte[] varying, boolean[] deltaParts, boolean[] loopParts) {
        if (!me.general_breddok.blockdisplaycreator.file.config.value.BooleanConfigValue.ANIMATION_FRAME_DELTAS || !nms.canAnimate()) {
            return null;
        }
        boolean any = false;
        for (boolean part : loopParts) {
            any |= part;
        }
        if (!any) {
            return null;
        }
        byte[][][] out = new byte[animations.size()][][];
        for (int a = 0; a < out.length; a++) {
            DisplayAnimation animation = animations.get(a);
            if (animation.trigger == DisplayAnimation.Trigger.LOOP) {
                out[a] = deltas(nms, animation, varying, deltaParts, loopParts);
            }
        }
        return out;
    }

    private static byte[][] deltas(NmsBridge nms, DisplayAnimation loop, byte[] varying, boolean[] deltaParts, boolean[] loopParts) {
        DisplayAnimation.Frame[] frames = loop.frames;
        byte[][] masks = new byte[frames.length][];
        for (int f = 0; f < frames.length; f++) {
            masks[f] = new byte[frames[f].parts().length];
        }
        for (int part = 0; part < deltaParts.length; part++) {
            // the frames that move the part, and its place in each
            List<int[]> moves = new ArrayList<>();
            for (int f = 0; f < frames.length; f++) {
                for (int i = 0; i < frames[f].parts().length; i++) {
                    if (frames[f].parts()[i] == part) {
                        moves.add(new int[]{f, i});
                    }
                }
            }
            int whole = varying[part] | DURATION;
            if (!loopParts[part]) {
                moves.forEach(move -> masks[move[0]][move[1]] = (byte) whole);
                continue;
            }
            int[] at = new int[moves.size()];
            int[] over = new int[moves.size()];
            for (int m = 0; m < at.length; m++) {
                DisplayAnimation.Frame frame = frames[moves.get(m)[0]];
                at[m] = frame.at();
                over[m] = frame.over();
            }
            byte[] sent = deltas(at, over, loop.duration, varying[part], (before, after) -> nms.changedFields(
                    frames[moves.get(before)[0]].moving()[moves.get(before)[1]], frames[moves.get(after)[0]].moving()[moves.get(after)[1]]) & whole);
            for (int m = 0; m < sent.length; m++) {
                boolean held = sent[m] == HELD || sent[m] == HELD_UNEVEN;
                // a part other animations move is sent all or nothing: whole frames count on nothing the clients hold
                masks[moves.get(m)[0]][moves.get(m)[1]] = deltaParts[part] ? sent[m] : held ? HELD : (byte) whole;
            }
        }
        return masks;
    }

    /**
     * What the frames of a loop that move one part send it, in their order (see {@link #deltas}).
     * <p>
     * A frame that changes nothing of the pose is left out once the one before it has brought the part there: the clients
     * draw it at that pose already. While it is still on its way the frame goes, since it slows it down.
     *
     * @param at      the tick each of these frames starts at
     * @param over    the ticks each takes
     * @param round   the length of the loop, in ticks
     * @param varying the fields of the pose the part ever changes, never none
     * @param changed the fields, the duration included, in which one of these frames differs from another
     */
    static byte[] deltas(int[] at, int[] over, int round, int varying, java.util.function.IntBinaryOperator changed) {
        int frames = at.length;
        byte[] sent = new byte[frames];
        // the last frame the clients were sent: the last of all before the first round, known once a round is done
        int last = frames - 1;
        for (int turn = 0; turn < 2; turn++) {
            for (int f = 0; f < frames; f++) {
                int mask = changed.applyAsInt(last, f);
                if ((mask & WHOLE_POSE) == 0) {
                    int arrival = at[last] + over[last] - (last >= f ? round : 0);
                    if (arrival <= at[f]) {
                        sent[f] = (mask & DURATION) == 0 ? HELD : HELD_UNEVEN;
                        continue;
                    }
                    // a client works out where it interpolates from when a field of the pose is written: one goes
                    mask |= Integer.lowestOneBit(varying);
                }
                sent[f] = (byte) mask;
                last = f;
            }
        }
        return sent;
    }

    private static boolean[] looped(List<DisplayAnimation> animations, int parts) {
        boolean[] looped = new boolean[parts];
        for (DisplayAnimation animation : animations) {
            if (animation.trigger == DisplayAnimation.Trigger.LOOP) {
                for (int part : animation.touched) {
                    looped[part] = true;
                }
            }
        }
        return looped;
    }

    private static int[] approaches(List<DisplayAnimation> animations) {
        return java.util.stream.IntStream.range(0, animations.size())
                .filter(i -> animations.get(i).trigger == DisplayAnimation.Trigger.APPROACH).toArray();
    }

    private static org.joml.Vector3f[][] necks(List<DisplayAnimation> animations, LookAt lookAt, boolean[] composes) {
        org.joml.Vector3f[][] necks = new org.joml.Vector3f[animations.size()][];
        for (int a = 0; composes != null && a < necks.length; a++) {
            DisplayAnimation animation = animations.get(a);
            necks[a] = composes[a] ? lookAt.necks(animation.frames, animation.trigger == DisplayAnimation.Trigger.LOOP, animation.duration) : null;
        }
        return necks;
    }

    /**
     * Where the neck of the {@code look-at} is once a frame of an animation that keeps its parts looking has them in place.
     */
    org.joml.Vector3f neck(int animation, int frame) {
        return neck(this.necks, this.lookAt, animation, frame);
    }

    private static org.joml.Vector3f neck(org.joml.Vector3f[][] necks, LookAt lookAt, int animation, int frame) {
        return necks[animation] == null || necks[animation][frame] == null ? lookAt.pivot : necks[animation][frame];
    }

    private static boolean[] movesLook(List<DisplayAnimation> animations, LookAt lookAt) {
        if (lookAt == null) {
            return null;
        }
        boolean[] moves = new boolean[animations.size()];
        for (int i = 0; i < moves.length; i++) {
            moves[i] = animations.get(i).moves(lookAt.parts);
        }
        return moves;
    }

    /**
     * For each animation moving parts of the {@code look-at}, whether they keep looking at the player while it plays:
     * its {@code look-at}, or else for one that only shows, hides or sizes them (a blink: see {@link #onlySizes}) and for
     * the loops when the {@code look-at} has {@code loop: true}. The others leave the player while they play: an
     * animation that turns those parts makes them look elsewhere (a scene: the head looks at a map), and a loop without
     * {@code loop: true} is not sent for them to a player they look at.
     *
     * @return null without a {@code look-at}
     */
    static boolean[] composesLook(List<DisplayAnimation> animations, LookAt lookAt, List<Element> elements) {
        if (lookAt == null) {
            return null;
        }
        boolean[] composes = new boolean[animations.size()];
        for (int i = 0; i < composes.length; i++) {
            DisplayAnimation animation = animations.get(i);
            if (!animation.moves(lookAt.parts)) {
                continue;
            }
            composes[i] = animation.lookAt != null ? animation.lookAt
                    : animation.trigger == DisplayAnimation.Trigger.LOOP && lookAt.keepsLoop || onlySizes(animation, lookAt, elements);
        }
        return composes;
    }

    /**
     * Whether the frames of an animation only show, hide or size the parts of the {@code look-at} they move: each pose
     * keeps the rotations of the part at rest, and its translation unless its size changes too (a part sized around a
     * point of its own moves with it). A frame taking a part back to rest counts too.
     */
    private static boolean onlySizes(DisplayAnimation animation, LookAt lookAt, List<Element> elements) {
        for (DisplayAnimation.Frame frame : animation.frames) {
            for (int i = 0; i < frame.parts().length; i++) {
                int part = frame.parts()[i];
                if (!lookAt.turns(part)) {
                    continue;
                }
                Transformation target = frame.targets()[i];
                if (target == null) {
                    return false;
                }
                Transformation rest = elements.get(part).transformation();
                if (!sameTurn(rest.getLeftRotation(), target.getLeftRotation()) || !sameTurn(rest.getRightRotation(), target.getRightRotation())) {
                    return false;
                }
                if (near(rest.getScale(), target.getScale(), 1.0E-5f) && !near(rest.getTranslation(), target.getTranslation(), 1.0E-4f)) {
                    // moved, not sized
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether two rotations turn the same way, to a fifth of a degree (a matrix the server split gives back a rotation
     * a little off, or its opposite quaternion).
     */
    private static boolean sameTurn(org.joml.Quaternionfc a, org.joml.Quaternionfc b) {
        double dot = a.x() * b.x() + a.y() * b.y() + a.z() * b.z() + a.w() * b.w();
        double norms = Math.sqrt((a.lengthSquared()) * (b.lengthSquared()));
        return norms > 0 && Math.abs(dot) / norms > 1 - 2.0E-6;
    }

    private static boolean near(org.joml.Vector3fc a, org.joml.Vector3fc b, float most) {
        return Math.abs(a.x() - b.x()) <= most && Math.abs(a.y() - b.y()) <= most && Math.abs(a.z() - b.z()) <= most;
    }

    /**
     * The loops (bit i for the animation i, the first 64) moving parts of the {@code look-at} that keep them looking, or
     * those that do not.
     */
    private static long lookLoops(List<DisplayAnimation> animations, boolean[] moves, boolean[] composes, boolean looking) {
        long loops = 0;
        for (int i = 0; moves != null && composes != null && i < animations.size() && i < 64 && i < composes.length; i++) {
            if (animations.get(i).trigger == DisplayAnimation.Trigger.LOOP && moves[i] && composes[i] == looking) {
                loops |= 1L << i;
            }
        }
        return loops;
    }

    /**
     * How much higher than the model its carrier stands (see {@link #lift}): the deepest its {@code root} frames take it
     * under its floor, raised to the next 64th of a block with one more, 0 when none goes under it.
     */
    private static float lift(List<DisplayAnimation> animations) {
        float deepest = 0;
        boolean curved = false;
        for (DisplayAnimation animation : animations) {
            for (DisplayAnimation.Frame frame : animation.frames) {
                if (frame.root() != null) {
                    deepest = Math.max(deepest, -frame.root().y);
                    curved |= animation.curved;
                }
            }
        }
        deepest += curved ? CurveFitter.UNDER_FLOOR : 0;
        return deepest > 0 ? (float) Math.ceil(deepest * 64 + 1) / 64f : 0f;
    }

    /**
     * Whether players close by change what the model shows them: it has a {@code look-at}, an {@code approach}
     * animation or a loop with a {@code distance}.
     */
    boolean attentive() {
        return this.lookAt != null || this.approaches.length > 0 || this.distanceLoops != 0;
    }

    /**
     * One display entity of the model.
     *
     * @param type           its server-side entity type
     * @param data           its synced data, as a client receives it
     * @param yaw            the yaw it is summoned with
     * @param pitch          the pitch it is summoned with
     * @param transformation its resting transformation
     * @param block          whether it is a block display, drawn from its corner rather than around its origin
     * @param drawn          whether it shows something: the root of a bdengine model is an empty block display
     * @param shape          what it draws before its transformation, as a box (smallest x, y, z then largest), null
     *                       when that is not known
     * @param billboard      how it turns to face the player: {@link #BILLBOARD_FIXED}, {@link #BILLBOARD_VERTICAL} or
     *                       {@link #BILLBOARD_ALL}
     * @param upright        its synced data when the model stands on its block: with a culling box if it can have one
     * @param sink           how much lower than the model its entity stands when the model stands on its block, in
     *                       blocks of the model, its translation raised as much (0 for none): a client draws a culling box
     *                       from the entity up
     * @param body           what it really draws before its transformation, as a box (smallest x, y, z then largest):
     *                       a flat item (a sunflower, a stick) one pixel thick, a head half a block, where {@code shape}
     *                       takes a whole block for any item so that no culling box ever cuts one
     */
    record Element(Object type, List<?> data, float yaw, float pitch, Transformation transformation, boolean block, boolean drawn,
                   float[] shape, byte billboard, List<?> upright, float sink, float[] body) {
    }

    /**
     * Reads the model of a custom block from what its summon commands create. Nothing of it is bound to a thread.
     *
     * @param elements     the display entities they create, in their order: those of a root after it
     * @param roots        how many commands there are, each creating one
     * @param displayType  gives the entity type of a block display
     * @param animations   the {@code animations} section of its file, or null
     * @param spinSection  the {@code spin} section of its file, or null
     * @param viewDistance how far players are sent it, in blocks, 0 for the world's distance
     * @param viewAbove    how many blocks above it players are sent it, -1 for the view distance
     * @param viewBelow    how many blocks below it players are sent it, -1 for the view distance
     * @param visibleIf    the conditions a player must meet to be sent it, empty for none
     * @param problems     receives what could not be read of its animations
     */
    static DisplayModel read(NmsBridge nms, AbstractCustomBlock definition, List<Element> elements, int roots, java.util.function.Supplier<Object> displayType,
                             ConfigurationSection animations, ConfigurationSection lookAt, ConfigurationSection rootMotion,
                             ConfigurationSection spinSection, int viewDistance,
                             int viewAbove, int viewBelow, List<Condition> visibleIf, List<String> problems) {
        // the root of a summon command is an empty block that carries the others
        long parts = elements.size() - roots;
        long drawn = elements.stream().filter(Element::drawn).count();
        if (drawn * 2 < parts) {
            problems.add("only " + drawn + " of its " + parts + " parts draw something: this version of Minecraft no longer reads its spawn-command as it is written");
        }
        List<DisplayAnimation> read = elements.isEmpty() ? List.of() : List.copyOf(DisplayAnimation.read(animations, elements, nms, problems));
        for (DisplayAnimation animation : read) {
            for (DisplayAnimation.Flash flash : animation.flashes) {
                for (int i = 0; i < flash.parts().length && !flash.hides(); i++) {
                    // drawn for the time of the flash only: a client starts seeing it without its item
                    Element element = elements.get(flash.parts()[i]);
                    List<Object> data = new ArrayList<>(element.data());
                    data.removeAll(flash.there()[i]);
                    elements.set(flash.parts()[i], new Element(element.type(), List.copyOf(data), element.yaw(), element.pitch(), element.transformation(),
                            element.block(), element.drawn(), element.shape(), element.billboard(), element.upright(), element.sink(), element.body()));
                }
            }
        }
        LookAt look = null;
        if (lookAt != null && !elements.isEmpty()) {
            try {
                look = LookAt.read(lookAt, elements);
            } catch (RuntimeException e) {
                // the block is still shown, its parts do not turn
                problems.add("look-at: " + (e instanceof IllegalArgumentException ? e.getMessage() : e.toString()));
            }
        }
        byte[] varying = varying(elements, read);
        if (look != null) {
            // a turn moves a part around the pivot: its translation and its left rotation change
            for (int part : look.parts) {
                varying[part] |= TRANSLATION | LEFT_ROTATION;
            }
        }
        boolean[] carried = null;
        Object carrierType = null;
        if (read.stream().anyMatch(animation -> animation.rooted)) {
            if (!nms.canCarry()) {
                problems.add("frames with a root are left out: this server cannot seat display entities on another one");
                read = read.stream().map(DisplayAnimation::withoutRoot).toList();
            } else {
                carried = new boolean[elements.size()];
                java.util.Arrays.fill(carried, true);
                Object exclude = rootMotion == null ? null : rootMotion.get("exclude");
                if (exclude != null) {
                    try {
                        for (int part : DisplayAnimation.parts(exclude, elements.size())) {
                            carried[part] = false;
                        }
                    } catch (IllegalArgumentException e) {
                        problems.add("root-motion.exclude: " + e.getMessage() + "; every part moves with the model");
                    }
                }
                carrierType = displayType.get();
            }
        } else if (rootMotion != null) {
            problems.add("root-motion has no use: no frame of its animations has a root");
        }
        boolean[] composes = composesLook(read, look, elements);
        float lift = carried == null ? 0f : lift(read);
        float[] filled = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        Spin spin = spin(nms, spinSection, elements, read, look, carried, problems);
        List<Element> boxed = List.copyOf(withCullingBox(nms, elements, read, look, composes, carried, lift, spin, filled));
        return new DisplayModel(definition, boxed, read, viewDistance, viewAbove,
                viewBelow, visibleIf, varying, look, composes, carried, carrierType, lift, spin, elements.isEmpty() ? null : filled(filled, boxed, read, spin), nms);
    }

    /**
     * The {@code spin} of the file of a block, or null when it has none or it cannot be read (said in problems).
     */
    private static Spin spin(NmsBridge nms, ConfigurationSection section, List<Element> elements, List<DisplayAnimation> animations, @Nullable LookAt look,
                             boolean @Nullable [] carried, List<String> problems) {
        if (section == null || elements.isEmpty()) {
            return null;
        }
        if (!nms.canSpin()) {
            problems.add("spin is left out: this server cannot turn display entities shown through packets");
            return null;
        }
        try {
            boolean[] moved = carried == null ? new boolean[elements.size()] : carried.clone();
            for (DisplayAnimation animation : animations) {
                for (int part : animation.touched) {
                    moved[part] = true;
                }
            }
            for (int part = 0; look != null && part < moved.length; part++) {
                moved[part] |= look.turns(part);
            }
            return Spin.read(section, elements, moved);
        } catch (RuntimeException e) {
            // the block is still shown, its parts do not turn
            problems.add("spin: " + (e instanceof IllegalArgumentException ? e.getMessage() : e.toString()));
            return null;
        }
    }

    /**
     * Below this, two numbers of a pose are taken to be the same: a millionth of a block, of a scale or of a
     * component of a rotation, which no client can draw.
     */
    private static final float SAME = 1.0E-6f;

    /**
     * Which fields of its transformation each entity of a model changes, in any pose of any of its animations: a
     * field that keeps its resting value in all of them is the same in every pose packet the plugin sends the entity
     * (the size of a block and the raise of a lowered entity apply to every packet alike, and a change of size sends
     * every entity its whole rest pose again).
     * <p>
     * A client keeps the fields of a display entity it is not sent, and starts its interpolation again whenever it is
     * sent the start of one: the frames send the start, the duration and the changing fields only, and a part that
     * never changes gets no frame at all. A pose the server could not split marks every field.
     */
    static byte[] varying(List<Element> elements, List<DisplayAnimation> animations) {
        byte[] varying = new byte[elements.size()];
        for (DisplayAnimation animation : animations) {
            for (DisplayAnimation.Frame frame : animation.frames) {
                for (int i = 0; i < frame.parts().length; i++) {
                    int part = frame.parts()[i];
                    Transformation rest = elements.get(part).transformation();
                    Transformation target = frame.targets()[i];
                    if (target == null) {
                        varying[part] = WHOLE_POSE;
                        continue;
                    }
                    if (!same(rest.getTranslation(), target.getTranslation())) {
                        varying[part] |= TRANSLATION;
                    }
                    if (!same(rest.getScale(), target.getScale())) {
                        varying[part] |= SCALE;
                    }
                    if (!same(rest.getLeftRotation(), target.getLeftRotation())) {
                        varying[part] |= LEFT_ROTATION;
                    }
                    if (!same(rest.getRightRotation(), target.getRightRotation())) {
                        varying[part] |= RIGHT_ROTATION;
                    }
                }
            }
        }
        return varying;
    }

    private static boolean same(org.joml.Vector3fc a, org.joml.Vector3fc b) {
        return Math.abs(a.x() - b.x()) <= SAME && Math.abs(a.y() - b.y()) <= SAME && Math.abs(a.z() - b.z()) <= SAME;
    }

    private static boolean same(org.joml.Quaternionfc a, org.joml.Quaternionfc b) {
        return Math.abs(a.x() - b.x()) <= SAME && Math.abs(a.y() - b.y()) <= SAME && Math.abs(a.z() - b.z()) <= SAME
                && Math.abs(a.w() - b.w()) <= SAME;
    }

    /**
     * Whether only the players who meet its {@code display.visible-if} are sent the model.
     */
    boolean conditional() {
        return !this.visibleIf.isEmpty();
    }

    /**
     * How far what the model draws reaches at rest: its radius around the vertical axis, then its height above the
     * floor, in blocks.
     */
    float[] extent() {
        float radius = 0;
        float top = 0;
        org.joml.Vector3f corner = new org.joml.Vector3f();
        for (Element element : this.elements) {
            if (!element.drawn()) {
                continue;
            }
            Transformation rest = element.transformation();
            org.joml.Matrix4f matrix = new org.joml.Matrix4f().translate(rest.getTranslation()).rotate(rest.getLeftRotation())
                    .scale(rest.getScale()).rotate(rest.getRightRotation());
            float low = element.block() ? 0f : -0.5f;
            float high = element.block() ? 1f : 0.5f;
            for (int i = 0; i < 8; i++) {
                matrix.transformPosition(corner.set((i & 1) == 0 ? low : high, (i & 2) == 0 ? low : high, (i & 4) == 0 ? low : high));
                radius = Math.max(radius, (float) Math.sqrt(corner.x * corner.x + corner.z * corner.z));
                top = Math.max(top, corner.y);
            }
        }
        return new float[]{radius, top};
    }

    private float[] bounds;
    private final float @Nullable [] filled;
    /**
     * For each part, the view range it is drawn with (how far, in 64 blocks, a client draws it), -1 for one that is not to be hidden
     * behind walls: it draws nothing, or it is made to be seen through them (an outline, a text shown through blocks).
     */
    final float[] viewRanges;

    private static float[] viewRanges(NmsBridge nms, List<Element> elements) {
        float[] ranges = new float[elements.size()];
        for (int i = 0; i < ranges.length; i++) {
            Element element = elements.get(i);
            ranges[i] = !element.drawn() || nms.showsThroughWalls(element.data()) ? -1f : nms.viewRange(element.data());
        }
        return ranges;
    }

    /**
     * The box that holds what the model draws at rest: its smallest corner, then its largest (x, y, z each), in
     * blocks around the entity. All zero for a model that draws nothing.
     * <p>
     * Each part counts for what it really draws (see {@link Element#body()}): a flat item stretched along its
     * thickness (a stem made of a sunflower stretched twelve times) still reaches only a pixel's width, where a whole
     * block would reach six blocks away.
     */
    float[] bounds() {
        if (this.bounds == null) {
            float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            org.joml.Vector3f corner = new org.joml.Vector3f();
            boolean any = false;
            for (Element element : this.elements) {
                if (!element.drawn()) {
                    continue;
                }
                Transformation rest = element.transformation();
                org.joml.Matrix4f matrix = new org.joml.Matrix4f().translate(rest.getTranslation()).rotate(rest.getLeftRotation())
                        .scale(rest.getScale()).rotate(rest.getRightRotation());
                float[] body = element.body();
                for (int i = 0; i < 8; i++) {
                    matrix.transformPosition(corner.set((i & 1) == 0 ? body[0] : body[3], (i & 2) == 0 ? body[1] : body[4], (i & 4) == 0 ? body[2] : body[5]));
                    box[0] = Math.min(box[0], corner.x);
                    box[1] = Math.min(box[1], corner.y);
                    box[2] = Math.min(box[2], corner.z);
                    box[3] = Math.max(box[3], corner.x);
                    box[4] = Math.max(box[4], corner.y);
                    box[5] = Math.max(box[5], corner.z);
                    any = true;
                }
            }
            this.bounds = any ? box : new float[6];
        }
        return this.bounds;
    }

    /**
     * The middle of {@link #bounds()}: where an operator's tool is shown and what the block turns around.
     */
    org.joml.Vector3d centre() {
        float[] b = bounds();
        return new org.joml.Vector3d((b[0] + b[3]) / 2.0, (b[1] + b[4]) / 2.0, (b[2] + b[5]) / 2.0);
    }

    /**
     * For each part, what takes a point of the model back into the part's own box (its resting pose undone), null for a
     * part that draws nothing or is flattened to nothing. Worked out the first time the model is aimed at.
     */
    private org.joml.Matrix4d[] partInverses;
    private double boundsRadius = -1;

    /**
     * How far from the entity the box of {@link #bounds()} reaches at most, in blocks at the size the file gives.
     */
    double boundsRadius() {
        if (this.boundsRadius < 0) {
            float[] b = bounds();
            double most = 0;
            for (int i = 0; i < 8; i++) {
                double x = (i & 1) == 0 ? b[0] : b[3];
                double y = (i & 2) == 0 ? b[1] : b[4];
                double z = (i & 4) == 0 ? b[2] : b[5];
                most = Math.max(most, x * x + y * y + z * z);
            }
            this.boundsRadius = Math.sqrt(most);
        }
        return this.boundsRadius;
    }

    /**
     * How far along a line, in the model's own axes at the size its file gives, the first part the line meets is
     * entered: each part counts for what it really draws at rest (see {@link Element#body()}), so a line that only
     * passes between the parts meets nothing. -1 when it meets none before a distance.
     *
     * @param start  where the line starts
     * @param step   where it goes for each block it runs in the world
     * @param within the distance beyond which nothing counts
     */
    double hit(org.joml.Vector3d start, org.joml.Vector3d step, double within) {
        if (this.partInverses == null) {
            org.joml.Matrix4d[] inverses = new org.joml.Matrix4d[this.elements.size()];
            for (int i = 0; i < inverses.length; i++) {
                Element element = this.elements.get(i);
                if (!element.drawn() || element.body() == null) {
                    continue;
                }
                Transformation rest = element.transformation();
                org.joml.Vector3f t = rest.getTranslation();
                org.joml.Vector3f s = rest.getScale();
                org.joml.Quaternionf left = rest.getLeftRotation();
                org.joml.Quaternionf right = rest.getRightRotation();
                org.joml.Matrix4d matrix = new org.joml.Matrix4d().translate(t.x, t.y, t.z)
                        .rotate(new org.joml.Quaterniond(left.x, left.y, left.z, left.w)).scale(s.x, s.y, s.z)
                        .rotate(new org.joml.Quaterniond(right.x, right.y, right.z, right.w));
                if (Math.abs(matrix.determinant()) > 1.0E-12) {
                    inverses[i] = matrix.invert();
                }
            }
            this.partInverses = inverses;
        }
        double nearest = within;
        boolean met = false;
        org.joml.Vector3d from = new org.joml.Vector3d();
        org.joml.Vector3d along = new org.joml.Vector3d();
        for (int i = 0; i < this.partInverses.length; i++) {
            org.joml.Matrix4d inverse = this.partInverses[i];
            if (inverse == null) {
                continue;
            }
            inverse.transformPosition(start, from);
            inverse.transformDirection(step, along);
            double at = enters(from, along, this.elements.get(i).body());
            if (at >= 0 && at < nearest) {
                nearest = at;
                met = true;
            }
        }
        return met ? nearest : -1;
    }

    /**
     * Where a line (start + t × step, t from 0) enters a straight box (smallest x, y, z then largest), or -1.
     */
    static double enters(org.joml.Vector3d start, org.joml.Vector3d step, float[] box) {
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
     * Steps a pose change is looked at in, on the way the clients draw it, when an animated model gets its box.
     */
    private static final int INTERPOLATION_STEPS = 8;

    /**
     * Steps the half turn of a part of a wheel is looked at in when it gets its box.
     */
    private static final int WHEEL_STEPS = 24;

    /**
     * How far under its base a part may be lowered so that its box holds it: past that, it stays drawn at all times.
     */
    private static final float MAX_SINK = 32f;

    /**
     * A display entity without a culling box is drawn whenever it is in range, even behind the player. Each entity
     * of a model standing on its block gets its own box: a cylinder around the vertical axis of the model, from its
     * base to the top of what the entity draws, with some room, holding it at rest, in every pose of its animations
     * and on the way between them, as the clients draw it.
     * <p>
     * A client draws a box from the entity up only. A part that goes further under the base than the half block of
     * room clients add is lowered by its {@link Element#sink() sink}: its entity stands that much lower and its
     * translation is raised as much, so that it is drawn at the same place (see {@link PlacedDisplay}).
     * <p>
     * Texts are boxed by the size their text can take at most, parts turning on themselves to face the player
     * (billboard {@code vertical}) by their cylinder, which they do not leave; parts facing the player on every axis
     * by the sphere they turn in. An entity whose pose cannot be followed keeps being drawn at all times.
     *
     * @param composes for each animation, whether it keeps the parts of the {@code look-at} looking at the player: their
     *                 poses in it are turned too
     * @param lift     how much higher the carrier stands than the model: the parts riding it are drawn that much lower
     *                 than their entity
     * @param spin     its parts turning on and on, null for none
     * @param filled   receives the box that holds all the parts in all their poses (see {@link #filled()}); its first number is not
     *                 one when the poses of a part cannot be followed
     */
    private static List<Element> withCullingBox(NmsBridge nms, List<Element> elements, List<DisplayAnimation> animations, LookAt lookAt,
                                                boolean[] composes, boolean[] carried, float lift, @Nullable Spin spin, float[] filled) {
        List<Element> boxed = new ArrayList<>(elements.size());
        org.joml.Vector3f[][] necks = necks(animations, lookAt, composes);
        for (int part = 0; part < elements.size(); part++) {
            Element element = elements.get(part);
            if (!element.drawn() || element.shape() == null) {
                boxed.add(element);
                continue;
            }
            // radius around the vertical axis, height of the top, height of the bottom
            float[] reach = {0, -Float.MAX_VALUE, Float.MAX_VALUE};
            boolean followed = true;
            reach(element, element.transformation(), reach);
            filled(element, element.transformation(), filled);
            if (spin != null && spin.wheel() && spin.turns(part)) {
                // the half turn it goes through before its twin takes its place
                float[] range = spin.range(spin.late(part));
                for (int step = 0; step <= WHEEL_STEPS; step++) {
                    Transformation turned = Spin.turned(element.transformation(), Spin.turn(spin.axis, range[0] + (range[1] - range[0]) * step / WHEEL_STEPS));
                    reach(element, turned, reach);
                    filled(element, turned, filled);
                }
                float[] box = wheelBox(reach);
                boxed.add(new Element(element.type(), element.data(), element.yaw(), element.pitch(), element.transformation(), element.block(),
                        element.drawn(), element.shape(), element.billboard(), nms.withCullingBox(element.data(), box[0], box[1]), 0f, element.body()));
                continue;
            }
            if (spin != null && spin.swings() && spin.turns(part)) {
                // from one end of the swing to the other, around the entity that stands at the pivot
                float[] around = {0, -Float.MAX_VALUE, Float.MAX_VALUE};
                for (int step = -WHEEL_STEPS; step <= WHEEL_STEPS; step++) {
                    Transformation hung = spin.swung(element.transformation(), spin.swing * step / WHEEL_STEPS);
                    reach(element, hung, around);
                    filled(element, spin.pivot == null ? hung : new Transformation(new org.joml.Vector3f(hung.getTranslation()).add(spin.pivot), hung.getLeftRotation(),
                            hung.getScale(), hung.getRightRotation()), filled);
                }
                float[] box = cullingBox(around, nms.canAnimate());
                boxed.add(box == null ? element : new Element(element.type(), element.data(), element.yaw(), element.pitch(), element.transformation(), element.block(),
                        element.drawn(), element.shape(), element.billboard(), nms.withCullingBox(element.data(), box[0], box[1]), box[2], element.body()));
                continue;
            }
            if (lookAt != null && lookAt.turns(part)) {
                // the turns towards the players: as far as they go each way, and on the way
                List<Transformation> bases = new ArrayList<>();
                List<org.joml.Vector3f> around = new ArrayList<>();
                bases.add(element.transformation());
                around.add(lookAt.pivot);
                // turned from each pose the animations that keep it looking give it too
                for (int a = 0; composes != null && a < animations.size(); a++) {
                    if (!composes[a]) {
                        continue;
                    }
                    DisplayAnimation.Frame[] frames = animations.get(a).frames;
                    for (int f = 0; f < frames.length; f++) {
                        int i = java.util.Arrays.binarySearch(frames[f].parts(), part);
                        if (i >= 0 && frames[f].targets()[i] != null) {
                            bases.add(frames[f].targets()[i]);
                            around.add(neck(necks, lookAt, a, f));
                        }
                    }
                }
                for (int b = 0; b < bases.size(); b++) {
                    for (int yaw = -2; yaw <= 2; yaw++) {
                        for (int pitch = -2; pitch <= 2; pitch++) {
                            Transformation turned = LookAt.turned(bases.get(b), lookAt.turn(lookAt.maxYaw * yaw / 2f, lookAt.maxPitch * pitch / 2f), around.get(b));
                            reach(element, turned, reach);
                            filled(element, turned, filled);
                        }
                    }
                }
            }
            for (DisplayAnimation animation : animations) {
                // the poses the part goes through, in their order: rest, those of its frames, rest again
                List<Transformation> path = new ArrayList<>();
                path.add(element.transformation());
                for (DisplayAnimation.Frame frame : animation.frames) {
                    for (int i = 0; i < frame.parts().length; i++) {
                        if (frame.parts()[i] == part) {
                            if (frame.targets()[i] == null) {
                                followed = false;
                            }
                            path.add(frame.targets()[i]);
                        }
                    }
                }
                if (!followed) {
                    break;
                }
                if (path.size() == 1) {
                    continue;
                }
                path.add(element.transformation());
                if (animation.trigger == DisplayAnimation.Trigger.LOOP) {
                    // a new round starts from where the last one left the part
                    path.add(path.get(path.size() - 2));
                    path.add(path.get(1));
                }
                for (int i = 1; i < path.size(); i++) {
                    for (int step = 1; step <= INTERPOLATION_STEPS; step++) {
                        Transformation passed = between(path.get(i - 1), path.get(i), step / (float) INTERPOLATION_STEPS);
                        reach(element, passed, reach);
                        filled(element, passed, filled);
                    }
                }
            }
            if (!followed) {
                filled[0] = Float.NaN;
            }
            // a part riding the carrier stands where it stands: it cannot be lowered; it is drawn as much lower than its entity as
            // the carrier stands higher than the model
            boolean riding = carried != null && carried[part];
            if (riding && lift > 0) {
                reach[1] -= lift;
                reach[2] -= lift;
            }
            float[] box = followed ? cullingBox(reach, nms.canAnimate() && !riding) : null;
            if (box == null) {
                boxed.add(element);
                continue;
            }
            boxed.add(new Element(element.type(), element.data(), element.yaw(), element.pitch(), element.transformation(), element.block(),
                    element.drawn(), element.shape(), element.billboard(), nms.withCullingBox(element.data(), box[0], box[1]), box[2], element.body()));
        }
        return boxed;
    }

    /**
     * How far above its entity a part may go for a box that hangs under it: within the half block of room clients add all around.
     */
    private static final float ROOM = 0.4f;

    /**
     * The box out of which a client stops drawing a part: its width, its height, and how much lower than the block the entity stands for it.
     * Null when none holds the part: it goes both above and under an entity that cannot be lowered.
     * <p>
     * A client draws the box from the entity up. A part that goes under it is lowered, with what little is left covered by the room given
     * all around. When it cannot be, or is too thin to come out above its entity, the box hangs: the client puts the two ends of a height in
     * order, so one below zero goes down from the entity.
     *
     * @param reach  the radius of what the part draws around the vertical axis of its entity, the height of its top and that of its bottom
     * @param lowers whether the entity can stand lower than the block
     */
    static float @Nullable [] cullingBox(float[] reach, boolean lowers) {
        float width = reach[0] * 2.2f + 1.5f;
        float sink = reach[2] < -0.5f ? (float) Math.ceil((-reach[2] - 0.5f) * 16f + 1f) / 16f : 0f;
        float top = reach[1] + sink;
        if (top > 0 && sink <= MAX_SINK && (sink == 0 || lowers)) {
            return new float[]{width, top * 1.1f + 0.75f, sink};
        }
        return reach[1] <= ROOM ? new float[]{width, reach[2] * 1.1f - 0.75f, 0f} : null;
    }

    /**
     * The same for a part of a wheel: its entity stands on the axis and cannot be lowered. The part goes from one side to the other over the
     * axis or under it, and the box goes the same way. When it lies flat, what is left on the other side of the axis is only drawn while
     * the box is in sight: the edge of the screen has to pass right there for it to be missed.
     */
    static float[] wheelBox(float[] reach) {
        return new float[]{reach[0] * 2.2f + 1.5f, reach[1] + reach[2] >= 0 ? reach[1] * 1.1f + 0.75f : reach[2] * 1.1f - 0.75f};
    }

    /**
     * The same for the parts of a block that does not stand upright (hung on a wall, tipped): a box that holds all the block draws,
     * whichever way it is turned. Its width and its height for the size of the file, null when none holds it.
     *
     * @param filled the box of what the model draws (see {@link #filled()})
     * @param pitch  how the block is tipped, in degrees
     * @param size   what its size is multiplied by
     * @param lift   how much further along the axis of the model the entity of the part stands, in blocks of the world
     */
    static float @Nullable [] hungBox(float[] filled, double pitch, double size, double lift) {
        org.joml.Quaterniond tipped = PlacedDisplay.orientation(0, pitch);
        double aside = 0;
        double top = -Double.MAX_VALUE;
        double bottom = Double.MAX_VALUE;
        org.joml.Vector3d corner = new org.joml.Vector3d();
        for (int i = 0; i < 8; i++) {
            tipped.transform(corner.set(filled[(i & 1) == 0 ? 0 : 3], filled[(i & 2) == 0 ? 1 : 4], filled[(i & 4) == 0 ? 2 : 5]).mul(size));
            aside = Math.max(aside, Math.hypot(corner.x, corner.z));
            top = Math.max(top, corner.y);
            bottom = Math.min(bottom, corner.y);
        }
        float[] box = cullingBox(new float[]{(float) (aside + lift), (float) (top + lift), (float) (bottom - lift)}, false);
        // multiplied by the size of the block afterwards, unlike the room a client gives all around
        return box == null ? null : new float[]{(float) (box[0] / size), (float) (box[1] / size)};
    }

    /**
     * The box that holds what the model draws, at rest and all along its animations: its smallest corner, then its largest (x, y, z
     * each), in blocks around the entity. Null when it cannot be known: a part whose poses cannot be followed, or summoned turned another
     * way than the others.
     */
    float @Nullable [] filled() {
        return this.filled;
    }

    /**
     * Widens the box of all that a model draws to hold a part in a pose, as it is really drawn (see {@link Element#body()}).
     */
    private static void filled(Element element, Transformation pose, float[] box) {
        org.joml.Matrix4f matrix = new org.joml.Matrix4f().translate(pose.getTranslation()).rotate(pose.getLeftRotation())
                .scale(pose.getScale()).rotate(pose.getRightRotation());
        float[] body = element.body();
        float near = body[2];
        float far = body[5];
        if (far - near < 2 * PIXEL) {
            // a sprite, or an item that is only taken for one here (a carpet, an azalea): as deep as its other sides are wide, but no
            // deeper than a block of its own size (a sprite stretched along its thickness stays thin)
            org.joml.Vector3f scale = pose.getScale();
            float half = 0.5f * Math.min(1f, Math.max(Math.abs(scale.x), Math.abs(scale.y)) / Math.max(1.0E-6f, Math.abs(scale.z)));
            near = Math.min(near, -half);
            far = Math.max(far, half);
        }
        org.joml.Vector3f corner = new org.joml.Vector3f();
        for (int i = 0; i < 8; i++) {
            matrix.transformPosition(corner.set((i & 1) == 0 ? body[0] : body[3], (i & 2) == 0 ? body[1] : body[4], (i & 4) == 0 ? near : far));
            float x = 0;
            float y = 0;
            if (element.billboard() == BILLBOARD_ALL) {
                // turned on every axis around the entity
                x = y = corner.length();
            } else if (element.billboard() == BILLBOARD_VERTICAL) {
                x = (float) Math.sqrt(corner.x * corner.x + corner.z * corner.z);
            }
            box[0] = Math.min(box[0], x > 0 ? -x : corner.x);
            box[1] = Math.min(box[1], y > 0 ? -y : corner.y);
            box[2] = Math.min(box[2], x > 0 ? -x : corner.z);
            box[3] = Math.max(box[3], x > 0 ? x : corner.x);
            box[4] = Math.max(box[4], y > 0 ? y : corner.y);
            box[5] = Math.max(box[5], x > 0 ? x : corner.z);
        }
    }

    /**
     * What {@link #filled()} answers, from the box of the parts in their poses.
     */
    private static float @Nullable [] filled(float[] box, List<Element> elements, List<DisplayAnimation> animations, @Nullable Spin spin) {
        if (!(box[0] <= box[3])) {
            return null;
        }
        Element first = elements.get(0);
        for (Element element : elements) {
            if (element.drawn() && (element.yaw() != first.yaw() || element.pitch() != first.pitch())) {
                return null;
            }
        }
        float[] all = box.clone();
        if (spin != null && !spin.wheel() && !spin.swings()) {
            // it turns around the vertical axis (a wheel was turned with each of its parts)
            float aside = (float) Math.hypot(Math.max(-all[0], all[3]), Math.max(-all[2], all[5]));
            all[0] = all[2] = -aside;
            all[3] = all[5] = aside;
        }
        // the whole model goes that far, a curve a little further
        float goes = rootReach(animations);
        goes += goes > 0 ? CurveFitter.UNDER_FLOOR : 0;
        for (int i = 0; i < 3; i++) {
            all[i] -= goes;
            all[i + 3] += goes;
        }
        return all;
    }

    /**
     * Widens a reach (radius around the vertical axis, height of the top, height of the bottom) to hold what an
     * element draws in a pose.
     */
    private static void reach(Element element, Transformation pose, float[] reach) {
        org.joml.Matrix4f matrix = new org.joml.Matrix4f().translate(pose.getTranslation()).rotate(pose.getLeftRotation())
                .scale(pose.getScale()).rotate(pose.getRightRotation());
        float[] shape = element.shape();
        org.joml.Vector3f corner = new org.joml.Vector3f();
        for (int i = 0; i < 8; i++) {
            matrix.transformPosition(corner.set((i & 1) == 0 ? shape[0] : shape[3], (i & 2) == 0 ? shape[1] : shape[4], (i & 4) == 0 ? shape[2] : shape[5]));
            if (element.billboard() == BILLBOARD_ALL) {
                // turned on every axis around the entity: anywhere on the sphere it draws at
                float distance = corner.length();
                reach[0] = Math.max(reach[0], distance);
                reach[1] = Math.max(reach[1], distance);
                reach[2] = Math.min(reach[2], -distance);
            } else {
                // fixed, or turned around the vertical axis only, which keeps it in the same cylinder
                reach[0] = Math.max(reach[0], (float) Math.sqrt(corner.x * corner.x + corner.z * corner.z));
                reach[1] = Math.max(reach[1], corner.y);
                reach[2] = Math.min(reach[2], corner.y);
            }
        }
    }

    static final byte BILLBOARD_FIXED = 0;
    static final byte BILLBOARD_VERTICAL = 1;
    static final byte BILLBOARD_ALL = 2;

    /**
     * Width of a character of text at most, in pixels of a text display (bold, and the wide signs of the fallback
     * font, included).
     */
    private static final int CHARACTER_WIDTH = 10;

    /**
     * What a display entity draws around its origin before its transformation, as a box (smallest x, y, z then
     * largest x, y, z), in blocks.
     * <p>
     * A text display draws its text flat, centred on its origin, from the origin up, at 40 pixels a block: lines of
     * 10 pixels, as wide as their text up to the line width, past which a line wraps. The size is taken at its
     * largest: every character as wide as the widest, a wrapped line counted twice.
     */
    private static float[] shape(Display display) {
        if (display instanceof BlockDisplay) {
            return new float[]{0, 0, 0, 1, 1, 1};
        }
        if (!(display instanceof org.bukkit.entity.TextDisplay text)) {
            return new float[]{-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f};
        }
        String legacy = text.getText();
        String plain = legacy == null ? "" : org.bukkit.ChatColor.stripColor(legacy);
        int lineWidth = Math.max(1, text.getLineWidth());
        int widest = 0;
        int lines = 0;
        for (String line : plain.split("\n", -1)) {
            int width = line.codePointCount(0, line.length()) * CHARACTER_WIDTH;
            if (width <= lineWidth) {
                lines++;
                widest = Math.max(widest, width);
            } else {
                lines += 2 * (int) Math.ceil(width / (double) lineWidth);
                widest = lineWidth;
            }
        }
        float halfWidth = (widest / 2f + 4) / 40f;
        float height = (lines * 10 + 4) / 40f;
        return new float[]{-halfWidth, -0.1f, -0.1f, halfWidth, height, TEXT_THICKNESS};
    }

    /**
     * Below this size, in blocks, a part shows nothing: a model hides a part by scaling it down to almost nothing (an
     * object and its double with the enchantment glint, a text kept out of sight at rest).
     */
    static final double SHOWS_NOTHING = 0.004;

    /**
     * Whether an element draws something in a pose, rather than being scaled down out of sight (see
     * {@link #SHOWS_NOTHING}).
     *
     * @param pose its pose, null for its rest
     */
    boolean shows(int part, @org.jetbrains.annotations.Nullable Transformation pose) {
        Element element = this.elements.get(part);
        Transformation at = pose == null ? element.transformation() : pose;
        float[] shape = element.shape();
        if (shape == null || shape.length < 6) {
            shape = element.block() ? new float[]{0, 0, 0, 1, 1, 1} : new float[]{-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f};
        }
        org.joml.Vector3f scale = at.getScale();
        double size = Math.max(Math.abs(scale.x) * (shape[3] - shape[0]),
                Math.max(Math.abs(scale.y) * (shape[4] - shape[1]), Math.abs(scale.z) * (shape[5] - shape[2])));
        return size >= SHOWS_NOTHING;
    }

    /**
     * A pose on the way from one to another, as a client draws it: translation and scale in a straight line, the
     * rotations along the shortest arc.
     */
    static Transformation between(Transformation from, Transformation to, float progress) {
        return new Transformation(
                new org.joml.Vector3f(from.getTranslation()).lerp(to.getTranslation(), progress),
                new org.joml.Quaternionf(from.getLeftRotation()).slerp(to.getLeftRotation(), progress),
                new org.joml.Vector3f(from.getScale()).lerp(to.getScale(), progress),
                new org.joml.Quaternionf(from.getRightRotation()).slerp(to.getRightRotation(), progress));
    }

    /**
     * Items whose model is not a flat sprite although they are neither a block nor a solid one.
     */
    private static final java.util.Set<org.bukkit.Material> SOLID_ITEMS = java.util.EnumSet.of(
            org.bukkit.Material.SHIELD, org.bukkit.Material.TRIDENT, org.bukkit.Material.SPYGLASS, org.bukkit.Material.CONDUIT);

    private static final float PIXEL = 1f / 16f;

    /**
     * What a display entity really draws before its transformation (see {@link Element#body()}): a block display its
     * block; an item display a head half a block wide hanging from its origin, a flat item (an item that is no block,
     * like a stick, or a block one walks through, like a flower, a torch, a rail) a sprite one pixel thick, another
     * item a whole block (also one with a model from a resource pack, given by a custom model data); a text what
     * {@link #shape(Display)} gives it.
     */
    private static float[] body(Display display) {
        if (!(display instanceof ItemDisplay item)) {
            return shape(display);
        }
        org.bukkit.inventory.ItemStack stack = item.getItemStack();
        if (stack == null || stack.getType().isAir()) {
            return shape(display);
        }
        org.bukkit.Material material = stack.getType();
        String name = material.name();
        org.bukkit.inventory.meta.ItemMeta meta = stack.getItemMeta();
        if (meta != null && meta.hasCustomModelData()) {
            return shape(display);
        }
        if (name.endsWith("_HEAD") || name.endsWith("_SKULL")) {
            return new float[]{-0.25f, -0.5f, -0.25f, 0.25f, 0f, 0.25f};
        }
        if (material.isBlock() && material.isSolid() || SOLID_ITEMS.contains(material)) {
            return shape(display);
        }
        return new float[]{-0.5f, -0.5f, -PIXEL / 2, 0.5f, 0.5f, PIXEL / 2};
    }

    private static boolean isDrawn(Display display) {
        if (display instanceof BlockDisplay block) {
            return !block.getBlock().getMaterial().isAir();
        }
        if (display instanceof ItemDisplay item) {
            return item.getItemStack() != null && !item.getItemStack().getType().isAir();
        }
        return true;
    }

    /**
     * The elements of a display entity, itself then those seated on it.
     */
    static void collect(NmsBridge nms, Display display, List<Element> elements) {
        if (display instanceof ItemDisplay item) {
            SharedHeads.share(item);
        }
        Object handle = nms.handle(display);
        Location location = display.getLocation();
        byte billboard = switch (display.getBillboard()) {
            case FIXED -> BILLBOARD_FIXED;
            case VERTICAL -> BILLBOARD_VERTICAL;
            default -> BILLBOARD_ALL;
        };
        elements.add(new Element(nms.type(handle), nms.syncedValues(handle), location.getYaw(), location.getPitch(), display.getTransformation(),
                display instanceof BlockDisplay, isDrawn(display), shape(display), billboard, null, 0f, body(display)));
        for (Entity passenger : display.getPassengers()) {
            if (passenger instanceof Display child) {
                collect(nms, child, elements);
            }
        }
    }
}
