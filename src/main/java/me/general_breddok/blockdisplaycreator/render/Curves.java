package me.general_breddok.blockdisplaycreator.render;

import me.general_breddok.blockdisplaycreator.render.CurveFitter.Channel;
import me.general_breddok.blockdisplaycreator.render.CurveFitter.Drawn;
import me.general_breddok.blockdisplaycreator.render.CurveFitter.Fit;
import me.general_breddok.blockdisplaycreator.render.CurveFitter.Motion;
import org.bukkit.util.Transformation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The motions of an animation, drawn as smooth curves with as few frames as it takes (see {@link CurveFitter}): what a file
 * gives, put in the numbers it works on, then the frames to send.
 * <p>
 * Without the curve ({@code curves: false}, or {@code animation-easing: false}), the frames keep their straight lines and
 * only those the client draws by itself between the others are left out.
 * <p>
 * Only the times of the pieces are kept from one start to the next (see {@link Fit}), the poses are read again on the curve.
 */
final class Curves {

    /**
     * Changes whenever the result of the same input may change: cached results of another version are worked out again.
     */
    static final int VERSION = 6;

    private Curves() {
    }

    /**
     * The channels of an animation, the whole model last; null when the server could not tell how it splits a matrix.
     */
    static List<Channel> channels(DisplayAnimation animation, List<DisplayModel.Element> elements, Set<Integer> mixed, boolean rootMixed) {
        boolean loop = animation.trigger == DisplayAnimation.Trigger.LOOP;
        DisplayAnimation.Frame[] frames = animation.frames;
        // for each part its frames, the last one of a tick only: a client reads the synced data of an entity once a tick. A jump
        // stays with the motion that leaves from it at the same tick, drawn a tick after it
        Map<Integer, List<int[]>> moves = new java.util.TreeMap<>();
        List<int[]> roots = new ArrayList<>();
        for (int f = 0; f < frames.length; f++) {
            if (frames[f].root() != null) {
                put(roots, frames, f, 0, false);
            }
            for (int i = 0; i < frames[f].parts().length; i++) {
                if (frames[f].targets()[i] == null) {
                    return null;
                }
                int part = frames[f].parts()[i];
                List<int[]> before = moves.computeIfAbsent(part, k -> new ArrayList<>());
                int[] last = before.isEmpty() ? null : before.get(before.size() - 1);
                // what a loop moves too leaves from where the loop has it, not from the pose the frames put it back in first
                boolean back = !loop && last != null && frames[f].at() == 0 && mixed.contains(part) && shows(elements.get(part).transformation())
                        && shows(frames[last[0]].targets()[last[1]]);
                put(before, frames, f, i, frames[f].over() > 1 && !back);
            }
        }
        Map<String, List<Integer>> together = new LinkedHashMap<>();
        moves.forEach((part, list) -> {
            if (elements.get(part).drawn()) {
                StringBuilder key = new StringBuilder(mixed.contains(part) && !loop ? "m" : "");
                for (int[] move : list) {
                    key.append(frames[move[0]].at()).append(':').append(frames[move[0]].over()).append(' ');
                }
                together.computeIfAbsent(key.toString(), k -> new ArrayList<>()).add(part);
            }
        });
        List<Channel> out = new ArrayList<>();
        for (List<Integer> set : together.values()) {
            int[] parts = set.stream().mapToInt(Integer::intValue).toArray();
            int count = moves.get(parts[0]).size();
            int[] at = new int[count];
            int[] over = new int[count];
            double[][][] targets = new double[count][parts.length][];
            double[][] rest = new double[parts.length][];
            double[][][] points = new double[parts.length][][];
            for (int p = 0; p < parts.length; p++) {
                DisplayModel.Element element = elements.get(parts[p]);
                rest[p] = pose(element.transformation());
                points[p] = corners(element);
                List<int[]> list = moves.get(parts[p]);
                for (int e = 0; e < count; e++) {
                    DisplayAnimation.Frame frame = frames[list.get(e)[0]];
                    at[e] = frame.at();
                    over[e] = frame.over();
                    targets[e][p] = CurveFitter.settled(pose(frame.targets()[list.get(e)[1]]), e == 0 ? rest[p] : targets[e - 1][p]);
                }
            }
            out.add(new Channel(parts, at, over, targets, rest, points, !loop && mixed.contains(parts[0])));
        }
        if (!roots.isEmpty()) {
            int[] at = new int[roots.size()];
            int[] over = new int[at.length];
            double[][][] targets = new double[at.length][1][];
            for (int e = 0; e < at.length; e++) {
                DisplayAnimation.Frame frame = frames[roots.get(e)[0]];
                at[e] = frame.at();
                over[e] = frame.over();
                targets[e][0] = CurveFitter.NOWHERE.clone();
                targets[e][0][0] = frame.root().x;
                targets[e][0][1] = frame.root().y;
                targets[e][0][2] = frame.root().z;
            }
            out.add(new Channel(new int[0], at, over, targets, new double[][]{CurveFitter.NOWHERE}, new double[][][]{{{0, 0, 0}}}, !loop && rootMixed));
        }
        return out;
    }

