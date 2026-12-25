package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Parts of a model that turn towards each player standing close by, written in the {@code look-at} section of its
 * file: the head of a character, its hat. Every player sees them turned towards himself, by packets of his own; the
 * others see them as they are.
 * <pre>
 * look-at:
 *   parts: "3-5"         # display entities that turn together, as in a frame
 *   pivot: [0, 1.4, 0]   # point they turn around (the neck) at rest, in blocks from the block base, model at size 1.
 *                        # By def the middle of the bottom of the parts
 *   radius: 6            # blocks: the players whose eyes are closer than this to the pivot are looked at
 *   yaw: 70              # degrees the parts turn at most to the left or to the right
 *   pitch: 30            # degrees they turn at most up or down
 *   over: 4              # ticks a turn takes; also the fewest ticks between two turns for one player
 *   step: 1.5            # degrees the direction of a player has to change by before the parts turn again
 *   facing: 0            # which way the parts look at rest, in degrees around the vertical axis of the model from
 *                        # its front, the side that faces whoever placed the block. 180 for parts made looking back
 *   loop: true           # the loops keep moving the parts while they look at a player, turned towards him. By def
 *                        # false: he sees them at rest, turned to him
 * </pre>
 * At rest, before any turn, the parts are where the model puts them: a player looked at sees them at rest, turned
 * towards him, while the loops of the block keep moving its other parts. The poses the turns go through are worked
 * out from the rest pose of each part, as a frame turning them around the pivot would be. With {@code loop: true}
 * they are worked out from the pose the loops give the parts instead, and each frame of a loop that moves them goes to
 * him turned the same way.
 * <p>
 * An animation with {@code look-at: true} (any trigger, played for everyone or for him alone) does the same: each of
 * its frames moving the parts reaches him turned towards him (a blink, a breath, a look that drifts), and the turns
 * start from where it has them. So does by default one that only shows, hides or sizes them. Any other animation
 * moving them goes first: they leave him for its time and look at him again once it ends.
 * <p>
 * The neck goes with the head: when such an animation moves the body under it (a character who stands up, leans, jumps),
 * the parts turn around the neck where it is then (see {@link #neck}). Turned around the pivot of the rest pose, the head
 * of a character who gets up would come off his shoulders for whoever stands to his side.
 */
final class LookAt {

    static final double RADIUS = 6;
    static final float YAW = 70;
    static final float PITCH = 30;
    static final int OVER = 4;
    static final float STEP = 1.5f;

    /**
     * The parts that turn, in increasing order.
     */
    final int[] parts;
    /**
     * The point they turn around, in the model (at its {@code scale}).
     */
    final Vector3f pivot;
    final double radius;
    /**
     * Most degrees the parts turn, left or right, then up or down.
     */
    final float maxYaw;
    final float maxPitch;
    final int over;
    final float step;
    /**
     * Which way the parts look at rest: degrees around the vertical axis of the model from its front (+Z).
     */
    final float facing;
    /**
     * Whether the loops keep moving the parts for a player they look at ({@code loop: true}): each frame of a loop is
     * sent to him turned towards him, and a turn starts from where the loops have the parts. Else he sees them at rest,
     * turned to him.
     */
    final boolean keepsLoop;
    /**
     * The part whose poses say where the neck is, as its place in {@link #parts}: the one that stands on the pivot at rest,
     * a head rather than what it wears.
     */
    final int head;
    /**
     * Its rest pose, and the pivot in its own axes: null when nothing can be told of it (a head drawn flat or out of sight at
     * rest).
     */
    private final Transformation headRest;
    @Nullable
    private final Vector3f headNeck;

    private LookAt(int[] parts, Vector3f pivot, double radius, float maxYaw, float maxPitch, int over, float step, float facing, boolean keepsLoop,
                   List<DisplayModel.Element> elements) {
        this.keepsLoop = keepsLoop;
        this.head = head(parts, pivot, elements);
        this.headRest = elements.get(parts[this.head]).transformation();
        Vector3f neck = matrix(this.headRest).invert().transformPosition(new Vector3f(pivot));
        this.headNeck = shows(this.headRest) && neck.isFinite() ? neck : null;
        this.parts = parts;
        this.pivot = pivot;
        this.radius = radius;
        this.maxYaw = maxYaw;
        this.maxPitch = maxPitch;
        this.over = over;
        this.step = step;
        this.facing = facing;
    }

    /**
     * Reads the {@code look-at} section of the file of a block.
     *
     * @param elements the display entities of its model
     * @throws IllegalArgumentException with what is wrong in it, in words for the server owner
     */
    static LookAt read(ConfigurationSection section, List<DisplayModel.Element> elements) {
        if (!section.contains("parts")) {
            throw new IllegalArgumentException("parts is missing: the numbers of the parts that turn, as in a frame");
        }
        int[] parts = DisplayAnimation.parts(section.get("parts"), elements.size());
        // a pivot is written for the model at size 1, as those of the frames: it follows its scale
        float scale = me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockYamlFile.modelScale(
                section.getRoot() == null ? null : section.getRoot().get("scale"));
        Vector3f pivot = section.get("pivot") == null ? neck(parts, elements) : DisplayAnimation.vector(section.get("pivot"), "pivot").mul(scale);
        double radius = DisplayAnimation.number(section.get("radius"), RADIUS).doubleValue();
        if (!(radius > 0) || Double.isInfinite(radius)) {
            throw new IllegalArgumentException("radius must be a number of blocks above 0, not " + section.get("radius"));
        }
        float yaw = angle(section, "yaw", YAW, 180);
        float pitch = angle(section, "pitch", PITCH, 90);
        int over = DisplayAnimation.number(section.get("over"), OVER).intValue();
        if (over < 1 || over > 100) {
            throw new IllegalArgumentException("over must be a number of ticks from 1 to 100, not " + section.get("over"));
        }
        float step = DisplayAnimation.number(section.get("step"), STEP).floatValue();
        if (!(step > 0) || step > 45) {
            throw new IllegalArgumentException("step must be a number of degrees above 0, 45 at most, not " + section.get("step"));
        }
        float facing = DisplayAnimation.number(section.get("facing"), 0).floatValue();
        if (!Float.isFinite(facing)) {
            throw new IllegalArgumentException("facing must be a number of degrees, not " + section.get("facing"));
        }
        Object loop = section.get("loop");
        if (loop != null && !(loop instanceof Boolean)) {
            throw new IllegalArgumentException("loop must be true or false, not " + loop);
        }
        return new LookAt(parts, pivot, radius, yaw, pitch, over, step, facing, Boolean.TRUE.equals(loop), elements);
    }

    private static float angle(ConfigurationSection section, String key, float byDefault, float most) {
        float angle = DisplayAnimation.number(section.get(key), byDefault).floatValue();
        if (!(angle >= 0) || angle > most) {
            throw new IllegalArgumentException(key + " must be a number of degrees from 0 to " + (int) most + ", not " + section.get(key));
        }
        return angle;
    }

    /**
     * The middle of the bottom of what the parts draw at rest: where a head meets the neck.
     */
    private static Vector3f neck(int[] parts, List<DisplayModel.Element> elements) {
        float[] box = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        Vector3f corner = new Vector3f();
        for (boolean drawnOnly : new boolean[]{true, false}) {
            for (int part : parts) {
                DisplayModel.Element element = elements.get(part);
                if (drawnOnly && !element.drawn()) {
                    continue;
                }
                Matrix4f matrix = matrix(element.transformation());
                float[] shape = element.shape() != null ? element.shape() : element.block() ? new float[]{0, 0, 0, 1, 1, 1}
                        : new float[]{-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f};
                for (int i = 0; i < 8; i++) {
                    matrix.transformPosition(corner.set((i & 1) == 0 ? shape[0] : shape[3], (i & 2) == 0 ? shape[1] : shape[4], (i & 4) == 0 ? shape[2] : shape[5]));
                    box[0] = Math.min(box[0], corner.x);
                    box[1] = Math.min(box[1], corner.y);
                    box[2] = Math.min(box[2], corner.z);
                    box[3] = Math.max(box[3], corner.x);
                    box[4] = Math.max(box[4], corner.y);
                    box[5] = Math.max(box[5], corner.z);
                }
            }
            if (box[0] <= box[3]) {
                break;
            }
        }
        return new Vector3f((box[0] + box[3]) / 2, box[1], (box[2] + box[5]) / 2);
    }

    private static Matrix4f matrix(Transformation pose) {
        return new Matrix4f().translate(pose.getTranslation()).rotate(pose.getLeftRotation()).scale(pose.getScale()).rotate(pose.getRightRotation());
    }

    /**
     * Whether a pose shows the part, rather than scale it down out of sight.
     */
    private static boolean shows(Transformation pose) {
        Vector3f scale = pose.getScale();
        return Math.max(Math.abs(scale.x), Math.max(Math.abs(scale.y), Math.abs(scale.z))) >= DisplayModel.SHOWS_NOTHING;
    }

    /**
     * How close to the pivot, in blocks, a part stands on it.
     */
    private static final float ON_PIVOT = 0.1f;
    /**
     * Closer than this to the pivot, in blocks, the neck is taken to be there: the head only turns around it.
     */
    private static final float SAME_NECK = 1.0E-3f;

    /**
     * Which of the parts stands on the pivot at rest, as its place among them: the largest of those that do (a head rather
     * than its beard), else the one closest to it.
     */
    static int head(int[] parts, Vector3f pivot, List<DisplayModel.Element> elements) {
        int head = 0;
        float closest = Float.MAX_VALUE;
        float largest = 0;
        for (int p = 0; p < parts.length; p++) {
            DisplayModel.Element element = elements.get(parts[p]);
            if (!element.drawn() || !shows(element.transformation())) {
                continue;
            }
            float[] box = element.body() != null ? element.body() : element.block() ? new float[]{0, 0, 0, 1, 1, 1}
                    : new float[]{-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f};
            Matrix4f matrix = matrix(element.transformation());
            Vector3f at = matrix.invert(new Matrix4f()).transformPosition(new Vector3f(pivot));
            if (!at.isFinite()) {
                continue;
            }
            at.max(new Vector3f(box[0], box[1], box[2])).min(new Vector3f(box[3], box[4], box[5]));
            float distance = matrix.transformPosition(at).distance(pivot);
            float size = Math.abs(matrix.determinant3x3() * (box[3] - box[0]) * (box[4] - box[1]) * (box[5] - box[2]));
            if (distance <= ON_PIVOT ? closest > ON_PIVOT || size > largest : distance < closest) {
                head = p;
                closest = distance;
                largest = size;
            }
        }
        return head;
    }

    /**
     * Where the neck is when the {@link #head} is in a pose: the pivot, carried with it. The pivot itself at rest and while
     * the head only turns around it.
     *
     * @param pose the pose of the head, null for its rest or one that is not known
     */
    Vector3f neck(@Nullable Transformation pose) {
        if (pose == null || pose == this.headRest || this.headNeck == null || !shows(pose)) {
            return this.pivot;
        }
        Vector3f neck = matrix(pose).transformPosition(new Vector3f(this.headNeck));
        return neck.isFinite() && neck.distance(this.pivot) > SAME_NECK ? neck : this.pivot;
    }

    /**
     * Where the neck is once each frame of an animation has its parts in place: what the head wears turns around the neck
     * as the head has it by then, even when it has frames of its own.
     *
     * @return for each frame, the neck, null for the pivot; null when the animation leaves it there all along
     */
    Vector3f @Nullable [] necks(DisplayAnimation.Frame[] frames, boolean loop, int duration) {
        int part = this.parts[this.head];
        // the frames that move the head, and where each takes it
        List<DisplayAnimation.Frame> moves = new ArrayList<>();
        List<Transformation> poses = new ArrayList<>();
        for (DisplayAnimation.Frame frame : frames) {
            int i = Arrays.binarySearch(frame.parts(), part);
            if (i >= 0 && frame.targets()[i] != null) {
                moves.add(frame);
                poses.add(frame.targets()[i]);
            }
        }
        if (poses.stream().allMatch(pose -> neck(pose) == this.pivot)) {
            return null;
        }
        Vector3f[] necks = new Vector3f[frames.length];
        for (int f = 0; f < frames.length; f++) {
            int end = frames[f].at() + frames[f].over();
            Transformation pose = null;
            for (int m = 0; m < moves.size() && pose == null; m++) {
                // a frame of the head that ends with this one: they were written for the same instant
                int apart = moves.get(m).at() + moves.get(m).over() - end;
                pose = apart == 0 || loop && apart % duration == 0 ? poses.get(m) : null;
            }
            Vector3f neck = neck(pose != null ? pose : headAt(moves, poses, loop, duration, end));
            necks[f] = neck == this.pivot ? null : neck;
        }
        return necks;
    }

    /**
     * Where a client draws the head at a tick of an animation, which may be past the end of a loop: in its next round.
     */
    private Transformation headAt(List<DisplayAnimation.Frame> moves, List<Transformation> poses, boolean loop, int duration, int tick) {
        Transformation from = this.headRest;
        Transformation to = this.headRest;
        int start = 0;
        int over = 0;
        // a loop: in its second round, which starts from where the first one left the head
        int now = loop ? tick + duration : tick;
        for (int round = 0; round <= (loop ? 2 : 0); round++) {
            for (int m = 0; m < moves.size(); m++) {
                int at = moves.get(m).at() + round * duration;
                if (at > now) {
                    return drawn(from, to, start, over, now);
                }
                from = drawn(from, to, start, over, at);
                to = poses.get(m);
                start = at;
                over = moves.get(m).over();
            }
        }
        return drawn(from, to, start, over, now);
    }

    private static Transformation drawn(Transformation from, Transformation to, int start, int over, int tick) {
        return tick >= start + over ? to : DisplayModel.between(from, to, (tick - start) / (float) over);
    }

    /**
     * Whether a part turns.
     */
    boolean turns(int part) {
        return Arrays.binarySearch(this.parts, part) >= 0;
    }

    /**
     * The rotation that turns the parts by a yaw (to the left of the model for a positive one, seen from above,
     * looking along its facing) and a pitch (up for a positive one), in degrees: around the vertical axis of the model,
     * then around the axis across the facing.
     */
    Quaternionf turn(float yaw, float pitch) {
        return new Quaternionf().rotationY((float) Math.toRadians(this.facing + yaw)).rotateX((float) Math.toRadians(-pitch))
                .rotateY((float) Math.toRadians(-this.facing));
    }

    /**
     * Where a turn puts a part: its pose turned around the neck.
     *
     * @param neck where the neck is then (see {@link #neck}): the pivot at rest
     */
    static Transformation turned(Transformation pose, Quaternionf turn, Vector3f neck) {
        Vector3f translation = new Vector3f(pose.getTranslation()).sub(neck).rotate(turn).add(neck);
        return new Transformation(translation, new Quaternionf(turn).mul(pose.getLeftRotation()), new Vector3f(pose.getScale()),
                new Quaternionf(pose.getRightRotation()));
    }
}
