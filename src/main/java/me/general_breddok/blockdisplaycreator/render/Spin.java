package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.util.Transformation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.Locale;

/**
 * Parts of a model that turn on and on around an axis of it, written in the {@code spin} section of its file: a
 * carousel, a fan, a planet around a star, the wheel of a mill. They turn through the yaw or the pitch of their display
 * entities, which a client glides on its own between two packets ({@code teleport_duration}): every part goes round the
 * axis on a true circle, however far from it, where frames turning them would need about fourteen frames a turn to stay
 * close to one.
 * <pre>
 * spin:
 *   parts: [3, 4, "8-12"]  # display entities that turn, numbered as in the frames
 *   period: 240            # ticks a whole turn takes; clockwise seen from above, a negative period the other way
 *   step: 40               # ticks between two rotation packets, 59 at most and less than half the period. By def a
 *                          # third of the period, 40 at most
 * </pre>
 * They turn around the vertical line through where the block stands (the origin of their entities), as the block is
 * turned, and still play the frames of the animations that move them: their translation and rotations are in the
 * turned frame of their entity. A block hung on a wall or tipped by an operator does not spin (its vertical axis is no
 * longer the world's): its parts stay as placed.
 * <p>
 * A wheel:
 * <pre>
 * spin:
 *   axis: z                # x or z: a wheel standing up, around that axis of the model, through where the block stands
 *   parts: ["1-120"]
 *   period: -360           # positive: counter-clockwise for who looks at it from the tip of the axis
 *   step: 45               # ticks between two rotation packets, a divisor of half the period. By def the longest up to 59:
 *                          # Minecraft takes any, but a client that is not Mojang's may cut a longer glide
 * </pre>
 * It turns through the pitch of its entities, which a client keeps between straight up and straight down: a part glides
 * half a turn, then starts again from where it was half a turn earlier, at once. Its twin does the same at the
 * same tick on the other side, and the two trade places: nothing shows. So every part of a wheel needs one just alike half
 * a turn away (its own place for a part centred on the axis), and is moved by nothing else: a wheel without them is left
 * still, and said.
 * <p>
 * The parts nearer to the horizontal line come back when the others are half way: each one stays above the axis, or under it,
 * which lets a client stop drawing it when it is out of sight.
 */
final class Spin {

    /**
     * The line the parts turn around, among the axes of the model.
     */
    enum Axis {
        X, Y, Z
    }

    /**
     * The most ticks between two rotation packets, unless the file of a wheel asks for more. Minecraft takes any glide; Horizon cuts those
     * above 59, what a server reads from a command.
     */
    static final int MAX_STEP = 59;

    /**
     * How far from its twin a part of a wheel may be once turned by half a turn, in blocks: more would show each time they trade places.
     */
    private static final float TWIN = 0.02f;

    /**
     * The parts that turn, in increasing order.
     */
    final int[] parts;
    /**
     * Ticks a whole turn takes, negative for the other way.
     */
    final int period;
    /**
     * Ticks between two rotation packets: also the glide of the parts.
     */
    final int step;
    final Axis axis;
    /**
     * For each part of a wheel, whether it comes back when the block is as at rest, a quarter of a turn from the others.
     */
    private final boolean[] late;

    private Spin(int[] parts, int period, int step, Axis axis, boolean[] late) {
        this.parts = parts;
        this.period = period;
        this.step = step;
        this.axis = axis;
        this.late = late;
    }