    private static boolean shows(Transformation pose) {
        org.joml.Vector3f scale = pose.getScale();
        return Math.max(Math.abs(scale.x), Math.max(Math.abs(scale.y), Math.abs(scale.z))) >= DisplayModel.SHOWS_NOTHING;
    }

    private static void put(List<int[]> list, DisplayAnimation.Frame[] frames, int frame, int slot, boolean afterJump) {
        DisplayAnimation.Frame last = list.isEmpty() ? null : frames[list.get(list.size() - 1)[0]];
        if (last != null && last.at() == frames[frame].at() && !(afterJump && last.over() == 0)) {
            list.remove(list.size() - 1);
        }
        list.add(new int[]{frame, slot});
    }

    private static double[][] corners(DisplayModel.Element element) {
        float[] shape = element.body() != null && element.body().length >= 6 ? element.body()
                : element.block() ? new float[]{0, 0, 0, 1, 1, 1} : new float[]{-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f};
        double[][] out = new double[8][];
        for (int c = 0; c < 8; c++) {
            out[c] = new double[]{(c & 1) == 0 ? shape[0] : shape[3], (c & 2) == 0 ? shape[1] : shape[4], (c & 4) == 0 ? shape[2] : shape[5]};
        }
        return out;
    }

    /**
     * The pieces of an animation worth sending, one {@link Fit} for each of its channels, or null when it is better left as
     * it is.
     */
    static List<Fit> fit(DisplayAnimation animation, List<DisplayModel.Element> elements, Set<Integer> mixed, boolean rootMixed) {
        for (DisplayAnimation.Frame frame : animation.frames) {
            if (animation.trigger != DisplayAnimation.Trigger.LOOP && frame.at() + Math.max(1, frame.over()) > animation.duration) {
                // over before its last frames are: the clients end them by themselves, no piece could be sent then
                return null;
            }
        }
        List<Channel> channels = channels(animation, elements, mixed, rootMixed);
        return channels == null ? null : withinBudget(channels, animation);
    }

    /**
     * The updates a second any loop, or any gesture, may send a viewer: one written in a few frames has nothing to slow down
     * with before it turns back, and costs next to nothing.
     */
    private static final double ALWAYS_LOOP = 8;
    private static final double ALWAYS_GESTURE = 10;
    /**
     * The updates an animation may send at most, as a share of those its frames cost in straight lines (those a client draws by
     * itself left out): less for what plays all the time, as much for a click, which one player asks for.
     */
    private static final double MOST_LOOP = 0.7;
    private static final double MOST_CLICK = 1;
    private static final double MOST_GESTURE = 0.8;
    /**
     * What a piece costs (see {@link CurveFitter#fit}): dearer each time, as long as they are too many.
     */
    private static final double[] PRICES = {1, 1.6, 2.6, 4.2, 7, 12, 20};

    /**
     * The roundest curve that keeps to what the animation may send.
     */
    private static List<Fit> withinBudget(List<Channel> channels, DisplayAnimation animation) {
        boolean loop = animation.trigger == DisplayAnimation.Trigger.LOOP;
        int duration = animation.duration;
        List<Fit> fits = CurveFitter.fit(channels, loop, duration, animation.curved, null, PRICES[0]);
        if (!animation.curved) {
            return fits;
        }
        double budget = (loop ? ALWAYS_LOOP : ALWAYS_GESTURE) * duration / 20;
        int sent = CurveFitter.sent(channels, fits, loop, duration, true);
        if (sent > budget) {
            double share = loop ? MOST_LOOP : animation.trigger == DisplayAnimation.Trigger.CLICK ? MOST_CLICK : MOST_GESTURE;
            List<Fit> lines = CurveFitter.fit(channels, loop, duration, false);
            budget = Math.max(budget, share * CurveFitter.sent(channels, lines, loop, duration, false));
        }
        for (int i = 1; i < PRICES.length && sent > budget; i++) {
            fits = CurveFitter.fit(channels, loop, duration, true, null, PRICES[i]);
            sent = CurveFitter.sent(channels, fits, loop, duration, true);
        }
        return fits;
    }

    static Motion motion(DisplayAnimation animation, Channel channel) {
        return new Motion(channel, animation.trigger == DisplayAnimation.Trigger.LOOP, animation.duration, animation.curved);
    }

