package me.general_breddok.blockdisplaycreator.render;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Makes motions smooth, with as few poses as it takes.
 * <p>
 * A client goes from one pose of a display entity to the next in a straight line at a constant speed: something that goes up
 * then down in two poses turns back at full speed, like a ball on a wall. The poses that are written are taken here as the
 * points of a curve that goes through every one of them and whose speed never jumps: it slows down to a stop where the
 * motion turns back, starts from a stop or ends in one, keeps its speed where the motion goes on, and closes on itself in a
 * loop. A turn, a start or a stop written in a few ticks is then spread over some more (see {@link Motion#reach}), without
 * taking away from how far the parts go, nor parting those that go together. That curve is then drawn again in straight pieces: those that keep the speed from changing by more than an eye
 * forgives, and no more, each one being a packet for each part. Pieces are short where the speed changes and long where it
 * does not, so a curve often costs no more poses than the straight lines it replaces.
 * <p>
 * Parts whose poses start and arrive together are handled as one: they get the same pieces, so that what is put together
 * stays together. Those that touch without having the same poses are drawn one after the other, each going with the one it
 * holds on to as that one is drawn (see {@link Assembly}). A pose of no time (a part shown or hidden at once) stays a jump.
 * <p>
 * Without the curve, the written poses keep their straight lines and only those the client draws by itself between the others
 * are left out.
 * <p>
 * Pure computation, without anything of the server or of the files of the models: it may run on any thread. SkyHand's plugins
 * that show models of their own use a copy of this class, the same but for its package.
 */
final class CurveFitter {

    /**
     * The most ticks a piece lasts: a player arriving is put where it ends.
     */
    private static final int LONGEST = 30;
    /**
     * The least ticks a piece lasts, but for those written shorter.
     */
    private static final int SHORTEST = 2;
    /**
     * How far from the curve a piece may pass, in pixels (sixteenths of a block): a quarter of a pixel, less for a small
     * motion (a share of the way it goes around that instant), a little more for a large one.
     */
    private static final double FAR = 0.25;
    private static final double NEAR = 0.08;
    private static final double SMALL = 0.25;
    private static final double LARGE = 0.035;
    /**
     * The most a large motion is allowed: off its way, where it shows, and along it, where it only is a moment early or late.
     */
    private static final double OFF_ITS_WAY = 0.6;
    private static final double ALONG_ITS_WAY = 2;
    /**
     * What a piece that passes as far as it may costs more than one that follows the curve.
     */
    private static final double STRAYING = 0.3;
    /**
     * A change of speed nobody sees, in pixels a tick, for parts and for the whole model (one small packet for all of it,
     * so it is given a finer curve).
     */
    private static final double UNSEEN = 0.028;
    private static final double UNSEEN_ROOT = 0.02;
    /**
     * The change of speed an eye forgives at once, for parts and for the whole model, as a share of the top speed of the
     * motion around it.
     */
    private static final double SHARE = 0.35;
    private static final double SHARE_ROOT = 0.3;
    /**
     * The share of it an eye still forgives between two pieces that both go straight for longer than {@link #SHORTEST}: a
     * corner, where the same change in several short pieces is a turn.
     */
    private static final double CORNER = 0.7;
    /**
     * The share of the change of speed a motion has of itself within a few ticks that is no fault of its pieces: a wing
     * that beats, a hammer that strikes.
     */
    private static final double OWN = 0.35;
    /**
     * What a change of speed as large as an eye forgives costs, a piece costing one. It grows as its fourth power: two
     * pieces more rather than one jolt.
     */
    private static final double JOLT = 0.35;
    /**
     * Parts moved together up to which a piece costs one; more of them make it dearer.
     */
    private static final double MANY = 12;
    /**
     * Longer motions, in ticks, are left as written.
     */
    private static final int TOO_LONG = 2400;
    /**
     * Ticks before and after an instant over which its motion is looked at.
     */
    private static final int AROUND = 10;
    /**
     * Below this, in pixels, a part has not moved.
     */
    private static final double STILL = 0.012;
    /**
     * Below this, in pixels, a part has not moved at all: any number of such rests may follow each other.
     */
    private static final double EXACTLY_STILL = 1.0E-4;
    /**
     * Two parts that touch at rest hold on to each other when the frames never take them further apart than this, in pixels;
     * they are drawn together once the pieces would part them by this much more than the frames do.
     */
    private static final double HOLDING = 1;
    private static final double PARTED = 0.3;
    /**
     * Holding on to a part only matters if it takes the place where they touch at least that far, in pixels.
     */
    private static final double CARRIED = 0.4;
    /**
     * And if the other part goes there too: the most they may come apart, as a share of how far they go.
     */
    private static final double FOLLOWING = 0.35;
    /**
     * A set of parts that goes this far, in pixels, counts for half as much when the first one to draw is chosen.
     */
    private static final double LONG_WAY = 6;
    /**
     * How far past the poses of the frames the curve may go, in pixels, where it keeps its speed through one.
     */
    private static final double PAST = 0.3;
    /**
     * The most ticks over which a turn or a start is spread, for a loop and for a gesture played once: what was written in
     * three ticks is no smoother cut in thinner pieces, it takes longer to be. Less where that would take away from how far
     * the parts go: no more than this share of it within these ticks.
     */
    private static final int SPREAD_LOOP = 12;
    private static final int SPREAD_ONCE = 8;
    private static final double SHORTER = 0.2;
    private static final int SPREAD_AROUND = 6;
    /**
     * The most a part may turn within what a pose is spread over: the mean of places on a wide arc is nearer to its centre
     * than any of them, and parts that go around together would close in on each other.
     */
    private static final double SPREAD_TURN = Math.toRadians(40);
    /**
     * A stretch faster than this, in pixels a tick, is a way to be somewhere else at once: it is left as it is.
     */
    private static final double ELSEWHERE = 12;
    /**
     * How much more than the best way the frames as written may cost before they are given up for it.
     */
    private static final double KEEP = 0.4;
    /**
     * How far under the lowest place its frames take it to the whole model may be sent on its way, in blocks: a client is told
     * to go a little further than the end of each piece.
     */
    static final float UNDER_FLOOR = 1f / 16;
    /**
     * Points followed in a set of parts, at most.
     */
    private static final int POINTS = 8;

    private CurveFitter() {
    }

    /**
     * When the pieces of a set of parts start and how long each lasts. No part: the whole model.
     *
     * @param at    the tick each starts at, null when their frames stay as written
     * @param holds for each part, what it holds on to, or null (see {@link Assembly#ride}); null when none of them does
     * @param reach over how much the turns of the animation are spread (see {@link Motion#reach}), kept so as not to be worked
     *              out again: with the first set of parts for all of them, and with the whole model; null elsewhere
     */
    record Fit(int[] parts, int[] at, int[] over, int[][] holds, int[] reach) {
        Fit(int[] parts, int[] at, int[] over, int[][] holds) {
            this(parts, at, over, holds, null);
        }

        Fit with(int[] reach) {
            return new Fit(this.parts, this.at, this.over, this.holds, reach);
        }
    }

    // ---------- The parts whose frames go together ----------

    /**
     * Parts moved by frames that start and arrive together, or the whole model.
     */
    static final class Channel {
        /**
         * The parts, in increasing order; none for the whole model.
         */
        final int[] parts;
        final int[] at;
        final int[] over;
        /**
         * For each frame, for each part, where it goes: a translation, a left rotation, a scale and a right rotation (14 numbers).
         */
        final double[][][] targets;
        final double[][] rest;
        /**
         * For each part, the points of it that are followed, before its transformation.
         */
        final double[][][] points;
        final boolean mixed;

        Channel(int[] parts, int[] at, int[] over, double[][][] targets, double[][] rest, double[][][] points, boolean mixed) {
            this.parts = parts;
            this.at = at;
            this.over = over;
            this.targets = targets;
            this.rest = rest;
            this.points = points;
            this.mixed = mixed;
        }

        boolean root() {
            return this.parts.length == 0;
        }
    }

    static final double[] NOWHERE = {0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 0, 0, 0, 1};

    /**
     * A pose whose fields that are those of the one before, but for the last digits, take its very numbers: a field that
     * does not change is not sent.
     */
    static double[] settled(double[] pose, double[] before) {
        int[][] fields = {{0, 3}, {3, 7}, {7, 10}, {10, 14}};
        for (int[] field : fields) {
            double most = 0;
            for (int i = field[0]; i < field[1]; i++) {
                most = Math.max(most, Math.abs(pose[i] - before[i]));
            }
            if (most <= 1.0E-6) {
                System.arraycopy(before, field[0], pose, field[0], field[1] - field[0]);
            }
        }
        return pose;
    }

    // ---------- What the frames draw, then the curve through them ----------

    /**
     * A straight stretch of the motion as written, or a rest.
     */
    private static final class Stretch {
        final int from;
        final int to;
        /**
         * Where the parts start and end, as written; seen from what they hold on to, if they do (see {@link Ride}).
         */
        double[][] start;
        double[][] end;
        /**
         * The same in the model, whatever the parts hold on to.
         */
        final double[][] there;
        final double[][] thither;
        /**
         * Whether the parts jump to where it starts.
         */
        final boolean jump;
        /**
         * For each part, how fast its translation, scale, left and right rotations change along it (12 numbers a tick), then
         * how fast the curve goes at both ends.
         */
        double[][] speed;
        double[][] first;
        double[][] last;
        boolean still;

        Stretch(int from, int to, double[][] start, double[][] end, boolean jump) {
            this.from = from;
            this.to = to;
            this.start = start;
            this.end = end;
            this.there = start;
            this.thither = end;
            this.jump = jump;
        }

        int ticks() {
            return this.to - this.from;
        }
    }

    /**
     * The way of a part that others hold on to, at every half tick of the animation: how it is turned and moved from its rest
     * (a rotation, then a translation), as the frames say, then as its pieces draw it. What holds on to it keeps, seen from
     * it, the motion of its own frames, and goes with it as drawn: the two stay together whatever their pieces are.
     *
     * @param cuts the ticks its pieces start and end at; null for something that is not drawn and moves all the parts alike:
     *             what it adds is their own motion
     */
    private record Ride(double[][] written, double[][] drawn, TreeSet<Integer> cuts) {
        /**
         * The way of something that is not drawn, and only moves.
         *
         * @param moves how far at each tick
         */
        private static Ride of(double[][] moves, boolean loop) {
            int ticks = moves.length - 1;
            double[][] still = new double[2 * ticks + (loop ? 0 : 1)][];
            double[][] moved = new double[still.length][];
            for (int h = 0; h < still.length; h++) {
                double[] a = moves[h / 2];
                double[] b = moves[Math.min(ticks, (h + 1) / 2)];
                still[h] = new double[]{0, 0, 0, 1, 0, 0, 0};
                moved[h] = new double[]{0, 0, 0, 1, (a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
            }
            return new Ride(still, moved, null);
        }

        /**
         * @param at a time from the start of the animation
         */
        private static double[] at(double[][] way, double at, boolean loop) {
            int half = (int) Math.round(at * 2);
            return way[loop ? Math.floorMod(half, way.length) : Math.max(0, Math.min(way.length - 1, half))];
        }

        /**
         * A pose seen from there.
         */
        private static double[] from(double[] way, double[] pose) {
            double[] out = pose.clone();
            double[] back = {-way[0], -way[1], -way[2], way[3]};
            double[] v = rotated(back, 0, pose[0] - way[4], pose[1] - way[5], pose[2] - way[6]);
            System.arraycopy(v, 0, out, 0, 3);
            times(back, pose, out);
            return out;
        }

        /**
         * A pose seen from there, put back in the model.
         */
        private static double[] with(double[] way, double[] pose) {
            double[] out = pose.clone();
            double[] v = rotated(way, 0, pose[0], pose[1], pose[2]);
            for (int c = 0; c < 3; c++) {
                out[c] = v[c] + way[4 + c];
            }
            times(way, pose, out);
            return out;
        }

        /**
         * The left rotation of a pose, after another one.
         */
        private static void times(double[] q, double[] pose, double[] out) {
            double bx = pose[3], by = pose[4], bz = pose[5], bw = pose[6];
            out[3] = q[3] * bx + q[0] * bw + q[1] * bz - q[2] * by;
            out[4] = q[3] * by - q[0] * bz + q[1] * bw + q[2] * bx;
            out[5] = q[3] * bz + q[0] * by - q[1] * bx + q[2] * bw;
            out[6] = q[3] * bw - q[0] * bx - q[1] * by - q[2] * bz;
        }

        /**
         * How a pose of a part turns it from its rest, and moves the point it is held at.
         *
         * @param point that point, on the part
         * @param at    that point, in the model at rest
         */
        private static double[] way(double[] rest, double[] pose, double[] point, double[] at) {
            double[] from = turn(rest);
            double[] to = turn(pose);
            double[] back = {0, 0, 0, -from[0], -from[1], -from[2], from[3]};
            double[] out = new double[7];
            double[] q = new double[14];
            times(to, back, q);
            System.arraycopy(q, 3, out, 0, 4);
            double[] there = place(pose, point);
            double[] turned = rotated(out, 0, at[0], at[1], at[2]);
            for (int c = 0; c < 3; c++) {
                out[4 + c] = there[c] - turned[c];
            }
            return out;
        }

        /**
         * How a pose turns a part, stretched or not: its two rotations, one after the other.
         */
        private static double[] turn(double[] pose) {
            double[] right = {0, 0, 0, pose[10], pose[11], pose[12], pose[13]};
            double[] out = new double[14];
            times(new double[]{pose[3], pose[4], pose[5], pose[6]}, right, out);
            return new double[]{out[3], out[4], out[5], out[6]};
        }
    }

    /**
     * The motion of a channel over one round of a loop, or from its start to its end, and the curve through it. Its times
     * are counted from {@code origin}.
     */
    static final class Motion {
        final Channel channel;
        final boolean loop;
        final int origin;
        final int length;
        final boolean curved;
        /**
         * For each part, the way of the one it holds on to, or null; null when none of them does.
         */
        private final Ride[] rides;
        private final List<Stretch> stretches = new ArrayList<>();

        Motion(Channel channel, boolean loop, int duration, boolean curved) {
            this(channel, loop, duration, curved, null, null);
        }

        /**
         * @param reach over how much its turns are spread (see {@link #reach}), null for the curve as it goes through its frames
         */
        private Motion(Channel channel, boolean loop, int duration, boolean curved, Ride[] rides, int[] reach) {
            this.rides = rides;
            this.channel = channel;
            this.loop = loop;
            this.curved = curved;
            int frames = channel.at.length;
            int rounds = loop ? 4 : 1;
            this.origin = loop ? channel.at[0] : 0;
            int end = 0;
            for (int e = 0; e < frames; e++) {
                // a jump has its tick, even as the very last thing of the animation
                end = Math.max(end, channel.at[e] + Math.max(1, channel.over[e]));
            }
            for (int p = 0; rides != null && p < rides.length; p++) {
                // goes with what it holds on to as long as that moves
                end = rides[p] == null || rides[p].cuts == null || rides[p].cuts.isEmpty() ? end : Math.max(end, rides[p].cuts.last());
            }
            // what is spread ends a little after its frames
            this.length = loop ? duration : curved ? Math.max(end, Math.min(duration, end + SPREAD_ONCE)) : end;
            // the client: a new pose starts from where the one before has taken the part
            double[][] from = channel.rest;
            double[][] to = channel.rest;
            int since = 0;
            int over = 0;
            int begin = loop ? this.origin + (rounds - 1) * duration : 0;
            int stop = begin + this.length;
            int time = 0;
            for (int k = 0; k <= frames * rounds; k++) {
                boolean done = k == frames * rounds;
                int at = done ? stop : channel.at[k % frames] + k / frames * duration;
                if (at > time) {
                    // on its way, then at rest
                    int arrives = Math.min(at, since + over);
                    if (arrives > time) {
                        stretch(time, arrives, between(from, to, since, over, time), between(from, to, since, over, arrives), begin, stop);
                        time = arrives;
                    }
                    if (at > time) {
                        double[][] rest = between(from, to, since, over, time);
                        stretch(time, at, rest, rest, begin, stop);
                        time = at;
                    }
                }
                if (done) {
                    break;
                }
                double[][] here = between(from, to, since, over, at);
                over = channel.over[k % frames];
                to = channel.targets[k % frames];
                from = over == 0 ? to : here;
                since = at;
                // a motion may leave at the same tick from where a jump has just put the part
                this.jumping |= over == 0 && gap(channel, here, to) > STILL;
            }
            join();
            if (curved) {
                slopes();
                if (reach != null) {
                    spread(reach);
                }
            }
        }

        /**
         * Where the curve has the parts at every half tick once its turns are spread, null where it is as it was.
         */
        private double[][][] spread;
        private double[][][] raws;
        private double[] over;

        /**
         * Over how much each pose may be spread, at every half tick from the start of the animation: half of it on each side,
         * so as many half ticks as ticks in all. Less where the parts turn back so soon that they would not go as far any
         * more. The least of those of all the parts goes for each of them: what moves together still does.
         *
         * @param span ticks of the animation
         */
        double[] reach(int span) {
            int most = this.loop ? SPREAD_LOOP : SPREAD_ONCE;
            double[] all = new double[this.loop ? 2 * this.length : 2 * span + 1];
            Arrays.fill(all, most);
            if (!spreads()) {
                return all;
            }
            int count = halves();
            double[][] followed = followed(this);
            // only the parts that go furthest are looked at: the others have less to lose
            int[] parts = Arrays.stream(followed).mapToInt(point -> (int) point[3]).distinct().toArray();
            for (double[] point : followed) {
                for (int i = 0; i < parts.length; i++) {
                    if (parts[i] == (int) point[3]) {
                        point[3] = i;
                        break;
                    }
                }
            }
            double[][][] poses = raws(count, parts);
            double[][][] at = new double[count][][];
            for (int h = 0; h < count; h++) {
                at[h] = placed(poses[h], followed);
            }
            double[] own = own(count);
            double[] reach = turning(poses, count, most);
            int around = 2 * SPREAD_AROUND;
            double[][] was = new double[count][];
            boolean[] check = new boolean[count];
            Arrays.fill(check, true);
            double[] now = null;
            double[][][] there = new double[count][][];
            for (int round = 0; round < 12; round++) {
                double[] before = now;
                now = even(least(reach, own));
                boolean[] moved = new boolean[count];
                for (int h = 0; h < count; h++) {
                    if (before == null || now[h] != before[h]) {
                        double[][] mean = mean(poses, h, now[h], count);
                        there[h] = mean == poses[h] ? at[h] : placed(mean, followed);
                        moved[h] = true;
                    }
                }
                boolean shorter = false;
                double[] less = reach.clone();
                for (int h = 0; h < count; h++) {
                    if (now[h] > 0 && (round == 0 || near(moved, h, around + most, count))) {
                        was[h] = was[h] == null ? ranges(at, h, around, count) : was[h];
                        check[h] = shortens(was[h], there, h, around + most, count);
                    } else if (now[h] <= 0) {
                        check[h] = false;
                    }
                    if (check[h]) {
                        shorter = true;
                        for (int d = -around / 2; d <= around / 2; d++) {
                            int k = this.loop ? Math.floorMod(h + d, count) : h + d;
                            if (k >= 0 && k < count) {
                                less[k] = Math.min(less[k], now[k] * 0.75 < 1 ? 0 : now[k] * 0.75);
                            }
                        }
                    }
                }
                if (!shorter) {
                    break;
                }
                reach = less;
            }
            for (int h = 0; h < count; h++) {
                all[this.loop ? (h + 2 * this.origin) % count : h] = reach[h];
            }
            return all;
        }

        /**
         * Spreads the turns, the starts and the stops of the curve over some ticks: each pose becomes the mean of those around
         * it.
         *
         * @param shared over how much, for all the parts of the animation (see {@link #reach})
         */
        private void spread(int[] shared) {
            if (!spreads()) {
                return;
            }
            int count = halves();
            double[] reach = own(count);
            for (int h = 0; h < count; h++) {
                reach[h] = Math.min(reach[h], shared[this.loop ? (h + 2 * this.origin) % count : Math.min(h, shared.length - 1)]);
            }
            this.over = even(reach);
            this.raws = new double[count][][];
            this.spread = new double[count][][];
        }

        /**
         * The curve at a half tick once its turns are spread, worked out when it is asked for: only the ends of the pieces are
         * once these are known.
         */
        private double[][] spreadAt(int h) {
            if (this.spread[h] == null) {
                int count = this.spread.length;
                int side = (int) Math.ceil(this.over[h]);
                for (int d = -side; d <= side; d++) {
                    int i = this.loop ? Math.floorMod(h + d, count) : Math.max(0, Math.min(count - 1, h + d));
                    if (this.raws[i] == null) {
                        this.raws[i] = raw(i / 2.0, false);
                    }
                }
                this.spread[h] = mean(this.raws, h, this.over[h], count);
            }
            return this.spread[h];
        }

        private boolean spreads() {
            return this.curved && (this.loop ? SPREAD_LOOP : SPREAD_ONCE) > 0 && this.length >= 4 && this.length <= TOO_LONG
                    && this.stretches.stream().anyMatch(stretch -> !stretch.still);
        }

        private int halves() {
            return 2 * this.length + (this.loop ? 0 : 1);
        }

        /**
         * What these parts alone ask for: nothing spread across a jump, nor where a part shows nothing, nor on a way somewhere
         * else at once, nor from before the start or after the end of a gesture.
         */
        private double[] own(int count) {
            double[] own = new double[count];
            Arrays.fill(own, this.loop ? SPREAD_LOOP : SPREAD_ONCE);
            for (Stretch stretch : this.stretches) {
                if (stretch.jump) {
                    own[2 * stretch.from] = 0;
                    if (this.loop || stretch.from > 0) {
                        // nor just before it: the parts are not on their way there yet
                        own[Math.floorMod(2 * stretch.from - 1, count)] = 0;
                    }
                }
                if (gap(this.channel, stretch.start, stretch.end) > ELSEWHERE * stretch.ticks() || hides(stretch.start) || hides(stretch.end)) {
                    for (int h = 2 * stretch.from; h <= 2 * stretch.to; h++) {
                        own[this.loop ? h % count : h] = 0;
                    }
                }
            }
            if (!this.loop) {
                own[0] = 0;
                own[count - 1] = 0;
            }
            return own;
        }

        /**
         * Over how much each pose may be spread before a part turns too far within it.
         */
        private double[] turning(double[][][] poses, int count, int most) {
            double[] step = new double[count];
            for (int h = 0; h < count; h++) {
                double[][] here = poses[h];
                double[][] next = poses[this.loop ? (h + 1) % count : Math.min(count - 1, h + 1)];
                for (int p = 0; p < here.length; p++) {
                    double[] by = change(here[p], next[p], 1);
                    step[h] = Math.max(step[h], length(new double[]{by[6], by[7], by[8]}) + length(new double[]{by[9], by[10], by[11]}));
                }
            }
            double[] out = new double[count];
            for (int h = 0; h < count; h++) {
                double turned = 0;
                while (out[h] < most) {
                    int before = h - 1 - (int) out[h];
                    int after = h + (int) out[h];
                    turned += this.loop ? step[Math.floorMod(before, count)] + step[after % count] : (before < 0 ? 0 : step[before]) + (after >= count ? 0 : step[after]);
                    if (turned > SPREAD_TURN) {
                        break;
                    }
                    out[h]++;
                }
            }
            return out;
        }

        private static double[] least(double[] a, double[] b) {
            double[] out = a.clone();
            for (int h = 0; h < out.length; h++) {
                out[h] = Math.min(a[h], b[h]);
            }
            return out;
        }

        /**
         * Two poses next to each other are spread over almost as long.
         */
        private double[] even(double[] reach) {
            int count = reach.length;
            double[] out = reach.clone();
            for (int pass = 0; pass < (this.loop ? 2 : 1); pass++) {
                for (int h = 0; h < count; h++) {
                    if (h > 0 || this.loop) {
                        out[h] = Math.min(out[h], out[h == 0 ? count - 1 : h - 1] + 1);
                    }
                }
                for (int h = count - 1; h >= 0; h--) {
                    if (h < count - 1 || this.loop) {
                        out[h] = Math.min(out[h], out[h == count - 1 ? 0 : h + 1] + 1);
                    }
                }
            }
            return out;
        }

        private double[][] placed(double[][] poses, double[][] followed) {
            double[][] out = new double[followed.length][];
            for (int k = 0; k < out.length; k++) {
                out[k] = place(poses[(int) followed[k][3]], followed[k]);
            }
            return out;
        }

        /**
         * Whether a part shows nothing there: what it does is not seen.
         */
        private boolean hides(double[][] poses) {
            for (int p = 0; p < poses.length; p++) {
                double most = 0;
                double[] rest = this.channel.rest[p];
                most = Math.max(Math.abs(rest[7]), Math.max(Math.abs(rest[8]), Math.abs(rest[9])));
                for (double[][] target : this.channel.targets) {
                    most = Math.max(most, Math.max(Math.abs(target[p][7]), Math.max(Math.abs(target[p][8]), Math.abs(target[p][9]))));
                }
                if (Math.max(Math.abs(poses[p][7]), Math.max(Math.abs(poses[p][8]), Math.abs(poses[p][9]))) < 0.08 * most) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The mean of the poses around one, the nearest counting most.
         */
        private double[][] mean(double[][][] poses, int h, double reach, int count) {
            if (reach < 1) {
                return poses[h];
            }
            int side = (int) Math.ceil(reach);
            double[][] middle = poses[h];
            double[][] out = new double[middle.length][14];
            double total = 0;
            for (int d = -side; d <= side; d++) {
                double weight = 1 + Math.cos(Math.PI * d / (reach + 1));
                if (Math.abs(d) >= reach + 1) {
                    continue;
                }
                total += weight;
                double[][] there = poses[this.loop ? Math.floorMod(h + d, count) : Math.max(0, Math.min(count - 1, h + d))];
                for (int p = 0; p < out.length; p++) {
                    double left = 0;
                    double right = 0;
                    for (int c = 0; c < 4; c++) {
                        left += there[p][3 + c] * middle[p][3 + c];
                        right += there[p][10 + c] * middle[p][10 + c];
                    }
                    for (int c = 0; c < 14; c++) {
                        out[p][c] += weight * (c >= 3 && c < 7 && left < 0 || c >= 10 && right < 0 ? -there[p][c] : there[p][c]);
                    }
                }
            }
            for (int p = 0; p < out.length; p++) {
                for (int c = 0; c < 14; c++) {
                    out[p][c] /= total;
                }
                for (int o = 3; o <= 10; o += 7) {
                    double size = Math.sqrt(out[p][o] * out[p][o] + out[p][o + 1] * out[p][o + 1] + out[p][o + 2] * out[p][o + 2] + out[p][o + 3] * out[p][o + 3]);
                    for (int c = o; c < o + 4; c++) {
                        out[p][c] /= size;
                    }
                }
                settled(out[p], middle[p]);
            }
            return out;
        }

        /**
         * The curve at every half tick, before its turns are spread: these parts only, or all of them.
         */
        private double[][][] raws(int count, int[] parts) {
            double[][][] out = new double[count][][];
            int n = this.stretches.size();
            for (int h = 0, i = 0; h < count; h++) {
                while (i < n - 1 && h >= 2 * this.stretches.get(i).to) {
                    i++;
                }
                Stretch stretch = this.stretches.get(i);
                out[h] = on(stretch, Math.max(0, Math.min(1, (h / 2.0 - stretch.from) / stretch.ticks())), parts);
            }
            return out;
        }

        /**
         * Whether one of these changed around an instant.
         */
        private boolean near(boolean[] moved, int h, int around, int count) {
            for (int d = -around; d <= around; d++) {
                int i = this.loop ? Math.floorMod(h + d, count) : Math.max(0, Math.min(count - 1, h + d));
                if (moved[i]) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Whether the points go less far around an instant than they did, by more than they may. What is spread takes longer to
         * go as far: it is given that time.
         *
         * @param was how far each of them went
         */
        private boolean shortens(double[] was, double[][][] now, int h, int around, int count) {
            double[] is = ranges(now, h, around, count);
            for (int k = 0; k < was.length; k++) {
                if (16 * (was[k] - is[k]) > Math.max(NEAR, SHORTER * 16 * was[k])) {
                    return true;
                }
            }
            return false;
        }

        /**
         * How far each point goes around an instant.
         */
        private double[] ranges(double[][][] at, int h, int around, int count) {
            double[] out = new double[at[h].length];
            for (int k = 0; k < out.length; k++) {
                double x0 = Double.MAX_VALUE, y0 = x0, z0 = x0, x1 = -x0, y1 = x1, z1 = x1;
                for (int d = -around; d <= around; d++) {
                    int i = h + d;
                    double[] p = at[this.loop ? i < 0 || i >= count ? Math.floorMod(i, count) : i : Math.max(0, Math.min(count - 1, i))][k];
                    x0 = Math.min(x0, p[0]);
                    y0 = Math.min(y0, p[1]);
                    z0 = Math.min(z0, p[2]);
                    x1 = Math.max(x1, p[0]);
                    y1 = Math.max(y1, p[1]);
                    z1 = Math.max(z1, p[2]);
                }
                out[k] = length(new double[]{x1 - x0, y1 - y0, z1 - z0});
            }
            return out;
        }

        private boolean jumping;

        private void stretch(int from, int to, double[][] start, double[][] end, int begin, int stop) {
            if (from >= begin && to <= stop) {
                this.stretches.add(new Stretch(from - begin, to - begin, start, end, this.jumping));
            }
            this.jumping = false;
        }

        private static double[][] between(double[][] from, double[][] to, int since, int over, int time) {
            double progress = over <= 0 ? 1 : Math.min(1, (time - since) / (double) over);
            if (progress >= 1) {
                return to;
            }
            double[][] out = new double[from.length][];
            for (int p = 0; p < out.length; p++) {
                out[p] = interpolate(from[p], to[p], progress);
            }
            return out;
        }

        /**
         * Puts together the stretches that follow each other in the same line at the same speed, and works out their speeds.
         */
        private void join() {
            for (Stretch stretch : this.stretches) {
                stretch.still = gap(this.channel, stretch.start, stretch.end) <= STILL;
            }
            for (int i = 0; i + 1 < this.stretches.size(); i++) {
                Stretch a = this.stretches.get(i);
                Stretch b = this.stretches.get(i + 1);
                if (a.still && b.still && !b.jump) {
                    Stretch both = new Stretch(a.from, b.to, a.start, b.end, a.jump);
                    both.still = gap(this.channel, a.start, b.end) <= STILL;
                    if (both.still) {
                        this.stretches.set(i, both);
                        this.stretches.remove(i + 1);
                        i--;
                    }
                }
            }
            if (this.rides != null) {
                for (Stretch stretch : this.stretches) {
                    stretch.start = seen(stretch.start, stretch.from);
                    stretch.end = seen(stretch.end, stretch.to);
                    stretch.still = gap(this.channel, stretch.start, stretch.end) <= STILL;
                }
            }
            for (Stretch stretch : this.stretches) {
                stretch.speed = new double[stretch.start.length][];
                for (int p = 0; p < stretch.speed.length; p++) {
                    stretch.speed[p] = stretch.still ? new double[12] : change(stretch.start[p], stretch.end[p], 1.0 / stretch.ticks());
                }
                stretch.first = stretch.speed;
                stretch.last = stretch.speed;
            }
        }

        /**
         * Poses as written, seen from what the parts hold on to.
         */
        private double[][] seen(double[][] poses, double time) {
            double[][] out = poses.clone();
            for (int p = 0; p < out.length; p++) {
                if (this.rides[p] != null) {
                    out[p] = Ride.from(Ride.at(this.rides[p].written, time + this.origin, this.loop), poses[p]);
                }
            }
            return out;
        }

        /**
         * Poses seen from what the parts hold on to, put back in the model with it as drawn.
         */
        private double[][] carried(double[][] poses, double time) {
            if (this.rides == null) {
                return poses;
            }
            double[][] out = poses.clone();
            for (int p = 0; p < out.length; p++) {
                if (this.rides[p] != null) {
                    out[p] = Ride.with(Ride.at(this.rides[p].drawn, time + this.origin, this.loop), poses[p]);
                }
            }
            return out;
        }

        /**
         * How fast the curve goes through each point: not at all where the motion turns back or rests, else the speed of the
         * parabola through the points around it, no more than what keeps the curve between them.
         */
        private void slopes() {
            int n = this.stretches.size();
            double[][] zero = new double[this.channel.rest.length][12];
            for (int i = 0; i < n; i++) {
                Stretch next = this.stretches.get(i);
                if (i == 0 && !this.loop) {
                    // from rest, unless a loop left it somewhere else
                    if (!this.channel.mixed && !next.jump) {
                        next.first = zero;
                    }
                    continue;
                }
                Stretch before = this.stretches.get(Math.floorMod(i - 1, n));
                if (next.jump || next.still && next.ticks() == 1 && jumpsAfter(i)) {
                    // nothing to slow down for: it is about to be somewhere else at once (a wheel that starts its turn over)
                    continue;
                }
                double through = n == 1 ? 1 : through(before, next);
                if (through <= 0) {
                    before.last = zero;
                    next.first = zero;
                    continue;
                }
                double a = before.ticks();
                double b = next.ticks();
                double[][] slope = new double[zero.length][12];
                for (int p = 0; p < slope.length; p++) {
                    for (int c = 0; c < 12; c++) {
                        slope[p][c] = through * (b * before.speed[p][c] + a * next.speed[p][c]) / (a + b);
                    }
                }
                for (int less = 0; less < 12 && overshoots(before, next, slope); less++) {
                    for (double[] of : slope) {
                        for (int c = 0; c < 12; c++) {
                            of[c] *= 0.7;
                        }
                    }
                }
                before.last = slope;
                next.first = slope;
            }
            if (!this.loop && n > 0) {
                this.stretches.get(n - 1).last = zero;
            }
            for (int i = 0; i < n; i++) {
                Stretch stretch = this.stretches.get(i);
                if (hides(stretch.start) || hides(stretch.end)) {
                    // something that grows from nothing, or shrinks to it, shows up or goes: nobody follows its speed
                    stretch.first = stretch.speed;
                    stretch.last = stretch.speed;
                    // and it does not go on growing past its size once it is there
                    if (i + 1 < n || this.loop) {
                        Stretch next = this.stretches.get((i + 1) % n);
                        next.first = sameSize(next.first);
                    }
                    if (i > 0 || this.loop) {
                        Stretch before = this.stretches.get(Math.floorMod(i - 1, n));
                        before.last = sameSize(before.last);
                    }
                }
            }
        }

        /**
         * These speeds, without that of the scale.
         */
        private static double[][] sameSize(double[][] speeds) {
            double[][] out = new double[speeds.length][];
            for (int p = 0; p < out.length; p++) {
                out[p] = speeds[p].clone();
                Arrays.fill(out[p], 3, 6, 0);
            }
            return out;
        }

        /**
         * Whether the parts jump at the end of a stretch.
         */
        private boolean jumpsAfter(int stretch) {
            int n = this.stretches.size();
            return (stretch + 1 < n || this.loop) && this.stretches.get((stretch + 1) % n).jump;
        }

        /**
         * How much of its speed the motion keeps from one stretch to the next: none when it rests on one side or turns back,
         * all of it when it goes on, less when one side is much slower than the other.
         */
        private double through(Stretch before, Stretch next) {
            if (before.still || next.still) {
                return 0;
            }
            double dot = 0;
            double a = 0;
            double b = 0;
            for (int p = 0; p < this.channel.rest.length; p++) {
                for (double[] point : this.channel.points[p]) {
                    double[] u = minus(place(before.end[p], point), place(before.start[p], point));
                    double[] v = minus(place(next.end[p], point), place(next.start[p], point));
                    dot += u[0] * v[0] + u[1] * v[1] + u[2] * v[2];
                    a += u[0] * u[0] + u[1] * u[1] + u[2] * u[2];
                    b += v[0] * v[0] + v[1] * v[1] + v[2] * v[2];
                }
            }
            double cos = dot / Math.max(1.0E-12, Math.sqrt(a * b));
            double kept = Math.max(0, Math.min(1, (cos + 0.85) / 0.35));
            double slow = Math.sqrt(a) / before.ticks();
            double fast = Math.sqrt(b) / next.ticks();
            double mean = (next.ticks() * slow + before.ticks() * fast) / (before.ticks() + next.ticks());
            return kept * Math.min(1, 2.5 * Math.min(slow, fast) / Math.max(1.0E-12, mean));
        }

        /**
         * Whether a speed at the point between two stretches takes the curve past where the frames take the parts: something
         * that rests on the ground before it leaps would go into it first.
         */
        private boolean overshoots(Stretch before, Stretch next, double[][] slope) {
            double moment = 0.05;
            double[] moved = new double[12];
            for (int p = 0; p < slope.length; p++) {
                for (int c = 0; c < 12; c++) {
                    moved[c] = slope[p][c] * moment;
                }
                double[] ahead = moved(next.start[p], moved);
                for (double[] point : this.channel.points[p]) {
                    double[] here = place(next.start[p], point);
                    double[] speed = minus(place(ahead, point), here);
                    double[] from = minus(here, place(before.start[p], point));
                    double[] to = minus(place(next.end[p], point), here);
                    double most = Math.max(PAST, 0.04 * 16 * Math.max(length(from), length(to))) / 16;
                    for (int axis = 0; axis < 3; axis++) {
                        double v = speed[axis] / moment;
                        if (past(from[axis], v * before.ticks()) > most || past(-to[axis], -v * next.ticks()) > most) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }

        /**
         * How far out of the way from 0 to {@code way} goes the cubic that leaves 0 at rest and gets to {@code way} at a speed.
         */
        private static double past(double way, double speed) {
            double most = 0;
            for (int i = 1; i < 10; i++) {
                double u = i / 10.0;
                double at = way * u * u * (3 - 2 * u) + speed * u * u * (u - 1);
                most = Math.max(most, Math.max(at - Math.max(0, way), Math.min(0, way) - at));
            }
            return most;
        }

        /**
         * Where the curve has the parts at a time from its origin; at a jump, before it or after it.
         */
        double[][] at(double time, boolean before) {
            if (this.rides != null && !this.loop && time >= this.length) {
                // all that moved is over: the parts end where they were to, not where what holds them left them
                return this.stretches.get(this.stretches.size() - 1).thither;
            }
            return carried(alone(time, before), time);
        }

        /**
         * The same, seen from what the parts hold on to.
         */
        private double[][] alone(double time, boolean before) {
            int n = this.stretches.size();
            if (n == 0) {
                return this.channel.rest;
            }
            double t = this.loop ? time - Math.floor(time / this.length) * this.length : time;
            if (this.loop && before && t == 0) {
                t = this.length;
            }
            if (this.spread != null) {
                int count = this.spread.length;
                int low = (int) Math.floor(t * 2 + 1.0E-6);
                double[][] here = spreadAt(this.loop ? low % count : Math.min(count - 1, low));
                double part = t * 2 - low;
                if (part > 1.0E-6) {
                    double[][] next = spreadAt(this.loop ? (low + 1) % count : Math.min(count - 1, low + 1));
                    double[][] out = new double[here.length][];
                    for (int p = 0; p < out.length; p++) {
                        out[p] = interpolate(here[p], next[p], part);
                    }
                    return out;
                }
                if (!before || !jumpAt(t)) {
                    return here;
                }
            }
            return raw(t, before);
        }

        /**
         * Whether the parts jump at a time.
         */
        private boolean jumpAt(double t) {
            return this.stretches.stream().anyMatch(stretch -> stretch.jump && (stretch.from == t || this.loop && stretch.from == 0 && t == this.length));
        }

        /**
         * The curve through the frames, before its turns are spread.
         */
        private double[][] raw(double time, boolean before) {
            int n = this.stretches.size();
            double t = this.loop && !(before && time == this.length) ? time - Math.floor(time / this.length) * this.length : time;
            for (int i = 0; i < n; i++) {
                Stretch stretch = this.stretches.get(i);
                if (t < stretch.to || before && t == stretch.to || i == n - 1) {
                    return on(stretch, Math.max(0, Math.min(1, (t - stretch.from) / stretch.ticks())));
                }
            }
            throw new IllegalStateException();
        }

        private double[][] on(Stretch stretch, double u) {
            return on(stretch, u, null);
        }

        private double[][] on(Stretch stretch, double u, int[] parts) {
            if (parts == null && (stretch.still || u <= 0)) {
                return stretch.start;
            }
            if (parts == null && u >= 1) {
                return stretch.end;
            }
            double[][] out = new double[parts == null ? stretch.start.length : parts.length][];
            for (int i = 0; i < out.length; i++) {
                int p = parts == null ? i : parts[i];
                out[i] = stretch.still || u <= 0 ? stretch.start[p] : u >= 1 ? stretch.end[p]
                        : !this.curved ? interpolate(stretch.start[p], stretch.end[p], u)
                        : hermite(stretch.start[p], stretch.end[p], stretch.first[p], stretch.speed[p], stretch.last[p], stretch.ticks(), u);
            }
            return out;
        }

        /**
         * Where the frames as written have the parts, seen from what they hold on to.
         */
        double[][] written(double time) {
            double t = this.loop ? time - Math.floor(time / this.length) * this.length : time;
            for (int i = 0; i < this.stretches.size(); i++) {
                Stretch stretch = this.stretches.get(i);
                if (t < stretch.to || i == this.stretches.size() - 1) {
                    double u = Math.max(0, Math.min(1, (t - stretch.from) / stretch.ticks()));
                    double[][] out = new double[stretch.start.length][];
                    for (int p = 0; p < out.length; p++) {
                        out[p] = interpolate(stretch.start[p], stretch.end[p], u);
                    }
                    return out;
                }
            }
            return this.channel.rest;
        }

        /**
         * Where the frames as written have one of the parts in the model, at a time from the start of the animation.
         */
        double[] writtenPose(int slot, double at) {
            int n = this.stretches.size();
            double t = this.loop ? (at - this.origin) - Math.floor((at - this.origin) / this.length) * this.length : at;
            for (int i = 0; i < n; i++) {
                Stretch stretch = this.stretches.get(i);
                if (t < stretch.to || i == n - 1) {
                    return interpolate(stretch.there[slot], stretch.thither[slot], Math.max(0, Math.min(1, (t - stretch.from) / stretch.ticks())));
                }
            }
            return this.channel.rest[slot];
        }

        /**
         * Whether some of the parts hold on to others.
         */
        boolean held() {
            return this.rides != null && Arrays.stream(this.rides).anyMatch(ride -> ride != null && ride.cuts != null);
        }

        boolean jumps() {
            return this.stretches.stream().anyMatch(stretch -> stretch.jump);
        }

        /**
         * The ticks of the motion where the frames start or arrive, and where the pieces of what the parts hold on to do: the
         * pieces between them always follow it. None lasts longer than a piece may.
         */
        int[] marks() {
            TreeSet<Integer> marks = new TreeSet<>(List.of(0, this.length));
            this.stretches.forEach(stretch -> marks.add(stretch.from));
            for (Ride ride : this.rides) {
                if (ride != null && ride.cuts != null) {
                    ride.cuts.forEach(cut -> marks.add(this.loop ? Math.floorMod(cut - this.origin, this.length) : Math.max(0, Math.min(this.length, cut))));
                }
            }
            for (int mark : List.copyOf(marks)) {
                Integer next = marks.higher(mark);
                for (int t = mark + LONGEST; next != null && t < next; t += LONGEST) {
                    marks.add(t);
                }
            }
            return marks.stream().mapToInt(Integer::intValue).toArray();
        }

        boolean moves() {
            return this.rides != null || this.stretches.stream().anyMatch(stretch -> !stretch.still || stretch.jump);
        }
    }

    /**
     * What takes a pose to another: the change of its translation, its scale and its two rotations (as turns around an
     * axis, the shortest way), times a factor.
     */
    private static double[] change(double[] a, double[] b, double factor) {
        double[] out = new double[12];
        for (int c = 0; c < 3; c++) {
            out[c] = (b[c] - a[c]) * factor;
            out[3 + c] = (b[7 + c] - a[7 + c]) * factor;
        }
        turn(a, b, 3, factor, out, 6);
        turn(a, b, 10, factor, out, 9);
        return out;
    }

    /**
     * The turn (axis times angle) that takes a rotation of a pose to that of another.
     */
    private static void turn(double[] a, double[] b, int o, double factor, double[] out, int at) {
        double ax = -a[o], ay = -a[o + 1], az = -a[o + 2], aw = a[o + 3];
        double bx = b[o], by = b[o + 1], bz = b[o + 2], bw = b[o + 3];
        double x = bw * ax + bx * aw + by * az - bz * ay;
        double y = bw * ay - bx * az + by * aw + bz * ax;
        double z = bw * az + bx * ay - by * ax + bz * aw;
        double w = bw * aw - bx * ax - by * ay - bz * az;
        double sine = Math.sqrt(x * x + y * y + z * z);
        if (sine < 1.0E-9) {
            return;
        }
        double angle = 2 * Math.atan2(sine, Math.abs(w)) * (w < 0 ? -1 : 1);
        out[at] = x / sine * angle * factor;
        out[at + 1] = y / sine * angle * factor;
        out[at + 2] = z / sine * angle * factor;
    }

    /**
     * A rotation of a pose, turned further.
     */
    private static void turned(double[] pose, int o, double x, double y, double z, double[] out) {
        double angle = Math.sqrt(x * x + y * y + z * z);
        if (angle < 1.0E-9) {
            System.arraycopy(pose, o, out, o, 4);
            return;
        }
        double s = Math.sin(angle / 2) / angle;
        double w = Math.cos(angle / 2);
        x *= s;
        y *= s;
        z *= s;
        double bx = pose[o], by = pose[o + 1], bz = pose[o + 2], bw = pose[o + 3];
        out[o] = w * bx + x * bw + y * bz - z * by;
        out[o + 1] = w * by - x * bz + y * bw + z * bx;
        out[o + 2] = w * bz + x * by - y * bx + z * bw;
        out[o + 3] = w * bw - x * bx - y * by - z * bz;
    }

    /**
     * A point of the curve between two poses: the cubic that leaves the first at a speed and reaches the second at another.
     */
    private static double[] hermite(double[] start, double[] end, double[] first, double[] mean, double[] last, double ticks, double u) {
        double leaving = u * (1 - u) * (1 - u) * ticks;
        double arriving = u * u * (u - 1) * ticks;
        double done = u * u * (3 - 2 * u) * ticks;
        double[] moved = new double[12];
        for (int c = 0; c < 12; c++) {
            moved[c] = leaving * first[c] + arriving * last[c] + done * mean[c];
        }
        return moved(start, moved);
    }

    /**
     * A pose with a {@link #change} made to it.
     */
    private static double[] moved(double[] pose, double[] change) {
        double[] out = new double[14];
        for (int c = 0; c < 3; c++) {
            out[c] = pose[c] + change[c];
            out[7 + c] = pose[7 + c] + change[3 + c];
        }
        turned(pose, 3, change[6], change[7], change[8], out);
        turned(pose, 10, change[9], change[10], change[11], out);
        return out;
    }

    // ---------- The fewest straight pieces ----------

    /**
     * The curve of a motion at every tick, seen from the points of its parts that move most, and what a piece may do there.
     */
    private static final class Seen {
        final Motion motion;
        final int length;
        final int count;
        /**
         * For each tick, each point just before then just after it, in pixels: they only differ at a jump.
         */
        final double[][][] before;
        final double[][][] after;
        final boolean[] jump;
        /**
         * For each tick, whether a piece has to end there: at a jump, and a tick after it, as a client only reads the last
         * pose of a tick.
         */
        final boolean[] stop;
        /**
         * For each tick, the stretch without a jump the next tick of the motion belongs to.
         */
        private final int[] run;
        /**
         * For each tick, how far from the curve a piece may pass off its way, and along it; and how much the speed may change
         * at once.
         */
        final double[] far;
        final double[] along;
        final double[] sudden;
        /**
         * For each tick, for each point, which way it goes (one pixel long; nothing at rest).
         */
        private final double[][][] heading;
        /**
         * For each tick, whether a piece of one tick may start there.
         */
        private final boolean[] single;
        /**
         * What a piece costs.
         */
        final double price;

        Seen(Motion motion, double[][] followed, double price) {
            this.motion = motion;
            this.length = motion.length;
            this.count = followed.length;
            this.price = price * Math.pow(Math.max(1, motion.channel.parts.length / MANY), 0.35);
            int n = this.length;
            this.before = new double[n + 1][][];
            this.after = new double[n + 1][][];
            this.jump = new boolean[n + 1];
            this.stop = new boolean[n + 1];
            for (Stretch stretch : motion.stretches) {
                this.jump[stretch.from] |= stretch.jump;
            }
            if (motion.loop) {
                this.jump[n] = this.jump[0];
            }
            this.run = new int[n];
            for (int t = 0, id = 0; t < n; t++) {
                if (t > 0 && this.jump[t]) {
                    id++;
                }
                this.run[t] = id;
            }
            if (motion.loop && !this.jump[0]) {
                int lastRun = this.run[n - 1];
                for (int t = n - 1; t >= 0 && this.run[t] == lastRun; t--) {
                    this.run[t] = 0;
                }
            }
            for (int t = 0; t <= n; t++) {
                this.stop[t] |= this.jump[t];
                if (this.jump[t] && (motion.loop || t < n)) {
                    this.stop[motion.loop ? (t + 1) % n : t + 1] = true;
                }
            }
            if (motion.loop) {
                this.stop[n] = this.stop[0];
            }
            for (int t = 0; t <= n; t++) {
                this.after[t] = points(motion.at(t, false), followed);
                this.before[t] = this.jump[t] || t == n && motion.loop ? points(motion.at(t, true), followed) : this.after[t];
            }
            double[] speed = new double[n];
            // how the parts move by themselves, seen from what they hold on to
            boolean held = motion.held();
            double[] ownSpeed = new double[n];
            for (int t = 0; t < n; t++) {
                speed[t] = apart(this.after[t], this.before[t + 1]);
                ownSpeed[t] = !held ? speed[t] : apart(points(motion.alone(t, false), followed), points(motion.alone(t + 1, true), followed));
            }
            this.heading = new double[n + 1][this.count][3];
            this.single = new boolean[n + 1];
            double[] cornered = new double[n + 1];
            if (held) {
                int[] marks = motion.marks();
                for (int m = 0; m + 1 < marks.length; m++) {
                    this.single[marks[m]] = marks[m + 1] == marks[m] + 1;
                    for (int t = marks[m] + 1; t < marks[m + 1]; t++) {
                        double progress = (t - marks[m]) / (double) (marks[m + 1] - marks[m]);
                        for (int k = 0; k < this.count; k++) {
                            double[] a = this.after[marks[m]][k];
                            double[] b = this.before[marks[m + 1]][k];
                            cornered[t] = Math.max(cornered[t], length(new double[]{a[0] + (b[0] - a[0]) * progress - this.after[t][k][0],
                                    a[1] + (b[1] - a[1]) * progress - this.after[t][k][1], a[2] + (b[2] - a[2]) * progress - this.after[t][k][2]}));
                        }
                    }
                }
            }
            boolean root = motion.channel.root();
            this.far = new double[n + 1];
            this.along = new double[n + 1];
            this.sudden = new double[n + 1];
            for (int t = 0; t <= n; t++) {
                // the motion around: its top speed and the way it goes
                double top = 0;
                double way = 0;
                for (int side = 0; side < 2; side++) {
                    int near = tick(side == 0 ? t : t - 1);
                    for (int d = 0; d < AROUND && near >= 0; d++) {
                        int s = tick(side == 0 ? t + d : t - 1 - d);
                        if (s < 0 || this.run[s] != this.run[near]) {
                            break;
                        }
                        top = Math.max(top, speed[s]);
                        way += ownSpeed[s];
                    }
                }
                this.far[t] = Math.max(NEAR, Math.min(FAR, SMALL * way));
                this.along[t] = this.far[t];
                if (held) {
                    // what goes with another part strays from it as little as it can
                    this.far[t] = Math.max(this.far[t], 1.05 * cornered[t]);
                    this.along[t] = this.far[t];
                } else {
                    this.far[t] = Math.max(this.far[t], Math.min(OFF_ITS_WAY, LARGE * way));
                    this.along[t] = Math.max(this.along[t], Math.min(ALONG_ITS_WAY, LARGE * way));
                    double[][] on = this.after[t];
                    double[][] next = tick(t) < 0 || this.jump[t] ? on : this.before[t + 1 > n ? 1 : t + 1];
                    double[][] last = tick(t - 1) < 0 || this.jump[t] ? on : this.after[t == 0 ? n - 1 : t - 1];
                    for (int k = 0; k < this.count; k++) {
                        double[] way1 = minus(next[k], last[k]);
                        double long1 = length(way1);
                        double[] heading = this.heading[t][k];
                        for (int c = 0; c < 3 && long1 > 2 * STILL; c++) {
                            heading[c] = way1[c] / long1;
                        }
                    }
                }
                // what pieces of a few ticks cannot help: a motion that turns back within a moment
                double own = 0;
                int ahead = tick(t + 2);
                int behind = tick(t - 3);
                if (ahead >= 0 && behind >= 0 && tick(t) >= 0 && this.run[ahead] == this.run[behind] && !this.jump[t]) {
                    double[][] here = this.after[t];
                    double[][] then = this.before[ahead + 1];
                    double[][] once = this.after[behind];
                    for (int k = 0; k < this.count; k++) {
                        double sum = 0;
                        for (int c = 0; c < 3; c++) {
                            double d = (then[k][c] - 2 * here[k][c] + once[k][c]) / 3;
                            sum += d * d;
                        }
                        own = Math.max(own, Math.sqrt(sum));
                    }
                }
                this.sudden[t] = Math.max(root ? UNSEEN_ROOT : UNSEEN, Math.max((root ? SHARE_ROOT : SHARE) * top, OWN * own));
            }
        }

        /**
         * The tick of the motion a time falls in, -1 out of it.
         */
        private int tick(int t) {
            return this.motion.loop ? Math.floorMod(t, this.length) : t < 0 || t >= this.length ? -1 : t;
        }

        /**
         * Where the points are just after a time, then just before it.
         */
        double[][] after(int t) {
            return this.after[this.motion.loop ? t % this.length : t];
        }

        double[][] before(int t) {
            if (!this.motion.loop) {
                return this.before[t];
            }
            int index = t % this.length;
            return this.before[index == 0 && t > 0 ? this.length : index];
        }

        int index(int t) {
            return this.motion.loop ? t % this.length : t;
        }

        private double[][] points(double[][] poses, double[][] followed) {
            double[][] out = new double[followed.length][];
            for (int k = 0; k < out.length; k++) {
                double[] at = place(poses[(int) followed[k][3]], followed[k]);
                out[k] = new double[]{at[0] * 16, at[1] * 16, at[2] * 16};
            }
            return out;
        }
    }

    /**
     * The points of a motion that go furthest: at most two of a part, and {@link #POINTS} in all.
     */
    private static double[][] followed(Motion motion) {
        Channel channel = motion.channel;
        List<double[]> all = new ArrayList<>();
        for (int p = 0; p < channel.points.length; p++) {
            List<double[]> ofPart = new ArrayList<>();
            for (double[] point : channel.points[p]) {
                double way = 0;
                for (Stretch stretch : motion.stretches) {
                    way += length(minus(place(stretch.end[p], point), place(stretch.start[p], point)));
                }
                ofPart.add(new double[]{point[0], point[1], point[2], p, way});
            }
            ofPart.sort(Comparator.comparingDouble(k -> -k[4]));
            all.add(ofPart.get(0));
            if (ofPart.size() > 1) {
                all.add(ofPart.get(ofPart.size() - 1));
            }
        }
        all.sort(Comparator.comparingDouble(k -> -k[4]));
        return all.subList(0, Math.min(POINTS, all.size())).toArray(double[][]::new);
    }

    /**
     * Cuts a curve into pieces, by the least total of what each piece costs (one, nothing for parts at rest, more when it
     * strays from the curve) and of what each change of speed between two of them costs (one for the most an eye
     * forgives, growing as its square).
     */
    private static final class Cutter {
        final Seen seen;
        final int start;
        final int end;
        final boolean root;
        /**
         * For each tick, for each length, the cost of the best way to it whose last piece has that length, and the length of
         * the piece before.
         */
        final double[][] cost;
        final byte[][] previous;

        Cutter(Seen seen, int start, int end) {
            this.seen = seen;
            this.start = start;
            this.end = end;
            this.root = seen.motion.channel.root();
            this.cost = new double[end - start + 1][LONGEST + 1];
            this.previous = new byte[end - start + 1][LONGEST + 1];
            for (double[] row : this.cost) {
                Arrays.fill(row, Double.MAX_VALUE);
            }
        }

        /**
         * Whether the motion is so quick there that even the shortest piece passes too far from the curve: it takes one of a
         * single tick to follow it.
         */
        private boolean leaps(int from) {
            if (!this.seen.motion.loop && (from < 0 || from + SHORTEST > this.seen.length)) {
                return false;
            }
            int start = from < 0 ? from + this.seen.length : from;
            return !this.seen.stop[this.seen.index(start + 1)] && piece(start, SHORTEST) == Double.MAX_VALUE;
        }

        /**
         * What a piece costs, or the largest number when there can be none there.
         */
        double piece(int from, int ticks) {
            if (ticks < SHORTEST && !writtenShort(from, ticks) && !leaps(from) && !leaps(from - 1)) {
                return Double.MAX_VALUE;
            }
            double[][] a = this.seen.after(from);
            double[][] b = this.seen.before(from + ticks);
            double worst = 0;
            for (int t = 1; t < ticks; t++) {
                int index = this.seen.index(from + t);
                double[][] on = this.seen.after(from + t);
                double progress = t / (double) ticks;
                double off = 0;
                double forth = 0;
                for (int k = 0; k < a.length; k++) {
                    double x = a[k][0] + (b[k][0] - a[k][0]) * progress - on[k][0];
                    double y = a[k][1] + (b[k][1] - a[k][1]) * progress - on[k][1];
                    double z = a[k][2] + (b[k][2] - a[k][2]) * progress - on[k][2];
                    double[] heading = this.seen.heading[index][k];
                    double d = x * heading[0] + y * heading[1] + z * heading[2];
                    forth = Math.max(forth, Math.abs(d));
                    off = Math.max(off, x * x + y * y + z * z - d * d);
                }
                worst = Math.max(worst, Math.max(Math.sqrt(off) / this.seen.far[index], forth / this.seen.along[index]));
                if (worst > 1.25) {
                    return Double.MAX_VALUE;
                }
            }
            return (rests(from, ticks) && !this.root ? 0.02 : this.seen.price) + STRAYING * worst * worst;
        }

        /**
         * Whether a piece leaves the parts where they are: it is not sent, and costs nothing.
         */
        private boolean rests(int from, int ticks) {
            return apart(this.seen.after(from), this.seen.before(from + ticks)) <= STILL;
        }

        /**
         * Whether it leaves them where they are though the curve does move, too little to see: once, not again and again.
         */
        private boolean drifts(int from, int ticks) {
            double gap = apart(this.seen.after(from), this.seen.before(from + ticks));
            return gap <= STILL && gap > EXACTLY_STILL;
        }

        /**
         * A piece of a single tick is only for a motion written so, or next to a jump.
         */
        private boolean writtenShort(int from, int ticks) {
            int a = this.seen.index(from);
            int b = this.seen.index(from + ticks);
            if (this.seen.stop[a] || this.seen.stop[b] || this.seen.single[a]) {
                return true;
            }
            boolean starts = false;
            boolean ends = false;
            for (Stretch stretch : this.seen.motion.stretches) {
                starts |= stretch.from == a && stretch.ticks() <= SHORTEST;
                ends |= (stretch.to == b || stretch.to == this.seen.length && b == 0) && stretch.ticks() <= SHORTEST;
            }
            return starts && ends;
        }

        /**
         * What the change of speed costs between a piece of some ticks that ends at a time and one that starts there; 0 ticks
         * for rest.
         */
        double joint(int before, int t, int after) {
            int index = this.seen.index(t);
            if (this.seen.jump[index]) {
                return 0;
            }
            double[][] here = this.seen.after(t);
            double[][] once = before == 0 ? here : this.seen.after(t - before);
            double[][] then = after == 0 ? here : this.seen.before(t + after);
            double most = 0;
            for (int k = 0; k < here.length; k++) {
                double sum = 0;
                for (int c = 0; c < 3; c++) {
                    double d = (after == 0 ? 0 : (then[k][c] - here[k][c]) / after) - (before == 0 ? 0 : (here[k][c] - once[k][c]) / before);
                    sum += d * d;
                }
                most = Math.max(most, sum);
            }
            boolean corner = (before == 0 || before > SHORTEST) && (after == 0 || after > SHORTEST);
            return jolt(most, corner ? Math.max(this.root ? UNSEEN_ROOT : UNSEEN, CORNER * this.seen.sudden[index]) : this.seen.sudden[index]);
        }

        /**
         * Goes on from a piece of {@code first} ticks that ends at a time, or from there with nothing before it (0), at rest or
         * not.
         */
        void run(int from, int first, boolean restBefore) {
            if (first > 0) {
                this.cost[from - this.start][first] = 0;
            }
            for (int t = from; t < this.end; t++) {
                double[] ways = this.cost[t - this.start];
                boolean begins = t == from && first == 0;
                boolean any = begins;
                for (int m = 1; m <= LONGEST && !any; m++) {
                    any = ways[m] < Double.MAX_VALUE;
                }
                if (!any) {
                    continue;
                }
                boolean[] drifted = new boolean[LONGEST + 1];
                for (int m = 1; m <= LONGEST && !this.root; m++) {
                    drifted[m] = ways[m] < Double.MAX_VALUE && t - m >= this.start && drifts(t - m, m);
                }
                for (int n = 1; n <= LONGEST && t + n <= this.end; n++) {
                    if (n > 1 && this.seen.stop[this.seen.index(t + n - 1)]) {
                        break;
                    }
                    double piece = piece(t, n);
                    if (piece == Double.MAX_VALUE) {
                        continue;
                    }
                    boolean drifts = !this.root && drifts(t, n);
                    double best = Double.MAX_VALUE;
                    int by = 0;
                    if (begins) {
                        best = restBefore ? joint(0, t, n) : 0;
                    } else {
                        for (int m = 1; m <= LONGEST; m++) {
                            if (ways[m] < best) {
                                double way = ways[m] + joint(m, t, n) + (drifts && drifted[m] ? this.seen.price : 0);
                                if (way < best) {
                                    best = way;
                                    by = m;
                                }
                            }
                        }
                    }
                    if (best < Double.MAX_VALUE) {
                        this.cost[t + n - this.start][n] = best + piece;
                        this.previous[t + n - this.start][n] = (byte) by;
                    }
                }
            }
        }

        /**
         * The best way to the end: the ticks its pieces start at, then the end. Null when there is none.
         *
         * @param until where to stop going back
         * @param next  the length of the piece that follows the end, 0 for none
         * @param rest  whether the parts rest after the end
         */
        List<Integer> best(int until, int next, boolean rest) {
            double best = Double.MAX_VALUE;
            int last = 0;
            for (int n = 1; n <= LONGEST; n++) {
                double way = this.cost[this.end - this.start][n];
                if (way < Double.MAX_VALUE) {
                    way += next > 0 || rest ? joint(n, this.end, next) : 0;
                    if (way < best) {
                        best = way;
                        last = n;
                    }
                }
            }
            if (last == 0) {
                return null;
            }
            this.total = best;
            List<Integer> out = new ArrayList<>();
            out.add(this.end);
            for (int t = this.end, n = last; t > until && n > 0; ) {
                int m = this.previous[t - this.start][n];
                t -= n;
                out.add(0, t);
                n = m;
            }
            return out;
        }

        double total;
    }

    /**
     * The ticks the pieces of a motion start at, then where the last ends, and what they cost; null when none can be found.
     */
    private static List<Integer> cut(Seen seen, double[] total) {
        Motion motion = seen.motion;
        int length = motion.length;
        if (!motion.loop || seen.jump[0]) {
            Cutter cutter = new Cutter(seen, 0, length);
            cutter.run(0, 0, !motion.loop && !motion.channel.mixed);
            List<Integer> found = cutter.best(0, 0, !motion.loop);
            total[0] = cutter.total;
            return found;
        }
        // around a loop: two rounds from anywhere, then one round again from a piece found in the middle of them
        Cutter twice = new Cutter(seen, 0, 2 * length);
        twice.run(0, 0, false);
        List<Integer> found = twice.best(0, 0, false);
        if (found == null) {
            return null;
        }
        int k = 1;
        while (k + 1 < found.size() && found.get(k) <= length / 2) {
            k++;
        }
        int from = found.get(k - 1);
        int to = found.get(k);
        if (to - from >= length) {
            return null;
        }
        Cutter once = new Cutter(seen, from, from + length);
        once.run(to, to - from, false);
        List<Integer> round = once.best(to, to - from, false);
        if (round == null) {
            return null;
        }
        round.add(0, from);
        total[0] = once.total + once.piece(from, to - from);
        return round;
    }

    /**
     * What a change of speed costs.
     *
     * @param square its square
     * @param sudden the most an eye forgives there
     */
    private static double jolt(double square, double sudden) {
        double share = square / (sudden * sudden);
        return JOLT * (share + share * share);
    }

    /**
     * What the frames as written cost, counted as the pieces are.
     */
    private static double writtenCost(Seen seen, double[][] followed) {
        Motion motion = seen.motion;
        int n = motion.stretches.size();
        double[][][] speeds = new double[n][][];
        double total = 0;
        for (int i = 0; i < n; i++) {
            Stretch stretch = motion.stretches.get(i);
            double[][] a = seen.points(stretch.start, followed);
            double[][] b = seen.points(stretch.end, followed);
            speeds[i] = new double[a.length][];
            for (int k = 0; k < a.length; k++) {
                speeds[i][k] = new double[]{(b[k][0] - a[k][0]) / stretch.ticks(), (b[k][1] - a[k][1]) / stretch.ticks(), (b[k][2] - a[k][2]) / stretch.ticks()};
            }
            total += stretch.still && !motion.channel.root() ? 0.02 : seen.price;
        }
        double[][] rest = new double[followed.length][3];
        for (int i = 0; i < n; i++) {
            Stretch stretch = motion.stretches.get(i);
            if (!stretch.jump && (i > 0 || motion.loop || !motion.channel.mixed)) {
                double change = apart(i > 0 || motion.loop ? speeds[Math.floorMod(i - 1, n)] : rest, speeds[i]);
                total += jolt(change * change, Math.max(UNSEEN_ROOT, CORNER * seen.sudden[stretch.from]));
            }
        }
        if (!motion.loop) {
            double change = apart(speeds[n - 1], rest);
            total += jolt(change * change, seen.sudden[motion.length]);
        }
        return total;
    }

    // ---------- The sets of parts of an animation ----------

    static List<Fit> fit(List<Channel> channels, boolean loop, int duration, boolean curved) {
        return fit(channels, loop, duration, curved, null, 1);
    }

    /**
     * The same for parts that something of its own also moves, all of them alike (a model that floats): their pieces draw both.
     *
     * @param sway  how far it takes them at each tick, from 0 to {@code duration}, in blocks (x, y, z); null for nothing. A
     *              smooth way, that ends where it starts in a loop
     * @param price what a piece costs: one, or more for fewer of them and sharper turns
     */
    static List<Fit> fit(List<Channel> channels, boolean loop, int duration, boolean curved, double[][] sway, double price) {
        Assembly each = new Assembly(channels, loop, duration, curved, sway, null);
        List<Fit> out = new ArrayList<>();
        for (int c = 0; c < channels.size(); c++) {
            out.add(fit(each.motion(c, null), null, price));
            each.drawn(c, out.get(c));
        }
        List<Touch> touches = each.touches();
        if (touches.stream().noneMatch(touch -> each.parts(touch))) {
            return each.keep(out);
        }
        // drawn each on its own, some would come apart: again, each after the one it holds on to
        Assembly together = new Assembly(channels, loop, duration, curved, sway, each.keep(out));
        Set<Integer> done = new HashSet<>();
        Fit[] again = new Fit[out.size()];
        while (done.size() < channels.size()) {
            int next = together.next(done, touches);
            int[][] holds = together.holds(next, done, touches);
            Motion motion = together.motion(next, holds);
            again[next] = holds == null ? out.get(next) : fit(motion, holds, price);
            together.drawn(next, again[next]);
            done.add(next);
        }
        return together.keep(List.of(again));
    }

    // ---------- Parts that hold on to each other ----------

    /**
     * Two parts of different sets that touch at rest and that the frames never take apart.
     *
     * @param a     the set of one, then its slot there
     * @param b     the set of the other, then its slot there
     * @param spot  the place where the frames keep them closest: one of {@code b}, or one of {@code a} if not {@code onB}
     * @param far   how far apart the frames take them there, in pixels
     * @param area  how much they touch
     */
    private record Touch(int a, int slotA, int b, int slotB, boolean onB, int spot, double far, int area) {
    }

    /**
     * The sets of parts of an animation, and what is known of how each is drawn.
     */
    private static final class Assembly {
        private static final int GRID = 3;
        private static final int SPOTS = GRID * GRID * GRID;

        final List<Channel> channels;
        final boolean loop;
        final int duration;
        final boolean curved;
        final int span;
        /**
         * The way of what moves all the parts alike, or null.
         */
        private final Ride sway;
        /**
         * Over how much the turns are spread (see {@link Motion#reach}): those of the parts, and those of the whole model.
         */
        private final int[] reach;
        private final int[] reachOfAll;
        private final Motion[] motions;
        private final List<Piece>[] pieces;

        @SuppressWarnings("unchecked")
        Assembly(List<Channel> channels, boolean loop, int duration, boolean curved, double[][] sway, List<Fit> known) {
            this.channels = channels;
            this.loop = loop;
            this.duration = duration;
            this.curved = curved;
            this.motions = new Motion[channels.size()];
            this.pieces = new List[channels.size()];
            int last = duration;
            for (Channel channel : channels) {
                for (int e = 0; e < channel.at.length && !this.loop; e++) {
                    last = Math.max(last, channel.at[e] + channel.over[e] + 1);
                }
            }
            this.span = last;
            this.sway = sway == null ? null : Ride.of(sway, loop);
            int[] parts = null;
            int[] all = null;
            for (int c = 0; known != null && c < known.size(); c++) {
                int[] kept = known.get(c).reach();
                parts = channels.get(c).root() || kept == null ? parts : kept;
                all = channels.get(c).root() ? kept : all;
            }
            for (Channel channel : channels) {
                if (curved && (channel.root() ? all : parts) == null) {
                    if (channel.root()) {
                        all = whole(new Motion(channel, loop, duration, true).reach(this.span));
                    } else {
                        double[] least = null;
                        for (Channel other : channels) {
                            if (!other.root()) {
                                double[] own = new Motion(other, loop, duration, true).reach(this.span);
                                least = least == null ? own : Motion.least(least, own);
                            }
                        }
                        parts = whole(least);
                    }
                }
            }
            this.reach = parts;
            this.reachOfAll = all;
        }

        private static int[] whole(double[] reach) {
            int[] out = new int[reach.length];
            for (int h = 0; h < out.length; h++) {
                out[h] = (int) reach[h];
            }
            return out;
        }

        /**
         * These pieces, with over how much the turns are spread.
         */
        List<Fit> keep(List<Fit> fits) {
            List<Fit> out = new ArrayList<>(fits);
            boolean kept = false;
            for (int c = 0; c < out.size() && this.curved; c++) {
                if (this.channels.get(c).root()) {
                    out.set(c, out.get(c).with(this.reachOfAll));
                } else if (!kept) {
                    out.set(c, out.get(c).with(this.reach));
                    kept = true;
                }
            }
            return out;
        }

        /**
         * The motion of a set, that holds on to others already drawn or not.
         */
        Motion motion(int c, int[][] holds) {
            Channel channel = this.channels.get(c);
            Ride[] rides = null;
            if (this.sway != null) {
                rides = new Ride[channel.rest.length];
                Arrays.fill(rides, this.sway);
            }
            for (int p = 0; holds != null && p < holds.length; p++) {
                if (holds[p] != null) {
                    rides = rides == null ? new Ride[holds.length] : rides;
                    rides[p] = null;
                    // the parts that hold on together share the same way
                    for (int before = 0; before < p && rides[p] == null; before++) {
                        rides[p] = Arrays.equals(holds[p], holds[before]) ? rides[before] : null;
                    }
                    rides[p] = rides[p] == null ? ride(holds[p]) : rides[p];
                }
            }
            return this.motions[c] = new Motion(channel, this.loop, this.duration, this.curved, rides, channel.root() ? this.reachOfAll : this.reach);
        }

        /**
         * Whether what these parts hold on to is drawn.
         */
        boolean ready(int[][] holds) {
            for (int p = 0; holds != null && p < holds.length; p++) {
                if (holds[p] != null && this.pieces[set(holds[p][0])] == null) {
                    return false;
                }
            }
            return true;
        }

        /**
         * The set a part is in.
         */
        private int set(int part) {
            for (int c = 0; c < this.channels.size(); c++) {
                if (Arrays.binarySearch(this.channels.get(c).parts, part) >= 0) {
                    return c;
                }
            }
            throw new IllegalArgumentException("part " + part);
        }

        void drawn(int c, Fit fit) {
            List<Piece> drawn = new ArrayList<>(CurveFitter.pieces(this.motions[c], fit));
            drawn.sort(Comparator.comparingInt(Piece::at));
            this.pieces[c] = drawn;
        }

        /**
         * Where a client draws a part of a set, at a time from the start of the animation.
         */
        double[] drawnPose(int c, int slot, double at) {
            List<Piece> drawn = this.pieces[c];
            if (drawn.isEmpty()) {
                return this.channels.get(c).rest[slot];
            }
            Piece on = null;
            for (Piece piece : drawn) {
                if (piece.at() > at) {
                    break;
                }
                on = piece;
            }
            double since;
            if (on != null) {
                since = at - on.at();
            } else if (this.loop) {
                on = drawn.get(drawn.size() - 1);
                since = at - on.at() + this.span;
            } else {
                return drawn.get(0).start()[slot];
            }
            return interpolate(on.start()[slot], on.end()[slot], on.over() == 0 ? 1 : since / on.over());
        }

        /**
         * A place on a part, from its smallest corner to its largest.
         */
        private static double[] place(Channel channel, int slot, int spot) {
            double[] low = channel.points[slot][0];
            double[] high = channel.points[slot][7];
            double[] out = new double[3];
            for (int c = 0; c < 3; c++) {
                out[c] = low[c] + (high[c] - low[c]) * (spot % GRID) / (GRID - 1);
                spot /= GRID;
            }
            return out;
        }

        /**
         * A point of the model at rest, on a part.
         */
        private static double[] on(double[] rest, double[] point) {
            double[] v = rotated(new double[]{-rest[3], -rest[4], -rest[5], rest[6]}, 0, point[0] - rest[0], point[1] - rest[1], point[2] - rest[2]);
            return rotated(new double[]{-rest[10], -rest[11], -rest[12], rest[13]}, 0, v[0] / rest[7], v[1] / rest[8], v[2] / rest[9]);
        }

        /**
         * The way of the part another one holds on to.
         *
         * @param hold that part, then where it is held, in the model at rest: a part and one of its places
         */
        private Ride ride(int[] hold) {
            int c = set(hold[0]);
            int slot = Arrays.binarySearch(this.channels.get(c).parts, hold[0]);
            double[] rest = this.channels.get(c).rest[slot];
            Channel marked = this.channels.get(set(hold[1]));
            int mark = Arrays.binarySearch(marked.parts, hold[1]);
            double[] at = CurveFitter.place(marked.rest[mark], place(marked, mark, hold[2]));
            double[] point = on(rest, at);
            int halves = 2 * this.span + (this.loop ? 0 : 1);
            double[][] written = new double[halves][];
            double[][] drawn = new double[halves][];
            for (int h = 0; h < halves; h++) {
                written[h] = Ride.way(rest, this.motions[c].writtenPose(slot, h / 2.0), point, at);
                drawn[h] = Ride.way(rest, drawnPose(c, slot, h / 2.0), point, at);
            }
            TreeSet<Integer> cuts = new TreeSet<>();
            for (Piece piece : this.pieces[c]) {
                cuts.add(piece.at());
                cuts.add(this.loop ? (piece.at() + piece.over()) % this.span : piece.at() + piece.over());
            }
            return new Ride(written, drawn, cuts);
        }

        /**
         * How two parts touch, or null when they do not, or when the frames take them apart.
         */
        private Touch touch(int[] a, int[] b) {
            Channel ofA = this.channels.get(a[0]);
            Channel ofB = this.channels.get(b[0]);
            double[] restA = ofA.rest[a[1]];
            double[] restB = ofB.rest[b[1]];
            Touch best = null;
            int area = 0;
            for (int s = 0; s < 2 * SPOTS; s++) {
                boolean onB = s < SPOTS;
                double[] at = onB ? CurveFitter.place(restB, place(ofB, b[1], s)) : CurveFitter.place(restA, place(ofA, a[1], s - SPOTS));
                if (!inside(onB ? on(restA, at) : on(restB, at), onB ? ofA.points[a[1]] : ofB.points[b[1]], onB ? restA : restB)) {
                    continue;
                }
                area++;
                Touch touch = new Touch(a[0], a[1], b[0], b[1], onB, onB ? s : s - SPOTS, 0, 0);
                double far = apart(touch, true, best == null ? HOLDING : Math.min(HOLDING, best.far()));
                if (far <= HOLDING && (best == null || far < best.far())) {
                    best = new Touch(a[0], a[1], b[0], b[1], touch.onB(), touch.spot(), far, 0);
                }
            }
            return best == null || !follows(best) ? null
                    : new Touch(best.a(), best.slotA(), best.b(), best.slotB(), best.onB(), best.spot(), best.far(), area);
        }

        /**
         * Whether the frames take the place where two parts touch somewhere, and one part with the other: a part that stays
         * where it is while its neighbour stirs does not hold on to it.
         */
        private boolean follows(Touch touch) {
            double[] rest = this.channels.get(touch.a()).rest[touch.slotA()];
            double[] on = on(rest, spot(touch));
            // from where the animation has it first: a loop may hold a part still somewhere else than at rest
            double[] at = CurveFitter.place(this.motions[touch.a()].writtenPose(touch.slotA(), 0), on);
            double[] last = at;
            double way = 0;
            double reach = 0;
            int step = 1 + this.span / 200;
            for (int t = 0; t <= this.span; t += step) {
                double[] here = CurveFitter.place(this.motions[touch.a()].writtenPose(touch.slotA(), t), on);
                way += length(minus(here, last));
                reach = Math.max(reach, length(minus(here, at)));
                last = here;
            }
            return way * 16 >= CARRIED && touch.far() <= FOLLOWING * reach * 16;
        }

        /**
         * Where two parts touch, in the model at rest.
         */
        private double[] spot(Touch touch) {
            int c = touch.onB() ? touch.b() : touch.a();
            int slot = touch.onB() ? touch.slotB() : touch.slotA();
            return CurveFitter.place(this.channels.get(c).rest[slot], place(this.channels.get(c), slot, touch.spot()));
        }

        /**
         * Whether a place is in a part, or against it.
         */
        private static boolean inside(double[] at, double[][] corners, double[] rest) {
            for (int c = 0; c < 3; c++) {
                double margin = 0.03 / Math.abs(rest[7 + c]);
                if (at[c] < corners[0][c] - margin || at[c] > corners[7][c] + margin) {
                    return false;
                }
            }
            return true;
        }

        /**
         * How far apart two parts go where they touch, in pixels, as written or as drawn.
         *
         * @param enough not worth going on above it
         */
        private double apart(Touch touch, boolean written, double enough) {
            double[] restA = this.channels.get(touch.a()).rest[touch.slotA()];
            double[] restB = this.channels.get(touch.b()).rest[touch.slotB()];
            double[] at = spot(touch);
            double[] onA = on(restA, at);
            double[] onB = on(restB, at);
            int step = 1 + this.span / 200;
            double most = 0;
            for (int t = 0; t <= this.span && most * 16 <= enough; t += step) {
                double[] poseA = written ? this.motions[touch.a()].writtenPose(touch.slotA(), t) : drawnPose(touch.a(), touch.slotA(), t);
                double[] poseB = written ? this.motions[touch.b()].writtenPose(touch.slotB(), t) : drawnPose(touch.b(), touch.slotB(), t);
                most = Math.max(most, length(minus(CurveFitter.place(poseA, onA), CurveFitter.place(poseB, onB))));
            }
            return most * 16;
        }

        /**
         * Whether the pieces take apart two parts the frames keep together.
         */
        boolean parts(Touch touch) {
            return apart(touch, false, touch.far() + PARTED) > touch.far() + PARTED;
        }

        /**
         * The next set to draw: the largest of those that touch one already drawn, else the largest; one that goes a long way
         * counts for less, as an arm goes with a body and not the other way round.
         */
        int next(Set<Integer> done, List<Touch> touches) {
            int best = -1;
            double most = -1;
            for (int c = 0; c < this.channels.size(); c++) {
                if (done.contains(c)) {
                    continue;
                }
                int set = c;
                double size = 0;
                for (double[] rest : this.channels.get(c).rest) {
                    size += this.channels.get(c).root() ? 0 : Math.abs(rest[7] * rest[8] * rest[9]);
                }
                size /= 1 + way(c) / LONG_WAY;
                size += touches.stream().anyMatch(t -> t.a() == set && done.contains(t.b()) || t.b() == set && done.contains(t.a())) ? 1.0E6 : 0;
                if (size > most) {
                    most = size;
                    best = c;
                }
            }
            return best;
        }

        /**
         * How far the frames take the parts of a set in all, in pixels, on average.
         */
        private double way(int c) {
            double way = 0;
            Channel channel = this.channels.get(c);
            for (int p = 0; p < channel.parts.length; p++) {
                double[] last = channel.rest[p];
                for (double[][] target : channel.targets) {
                    way += length(minus(target[p], last));
                    last = target[p];
                }
            }
            return 16 * way / Math.max(1, channel.parts.length);
        }

        /**
         * What each part of a set holds on to, among the sets already drawn; null for nothing. Its parts that touch each other
         * hold on to the same one: they stay together.
         */
        int[][] holds(int c, Set<Integer> done, List<Touch> touches) {
            Channel channel = this.channels.get(c);
            int[] group = groups(channel);
            Touch[] by = new Touch[group.length];
            for (Touch touch : touches) {
                boolean held = touch.b() == c;
                if (!held && touch.a() != c || !done.contains(held ? touch.a() : touch.b())) {
                    continue;
                }
                int of = group[held ? touch.slotB() : touch.slotA()];
                if (by[of] == null || touch.area() > by[of].area() || touch.area() == by[of].area() && touch.far() < by[of].far()) {
                    by[of] = touch;
                }
            }
            int[][] out = new int[group.length][];
            boolean any = false;
            for (int p = 0; p < out.length; p++) {
                Touch touch = by[group[p]];
                if (touch != null) {
                    int partA = this.channels.get(touch.a()).parts[touch.slotA()];
                    int partB = this.channels.get(touch.b()).parts[touch.slotB()];
                    out[p] = new int[]{touch.b() == c ? partA : partB, touch.onB() ? partB : partA, touch.spot()};
                    any = true;
                }
            }
            return any ? out : null;
        }

        /**
         * For each part of a set, the first of those it touches at rest, through others or not, or that its frames move along
         * with it as if they were one.
         */
        private static int[] groups(Channel channel) {
            int[] group = new int[channel.parts.length];
            double[][] centre = new double[group.length][];
            double[] radius = new double[group.length];
            for (int p = 0; p < group.length; p++) {
                group[p] = p;
                centre[p] = CurveFitter.place(channel.rest[p], place(channel, p, SPOTS / 2));
                for (double[] corner : channel.points[p]) {
                    radius[p] = Math.max(radius[p], length(minus(CurveFitter.place(channel.rest[p], corner), centre[p])));
                }
            }
            for (int a = 0; a < group.length; a++) {
                for (int b = a + 1; b < group.length; b++) {
                    if (group[a] != group[b] && (asOne(channel, a, b)
                            || length(minus(centre[a], centre[b])) < radius[a] + radius[b] && meet(channel, a, channel, b))) {
                        int from = Math.max(group[a], group[b]);
                        int to = Math.min(group[a], group[b]);
                        for (int p = 0; p < group.length; p++) {
                            group[p] = group[p] == from ? to : group[p];
                        }
                    }
                }
            }
            return group;
        }

        private static boolean asOne(Channel channel, int a, int b) {
            double[] point = {0, 0, 0};
            double[] atA = CurveFitter.place(channel.rest[a], point);
            double[] atB = CurveFitter.place(channel.rest[b], point);
            for (double[][] target : channel.targets) {
                double[] wayA = Ride.way(channel.rest[a], target[a], point, atA);
                double[] wayB = Ride.way(channel.rest[b], target[b], point, atB);
                double turn = Math.abs(wayA[0] * wayB[0] + wayA[1] * wayB[1] + wayA[2] * wayB[2] + wayA[3] * wayB[3]);
                if (turn < 1 - 1.0E-6 || length(new double[]{wayA[4] - wayB[4], wayA[5] - wayB[5], wayA[6] - wayB[6]}) > 2.0E-3) {
                    return false;
                }
            }
            return true;
        }

        private static boolean meet(Channel a, int slotA, Channel b, int slotB) {
            for (int s = 0; s < SPOTS; s++) {
                if (inside(on(a.rest[slotA], CurveFitter.place(b.rest[slotB], place(b, slotB, s))), a.points[slotA], a.rest[slotA])
                        || inside(on(b.rest[slotB], CurveFitter.place(a.rest[slotA], place(a, slotA, s))), b.points[slotB], b.rest[slotB])) {
                    return true;
                }
            }
            return false;
        }

        /**
         * The parts of different sets that touch at rest and that the frames keep together.
         */
        List<Touch> touches() {
            List<int[]> all = new ArrayList<>();
            if (this.channels.size() < 2) {
                return List.of();
            }
            for (int c = 0; c < this.channels.size(); c++) {
                Channel channel = this.channels.get(c);
                boolean steady = !channel.root() && !this.motions[c].jumps();
                for (int p = 0; p < channel.parts.length && steady; p++) {
                    double[] rest = channel.rest[p];
                    if (Math.min(Math.abs(rest[7]), Math.min(Math.abs(rest[8]), Math.abs(rest[9]))) > 1.0E-3) {
                        all.add(new int[]{c, p});
                    }
                }
            }
            double[][] centre = new double[all.size()][];
            double[] radius = new double[all.size()];
            for (int i = 0; i < centre.length; i++) {
                Channel channel = this.channels.get(all.get(i)[0]);
                int p = all.get(i)[1];
                centre[i] = CurveFitter.place(channel.rest[p], place(channel, p, SPOTS / 2));
                for (double[] corner : channel.points[p]) {
                    radius[i] = Math.max(radius[i], length(minus(CurveFitter.place(channel.rest[p], corner), centre[i])));
                }
            }
            List<Touch> out = new ArrayList<>();
            for (int i = 0; i < centre.length; i++) {
                for (int k = i + 1; k < centre.length; k++) {
                    if (all.get(i)[0] != all.get(k)[0] && length(minus(centre[i], centre[k])) < radius[i] + radius[k] && radius[i] < 4 && radius[k] < 4) {
                        Touch touch = touch(all.get(i), all.get(k));
                        if (touch != null) {
                            out.add(touch);
                        }
                    }
                }
            }
            return out;
        }
    }

    static Fit fit(Motion motion) {
        return fit(motion, null, 1);
    }

    private static Fit fit(Motion motion, int[][] holds, double price) {
        Channel channel = motion.channel;
        Fit asWritten = new Fit(channel.parts, null, null, null);
        if (motion.length < 2 || motion.length > TOO_LONG || !motion.moves()) {
            return asWritten;
        }
        double[][] followed = followed(motion);
        Seen seen = new Seen(motion, followed, price);
        double[] total = new double[1];
        List<Integer> pieces = cut(seen, total);
        if (motion.held() && pieces == null) {
            pieces = Arrays.stream(motion.marks()).boxed().toList();
        }
        if (motion.rides != null && pieces == null) {
            // two ticks at a time: not cheap, but it goes where it should
            pieces = java.util.stream.IntStream.rangeClosed(0, motion.length).filter(t -> t % 2 == 0 || t == motion.length).boxed().toList();
        }
        if (pieces == null || motion.rides == null && writtenCost(seen, followed) <= total[0] + KEEP) {
            return asWritten;
        }
        List<int[]> kept = new ArrayList<>();
        // where the parts are left by the pieces kept so far
        double[][] left = seen.after(pieces.get(0));
        for (int i = 0; i + 1 < pieces.size(); i++) {
            int from = pieces.get(i);
            int to = pieces.get(i + 1);
            int at = motion.loop ? Math.floorMod(from + motion.origin, motion.length) : from;
            if (seen.jump[seen.index(from)]) {
                // there at once; what follows starts a tick later (see Seen#stop)
                kept.add(new int[]{at, 0});
                left = seen.after(from);
            } else if (channel.root() || apart(left, seen.before(to)) > STILL) {
                kept.add(new int[]{at, to - from});
                left = seen.before(to);
            }
        }
        kept.sort(Comparator.comparingInt(k -> k[0]));
        return new Fit(channel.parts, kept.stream().mapToInt(k -> k[0]).toArray(), kept.stream().mapToInt(k -> k[1]).toArray(), holds);
    }

    /**
     * The motions of the sets of parts of an animation as these pieces draw them, or null when they are not those of the
     * animation.
     */
    static List<Motion> motions(List<Channel> channels, List<Fit> fits, boolean loop, int duration, boolean curved) {
        return motions(channels, fits, loop, duration, curved, null);
    }

    static List<Motion> motions(List<Channel> channels, List<Fit> fits, boolean loop, int duration, boolean curved, double[][] sway) {
        if (channels.size() != fits.size()) {
            return null;
        }
        Assembly assembly = new Assembly(channels, loop, duration, curved, sway, fits);
        Motion[] out = new Motion[fits.size()];
        int left = out.length;
        // what holds on to another set comes after it
        for (boolean moved = true; left > 0 && moved; ) {
            moved = false;
            for (int c = 0; c < out.length; c++) {
                Fit fit = fits.get(c);
                if (out[c] != null || !Arrays.equals(channels.get(c).parts, fit.parts()) || !assembly.ready(fit.holds())) {
                    continue;
                }
                out[c] = assembly.motion(c, fit.holds());
                assembly.drawn(c, fit);
                left--;
                moved = true;
            }
        }
        return left > 0 ? null : List.of(out);
    }

    /**
     * The poses these pieces send a viewer in one round: one for each part, one for the whole model.
     */
    static int sent(List<Channel> channels, List<Fit> fits, boolean loop, int duration, boolean curved) {
        int sent = 0;
        List<Motion> motions = motions(channels, fits, loop, duration, curved);
        for (int c = 0; motions != null && c < motions.size(); c++) {
            sent += Math.max(1, channels.get(c).parts.length) * pieces(motions.get(c), fits.get(c)).size();
        }
        return sent;
    }

    // ---------- The frames of the pieces ----------

    /**
     * A piece of a motion, drawn: from where to where, and whether another one goes on from its end.
     */
    private record Piece(int at, int over, double[][] start, double[][] end, boolean goesOn) {
    }

    private static List<Piece> pieces(Motion motion, Fit fit) {
        List<Piece> out = new ArrayList<>();
        int length = motion.length;
        if (fit.at() == null) {
            int n = motion.stretches.size();
            for (int i = 0; i < n; i++) {
                Stretch stretch = motion.stretches.get(i);
                // a client reads the last pose of a tick only: what leaves from a jump leaves a tick after it, and arrives on time
                int late = stretch.jump && !stretch.still && stretch.ticks() > 1 ? 1 : 0;
                if (stretch.jump && (stretch.still || late > 0)) {
                    out.add(new Piece(motion.loop ? (stretch.from + motion.origin) % length : stretch.from, 0, stretch.start, stretch.start, false));
                }
                if (!stretch.still) {
                    Stretch next = i + 1 < n || motion.loop ? motion.stretches.get((i + 1) % n) : null;
                    int at = stretch.from + late;
                    out.add(new Piece(motion.loop ? (at + motion.origin) % length : at, stretch.ticks() - late, stretch.start, stretch.end,
                            next != null && (!next.still || next.jump || next.ticks() == 1 && motion.jumpsAfter((i + 1) % n))));
                }
            }
            if (out.isEmpty() && n > 0) {
                // it never leaves the pose its frames give it: put there, once a round
                out.add(new Piece(motion.origin, 0, motion.stretches.get(0).start, motion.stretches.get(0).start, false));
            }
            return out;
        }
        int n = fit.at().length;
        for (int i = 0; i < n; i++) {
            int at = fit.at()[i];
            int over = fit.over()[i];
            int from = motion.loop ? Math.floorMod(at - motion.origin, length) : at;
            int next = i + 1 < n ? fit.at()[i + 1] : motion.loop ? fit.at()[0] + length : -1;
            // on past its end for the next one, or for a jump right after it
            boolean goesOn = over > 0 && next >= 0 && (fit.over()[(i + 1) % n] > 0 ? next == at + over : next <= at + over + 1);
            double[][] start = motion.at(from, false);
            double[][] end = over == 0 ? start : motion.at(from + over, true);
            if (!motion.loop && i == n - 1 && over > 0) {
                // what was too little to be worth a piece of its own: a gesture ends right where it was to
                double[][] last = motion.at(length, true);
                end = gap(motion.channel, end, last) <= 2 * STILL ? last : end;
            }
            out.add(new Piece(at, over, start, end, goesOn));
        }
        return out;
    }

    /**
     * Ticks a client is told to keep going past the end of a piece another one follows: the packet of the next, a little
     * late on its way, finds the parts still moving at the same speed instead of stopped.
     */
    private static final int LATE = 2;
    /**
     * The furthest past its end that takes a part, in pixels: a packet that comes much later must not find it blocks away. Less
     * for the whole model, which the clients of before 1.20.2 take there at once.
     */
    private static final double PAST_ITS_END = 3;
    private static final double PAST_ITS_END_ROOT = 1.5;
    /**
     * The most ticks a client takes to glide to a teleport.
     */
    private static final int MAX_GLIDE = 59;

    /**
     * A piece of a motion as a client is told to draw it.
     *
     * @param at    the tick it is sent at
     * @param over  the ticks it lasts
     * @param end   for each part, where it is once the piece is over
     * @param aim   for each part, where it is told to go: {@code end}, or further along the same way
     * @param glide for each part, the ticks it is told to take to get there: at {@code end} after {@code over} of them
     */
    record Drawn(int at, int over, double[][] end, double[][] aim, int[] glide) {
    }

    static List<Drawn> draw(Motion motion, Fit fit) {
        List<Piece> pieces = pieces(motion, fit);
        return motion.channel.root() ? drawRoot(motion, fit, pieces) : drawParts(motion, pieces);
    }

    private static List<Drawn> drawParts(Motion motion, List<Piece> pieces) {
        int parts = motion.channel.parts.length;
        List<Drawn> out = new ArrayList<>(pieces.size());
        // the glide the clients hold: one that is the same as before is not sent again. Around a loop, the first piece
        // comes after the last
        int held = 0;
        for (int round = motion.loop ? 0 : 1; round < 2; round++) {
            for (Piece piece : pieces) {
                int shared = !piece.goesOn() ? piece.over()
                        : held >= piece.over() + LATE && held <= piece.over() * 3 / 2 + 2 * LATE ? held : piece.over() + LATE + 1;
                held = shared;
                if (round == 0) {
                    continue;
                }
                double[][] aim = new double[parts][];
                int[] glide = new int[parts];
                for (int p = 0; p < parts; p++) {
                    int ticks = glide(motion.channel.points[p], piece.start()[p], piece.end()[p], piece.over(), shared, PAST_ITS_END);
                    aim[p] = ticks > piece.over() ? further(piece.start()[p], piece.end()[p], ticks / (double) piece.over()) : null;
                    glide[p] = aim[p] == null ? piece.over() : ticks;
                    aim[p] = aim[p] == null ? piece.end()[p] : aim[p];
                }
                out.add(new Drawn(piece.at(), piece.over(), piece.end(), aim, glide));
            }
        }
        return out;
    }

    /**
     * The whole model moves with one glide for all the pieces of a loop: changing it takes a packet of its own.
     */
    private static List<Drawn> drawRoot(Motion motion, Fit fit, List<Piece> pieces) {
        List<Drawn> out = new ArrayList<>(pieces.size());
        int longest = 0;
        double lowest = 0;
        for (Piece piece : pieces) {
            longest = Math.max(longest, piece.over());
        }
        for (double[][] target : motion.channel.targets) {
            lowest = Math.min(lowest, target[0][1]);
        }
        int shared = Math.min(MAX_GLIDE, longest + LATE);
        for (Piece piece : pieces) {
            double[] start = piece.start()[0];
            double[] end = piece.end()[0];
            double[] aim = end;
            int glide = piece.over();
            if (fit.at() != null && piece.goesOn() && piece.over() > 0) {
                int ticks = glide(motion.channel.points[0], start, end, piece.over(), shared, PAST_ITS_END_ROOT);
                double[] further = end.clone();
                for (int c = 0; c < 3; c++) {
                    further[c] = start[c] + (end[c] - start[c]) * ticks / piece.over();
                }
                if (further[1] >= lowest - UNDER_FLOOR) {
                    aim = further;
                    glide = ticks;
                }
            }
            out.add(new Drawn(piece.at(), piece.over(), piece.end(), new double[][]{aim}, new int[]{glide}));
        }
        return out;
    }

    /**
     * The ticks a part is told to go on for along the way of a piece: those shared with others, or fewer when that takes it
     * further past its end than it may go.
     */
    private static int glide(double[][] points, double[] start, double[] end, int over, int shared, double past) {
        double way = 0;
        for (double[] point : points) {
            way = Math.max(way, 16 * length(minus(place(end, point), place(start, point))));
        }
        return shared <= over || way * (shared - over) <= past * over ? shared : over + (int) (past * over / way);
    }

    /**
     * A pose further along the way from one to another, past it, null when going on would turn a part over or make it vanish.
     */
    private static double[] further(double[] start, double[] end, double by) {
        double[] change = change(start, end, by);
        for (int c = 0; c < 3; c++) {
            double size = start[7 + c] + change[3 + c];
            if (Math.abs(change[3 + c]) > 1.0E-6 && (size * end[7 + c] <= 0 || Math.abs(size) < 0.6 * Math.abs(end[7 + c]))) {
                return null;
            }
        }
        if (Math.max(Math.hypot(Math.hypot(change[6], change[7]), change[8]), Math.hypot(Math.hypot(change[9], change[10]), change[11])) > 2.9) {
            return null;
        }
        return moved(start, change);
    }

    // ---------- Poses, as a client draws them ----------

    /**
     * {@code Transformation.slerp} of Minecraft: translation and scale in a straight line, rotations by slerp.
     */
    static double[] interpolate(double[] a, double[] b, double t) {
        if (t <= 0) {
            return a;
        }
        if (t >= 1) {
            return b;
        }
        double[] out = new double[14];
        for (int i = 0; i < 3; i++) {
            out[i] = a[i] + (b[i] - a[i]) * t;
            out[7 + i] = a[7 + i] + (b[7 + i] - a[7 + i]) * t;
        }
        slerp(a, b, 3, t, out);
        slerp(a, b, 10, t, out);
        return out;
    }

    /**
     * {@code Quaternionf.slerp} of JOML, the shortest way, not normalised.
     */
    private static void slerp(double[] a, double[] b, int o, double t, double[] out) {
        double cos = a[o] * b[o] + a[o + 1] * b[o + 1] + a[o + 2] * b[o + 2] + a[o + 3] * b[o + 3];
        double absCos = Math.abs(cos);
        double s0;
        double s1;
        if (1 - absCos > 1.0E-6) {
            double sinSqr = 1 - absCos * absCos;
            double sinInv = 1 / Math.sqrt(sinSqr);
            double omega = Math.atan2(sinSqr * sinInv, absCos);
            s0 = Math.sin((1 - t) * omega) * sinInv;
            s1 = Math.sin(t * omega) * sinInv;
        } else {
            s0 = 1 - t;
            s1 = t;
        }
        if (cos < 0) {
            s1 = -s1;
        }
        for (int i = 0; i < 4; i++) {
            out[o + i] = s0 * a[o + i] + s1 * b[o + i];
        }
    }

    // ---------- Points ----------

    /**
     * Where a pose puts a point.
     */
    static double[] place(double[] pose, double[] point) {
        double[] v = rotated(pose, 10, point[0], point[1], point[2]);
        v = rotated(pose, 3, v[0] * pose[7], v[1] * pose[8], v[2] * pose[9]);
        v[0] += pose[0];
        v[1] += pose[1];
        v[2] += pose[2];
        return v;
    }

    private static double[] rotated(double[] pose, int o, double vx, double vy, double vz) {
        double x = pose[o], y = pose[o + 1], z = pose[o + 2], w = pose[o + 3];
        double tx = 2 * (y * vz - z * vy);
        double ty = 2 * (z * vx - x * vz);
        double tz = 2 * (x * vy - y * vx);
        return new double[]{vx + w * tx + y * tz - z * ty, vy + w * ty + z * tx - x * tz, vz + w * tz + x * ty - y * tx};
    }

    private static double[] minus(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static double length(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    /**
     * The furthest two lists of points are from each other, point by point.
     */
    private static double apart(double[][] a, double[][] b) {
        double most = 0;
        for (int k = 0; k < a.length; k++) {
            double x = a[k][0] - b[k][0];
            double y = a[k][1] - b[k][1];
            double z = a[k][2] - b[k][2];
            most = Math.max(most, x * x + y * y + z * z);
        }
        return Math.sqrt(most);
    }

    /**
     * The furthest a point of the parts goes from some poses to others, in pixels.
     */
    private static double gap(Channel channel, double[][] a, double[][] b) {
        double most = 0;
        for (int p = 0; p < a.length; p++) {
            for (double[] point : channel.points[p]) {
                most = Math.max(most, length(minus(place(a[p], point), place(b[p], point))));
            }
        }
        return most * 16;
    }
}