    /**
     * Reads the {@code spin} section of the file of a block.
     *
     * @param moved for each part, whether something else of the file moves it: a frame, the {@code look-at}, the carrier of the
     *              whole model
     * @throws IllegalArgumentException with what is wrong in it, in words for the server owner
     */
    static Spin read(ConfigurationSection section, List<DisplayModel.Element> elements, boolean[] moved) {
        if (!section.contains("parts")) {
            throw new IllegalArgumentException("parts is missing: the numbers of the parts that turn, as in a frame");
        }
        int[] parts = DisplayAnimation.parts(section.get("parts"), elements.size());
        int period = DisplayAnimation.number(section.get("period"), 0).intValue();
        if (Math.abs(period) < 4) {
            throw new IllegalArgumentException("period must be a number of ticks a turn takes, 4 or more (negative to turn the other way), not "
                    + section.get("period"));
        }
        Axis axis;
        try {
            axis = Axis.valueOf(String.valueOf(section.get("axis", "y")).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("axis must be y (a carousel), x or z (a wheel), not " + section.get("axis"));
        }
        if (axis != Axis.Y) {
            if (period % 4 != 0) {
                throw new IllegalArgumentException("the period of a wheel must be a multiple of 4 ticks, not " + period);
            }
            for (int part : parts) {
                if (moved[part]) {
                    throw new IllegalArgumentException("part " + part + " is moved by an animation, the look-at or the root of the model: a part of a wheel only turns");
                }
            }
            return new Spin(parts, period, wheelStep(section, Math.abs(period) / 2), axis, late(axis, parts, elements));
        }
        int step = DisplayAnimation.number(section.get("step"), Math.max(1, Math.min(40, Math.abs(period) / 3))).intValue();
        if (step < 1 || step > MAX_STEP || 2 * step >= Math.abs(period)) {
            throw new IllegalArgumentException("step must be from 1 to " + MAX_STEP + " ticks and less than half the period, not " + section.get("step"));
        }
        return new Spin(parts, period, step, axis, null);
    }

    /**
     * Ticks between two rotation packets of a wheel: those its file asks for, or the most that share its half turn evenly.
     */
    private static int wheelStep(ConfigurationSection section, int half) {
        if (section.contains("step")) {
            int step = DisplayAnimation.number(section.get("step"), 0).intValue();
            if (step < 1 || half % step != 0) {
                throw new IllegalArgumentException("the step of a wheel must share half its period (" + half + " ticks) evenly, not " + section.get("step"));
            }
            return step;
        }
        int glides = (half + MAX_STEP - 1) / MAX_STEP;
        while (half % glides != 0) {
            glides++;
        }
        if (half > MAX_STEP && half / glides < MAX_STEP / 3) {
            throw new IllegalArgumentException("half the period of a wheel (" + half + " ticks) must be shared evenly in glides of 20 to 59 ticks: take 240, 360 or 480, or write its step");
        }
        return half / glides;
    }

    /**
     * Whether a part turns.
     */
    boolean turns(int part) {
        return java.util.Arrays.binarySearch(this.parts, part) >= 0;
    }

    /**
     * How far the parts have turned at a tick, in degrees: what is added to the yaw of their entities; for a wheel, how far around its
     * axis.
     */
    float angle(long tick) {
        int length = Math.abs(this.period);
        float turned = 360f * Math.floorMod(tick, (long) length) / length;
        return this.period > 0 ? turned : -turned;
    }

    // ---------- A wheel ----------

    /**
     * Whether the parts turn around an axis that lies flat.
     */
    boolean wheel() {
        return this.axis != Axis.Y;
    }

    /**
     * Whether a part of a wheel comes back a quarter of a turn from the others.
     */
    boolean late(int part) {
        return this.late[java.util.Arrays.binarySearch(this.parts, part)];
    }

    /**
     * Ticks a part of a wheel glides for before it starts again.
     */
    int half() {
        return Math.abs(this.period) / 2;
    }

    /**
     * Ticks since the parts of a wheel last came back: 0 when they do.
     */
    int since(boolean late, long tick) {
        return (int) Math.floorMod(tick + (late ? 0 : half() / 2), (long) half());
    }

    /**
     * The pitch of the parts of a wheel when they come back, straight up or straight down: they glide from there to the other.
     */
    float start() {
        return this.period > 0 ? -90f : 90f;
    }

    /**
     * The pitch of a part of a wheel at a tick.
     */
    float pitch(boolean late, long tick) {
        return start() * (1 - 2f * since(late, tick) / half());
    }

    /**
     * Ticks a part of a wheel still glides for before it is sent further.
     */
    int left(boolean late, long tick) {
        return this.step - since(late, tick) % this.step;
    }

    /**
     * The pitch a part of a wheel glides to: that of the end of its glide, of the end of its half turn for the last one.
     */
    float next(boolean late, long tick) {
        return start() * (1 - 2f * (since(late, tick) + left(late, tick)) / half());
    }

    /**
     * Ticks between two poses of a wheel, for a client that is sent it turned pose by pose (see {@link ClientVersions#glides}): a twentieth of
     * a turn or so, for the straight line between two to stay close to the circle.
     */
    int poseStep() {
        return Math.max(1, Math.abs(this.period) / 18);
    }

    /**
     * The pitch at which the parts of a wheel are as the model draws them at rest.
     */
    float restPitch(boolean late) {
        return late ? start() : 0f;
    }

    /**
     * What is added to the yaw of the entities of a wheel, for the axis they tilt around to be that of the wheel.
     */
    float yaw() {
        return this.axis == Axis.Z ? 90f : 0f;
    }

    /**
     * What turns a part of a wheel from the axes of the model into those of its entity, turned by {@link #yaw()} and tilted by
     * {@link #restPitch}.
     */
    Quaternionf setting(boolean late) {
        float back = (float) -Math.toRadians(restPitch(late));
        return this.axis == Axis.Z ? new Quaternionf().rotateY((float) (Math.PI / 2)).rotateZ(back) : new Quaternionf().rotateX(back);
    }

    /**
     * The turn of a wheel by an angle, in the axes of the model.
     */
    static Quaternionf turn(Axis axis, double degrees) {
        float angle = (float) Math.toRadians(degrees);
        return axis == Axis.Z ? new Quaternionf().rotateZ(angle) : new Quaternionf().rotateX(angle);
    }

    /**
     * A pose of a part turned by a wheel.
     */
    static Transformation turned(Transformation pose, Quaternionf turn) {
        return new Transformation(turn.transform(new Vector3f(pose.getTranslation())), new Quaternionf(turn).mul(pose.getLeftRotation()),
                new Vector3f(pose.getScale()), new Quaternionf(pose.getRightRotation()));
    }

    /**
     * How far each way a part of a wheel goes from its rest, in degrees: a half turn that keeps it on one side of the axis.
     */
    float[] range(boolean late) {
        float from = start() - restPitch(late);
        return new float[]{Math.min(from, from - 2 * start()), Math.max(from, from - 2 * start())};
    }

    /**
     * Finds the twin of each part of a wheel, and shares them out: those further from the axis along the horizontal come back a quarter of a
     * turn from the others, twins together.
     *
     * @throws IllegalArgumentException when a part has none
     */
    private static boolean[] late(Axis axis, int[] parts, List<DisplayModel.Element> elements) {
        Vector3f[][] corners = new Vector3f[parts.length][];
        Vector3f[][] opposite = new Vector3f[parts.length][];
        Quaternionf half = turn(axis, 180);
        for (int i = 0; i < parts.length; i++) {
            corners[i] = corners(elements.get(parts[i]));
            opposite[i] = new Vector3f[corners[i].length];
            for (int k = 0; k < corners[i].length; k++) {
                opposite[i][k] = half.transform(new Vector3f(corners[i][k]));
            }
        }
        boolean[] late = new boolean[parts.length];
        boolean[] paired = new boolean[parts.length];
        for (int i = 0; i < parts.length; i++) {
            if (paired[i]) {
                continue;
            }
            int twin = -1;
            for (int j = i; j < parts.length && twin < 0; j++) {
                if (!paired[j] && elements.get(parts[i]).type() == elements.get(parts[j]).type() && same(opposite[i], corners[j])) {
                    twin = j;
                }
            }
            if (twin < 0 && corners[i].length > 0) {
                throw new IllegalArgumentException("part " + parts[i] + " has none just alike half a turn away, on the other side of the axis: "
                        + "the parts of a wheel trade places with their twin each half turn");
            }
            Vector3f middle = new Vector3f();
            for (Vector3f corner : corners[i]) {
                middle.add(corner);
            }
            boolean aside = Math.abs(axis == Axis.Z ? middle.x : middle.z) > Math.abs(middle.y);
            late[i] = aside;
            paired[i] = true;
            if (twin >= 0) {
                late[twin] = aside;
                paired[twin] = true;
            }
        }
        return late;
    }

    /**
     * The corners of what a part draws at rest; none for one that draws nothing.
     */
    private static Vector3f[] corners(DisplayModel.Element element) {
        float[] body = element.body();
        if (!element.drawn() || body == null || body.length < 6) {
            return new Vector3f[0];
        }
        Transformation rest = element.transformation();
        Matrix4f matrix = new Matrix4f().translate(rest.getTranslation()).rotate(rest.getLeftRotation()).scale(rest.getScale()).rotate(rest.getRightRotation());
        Vector3f[] corners = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = matrix.transformPosition(new Vector3f((i & 1) == 0 ? body[0] : body[3], (i & 2) == 0 ? body[1] : body[4], (i & 4) == 0 ? body[2] : body[5]));
        }
        return corners;
    }

    private static boolean same(Vector3f[] some, Vector3f[] others) {
        if (some.length != others.length) {
            return false;
        }
        for (Vector3f corner : some) {
            boolean met = false;
            for (Vector3f other : others) {
                met |= corner.distanceSquared(other) < TWIN * TWIN;
            }
            if (!met) {
                return false;
            }
        }
        return true;
    }
}