    /**
     * The frames that draw the pieces of a motion.
     */
    static List<DisplayAnimation.Frame> frames(Motion motion, Fit fit, NmsBridge nms) {
        List<DisplayAnimation.Frame> out = new ArrayList<>();
        int[] parts = motion.channel.parts;
        for (Drawn drawn : CurveFitter.draw(motion, fit)) {
            if (motion.channel.root()) {
                out.add(DisplayAnimation.Frame.root(drawn.at(), drawn.over(), place(drawn.end()[0]), place(drawn.aim()[0]), drawn.glide()[0], null, 1f, 1f));
                continue;
            }
            List<?>[] moving = new List<?>[parts.length];
            List<?>[] jumping = new List<?>[parts.length];
            Transformation[] targets = new Transformation[parts.length];
            for (int p = 0; p < parts.length; p++) {
                targets[p] = transformation(drawn.end()[p]);
                jumping[p] = values(targets[p], 0, nms);
                moving[p] = values(drawn.aim()[p] == drawn.end()[p] ? targets[p] : transformation(drawn.aim()[p]), drawn.glide()[p], nms);
            }
            out.add(new DisplayAnimation.Frame(drawn.at(), drawn.over(), parts, moving, jumping, targets, null, 1f, 1f));
        }
        return out;
    }

    private static List<?> values(Transformation pose, int ticks, NmsBridge nms) {
        return nms.poseValues(pose.getTranslation(), pose.getLeftRotation(), pose.getScale(), pose.getRightRotation(), ticks);
    }

    private static org.joml.Vector3f place(double[] pose) {
        return new org.joml.Vector3f((float) pose[0], (float) pose[1], (float) pose[2]);
    }

    private static Transformation transformation(double[] p) {
        return new Transformation(new org.joml.Vector3f((float) p[0], (float) p[1], (float) p[2]),
                new org.joml.Quaternionf((float) p[3], (float) p[4], (float) p[5], (float) p[6]),
                new org.joml.Vector3f((float) p[7], (float) p[8], (float) p[9]),
                new org.joml.Quaternionf((float) p[10], (float) p[11], (float) p[12], (float) p[13]));
    }

    /**
     * A pose in numbers: translation, left rotation, scale, right rotation.
     */
    static double[] pose(Transformation t) {
        return new double[]{
                t.getTranslation().x, t.getTranslation().y, t.getTranslation().z,
                t.getLeftRotation().x, t.getLeftRotation().y, t.getLeftRotation().z, t.getLeftRotation().w,
                t.getScale().x, t.getScale().y, t.getScale().z,
                t.getRightRotation().x, t.getRightRotation().y, t.getRightRotation().z, t.getRightRotation().w};
    }

    /**
     * The parts of a model that a loop and another of its animations both move.
     */
    static Set<Integer> mixed(List<DisplayAnimation> animations) {
        Set<Integer> mixed = new java.util.HashSet<>();
        for (DisplayAnimation a : animations) {
            for (DisplayAnimation b : animations) {
                if (a != b && (a.trigger == DisplayAnimation.Trigger.LOOP || b.trigger == DisplayAnimation.Trigger.LOOP)) {
                    for (int part : a.touched) {
                        if (Arrays.binarySearch(b.touched, part) >= 0) {
                            mixed.add(part);
                        }
                    }
                }
            }
        }
        return mixed;
    }

    /**
     * Whether a loop and another of the animations both move the whole model.
     */
    static boolean rootMixed(List<DisplayAnimation> animations) {
        return animations.stream().anyMatch(a -> a.rooted && a.trigger == DisplayAnimation.Trigger.LOOP)
                && animations.stream().anyMatch(a -> a.rooted && a.trigger != DisplayAnimation.Trigger.LOOP);
    }

    /**
     * How many packets an animation sends a viewer in one turn: one for each part of each frame, one for the whole model.
     */
    static int updates(DisplayAnimation animation) {
        int count = 0;
        for (DisplayAnimation.Frame frame : animation.frames) {
            count += frame.root() != null ? 1 : frame.parts().length;
        }
        return count;
    }

    /**
     * A fingerprint of what the pieces of an animation depend on: the same fingerprint, the same pieces.
     */
    static String fingerprint(DisplayAnimation animation, List<DisplayModel.Element> elements, Set<Integer> mixed, boolean rootMixed) {
        try {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
            out.writeInt(VERSION);
            out.writeUTF(animation.trigger.name());
            out.writeInt(animation.duration);
            out.writeBoolean(animation.curved);
            out.writeBoolean(rootMixed);
            for (DisplayAnimation.Frame frame : animation.frames) {
                out.writeInt(frame.at());
                out.writeInt(frame.over());
                if (frame.root() != null) {
                    out.writeUTF("root");
                    out.writeFloat(frame.root().x);
                    out.writeFloat(frame.root().y);
                    out.writeFloat(frame.root().z);
                }
                for (int i = 0; i < frame.parts().length; i++) {
                    out.writeInt(frame.parts()[i]);
                    write(out, frame.targets()[i]);
                }
            }
            for (int part : animation.touched) {
                DisplayModel.Element element = elements.get(part);
                out.writeInt(part);
                out.writeBoolean(element.drawn());
                write(out, element.transformation());
                for (float v : element.body()) {
                    out.writeFloat(v);
                }
                out.writeBoolean(mixed.contains(part));
            }
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()), 0, 16);
        } catch (java.io.IOException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void write(java.io.DataOutputStream out, Transformation transformation) throws java.io.IOException {
        out.writeBoolean(transformation != null);
        if (transformation != null) {
            for (double v : pose(transformation)) {
                out.writeFloat((float) v);
            }
        }
    }

    /**
     * Pieces in a line of text: for each set of parts, the parts (none for the whole model), "=", then start:ticks for each
     * piece, or "w" for frames that stay as written; then "@" and what each part holds on to, if any does; then "!" and over how
     * much the turns are spread, value*times; the sets separated by ";". "-" for an animation left as it is.
     */
    static String encode(List<Fit> fits) {
        if (fits == null || fits.isEmpty()) {
            // also one whose frames move nothing: a flash alone
            return "-";
        }
        StringBuilder out = new StringBuilder();
        for (Fit fit : fits) {
            out.append(out.isEmpty() ? "" : ";");
            for (int i = 0; i < fit.parts().length; i++) {
                out.append(i == 0 ? "" : ",").append(fit.parts()[i]);
            }
            out.append('=');
            if (fit.at() == null) {
                out.append('w');
            }
            for (int i = 0; fit.at() != null && i < fit.at().length; i++) {
                out.append(i == 0 ? "" : " ").append(fit.at()[i]).append(':').append(fit.over()[i]);
            }
            for (int i = 0; fit.holds() != null && i < fit.holds().length; i++) {
                int[] hold = fit.holds()[i];
                out.append(i == 0 ? "@" : ",").append(hold == null ? "-" : hold[0] + "/" + hold[1] + "/" + hold[2]);
            }
            for (int i = 0; fit.reach() != null && i < fit.reach().length; ) {
                int from = i;
                while (i < fit.reach().length && fit.reach()[i] == fit.reach()[from]) {
                    i++;
                }
                out.append(from == 0 ? "!" : " ").append(fit.reach()[from]).append('*').append(i - from);
            }
        }
        return out.toString();
    }

    /**
     * @return null for an animation left as it is
     */
    static List<Fit> decode(String text) {
        if (text.isEmpty() || text.equals("-")) {
            return null;
        }
        List<Fit> out = new ArrayList<>();
        for (String item : text.split(";")) {
            int spread = item.indexOf('!');
            int[] reach = spread < 0 ? null : Arrays.stream(item.substring(spread + 1).split(" ")).flatMapToInt(run -> {
                int times = run.indexOf('*');
                return java.util.stream.IntStream.generate(() -> Integer.parseInt(run.substring(0, times))).limit(Integer.parseInt(run.substring(times + 1)));
            }).toArray();
            item = spread < 0 ? item : item.substring(0, spread);
            int equals = item.indexOf('=');
            int[] parts = equals == 0 ? new int[0] : Arrays.stream(item.substring(0, equals).split(",")).mapToInt(Integer::parseInt).toArray();
            int held = item.indexOf('@');
            int[][] holds = held < 0 ? null : Arrays.stream(item.substring(held + 1).split(","))
                    .map(hold -> hold.equals("-") ? null : Arrays.stream(hold.split("/")).mapToInt(Integer::parseInt).toArray()).toArray(int[][]::new);
            String pieces = item.substring(equals + 1, held < 0 ? item.length() : held);
            if (pieces.equals("w")) {
                out.add(new Fit(parts, null, null, null, reach));
                continue;
            }
            int[][] times = pieces.isEmpty() ? new int[0][] : Arrays.stream(pieces.split(" ")).map(piece -> Arrays.stream(piece.split(":")).mapToInt(Integer::parseInt).toArray()).toArray(int[][]::new);
            out.add(new Fit(parts, Arrays.stream(times).mapToInt(t -> t[0]).toArray(), Arrays.stream(times).mapToInt(t -> t[1]).toArray(), holds, reach));
        }
        return out;
    }
}
