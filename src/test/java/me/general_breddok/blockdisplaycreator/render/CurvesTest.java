package me.general_breddok.blockdisplaycreator.render;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What a client draws of the pieces of a curve: smooth, where the frames of the file take it, and without a seam in a loop.
 */
class CurvesTest {

    private static final double PIXEL = 1.0 / 16;
    private static final double[] REST = {0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 0, 0, 0, 1};
    private static final double[][] CUBE = {{0, 0, 0}, {1, 0, 0}, {0, 1, 0}, {1, 1, 0}, {0, 0, 1}, {1, 0, 1}, {0, 1, 1}, {1, 1, 1}};

    private static double[] up(double pixels) {
        double[] pose = REST.clone();
        pose[1] = pixels * PIXEL;
        return pose;
    }

    /**
     * Frames of one part, or of the whole model, each start, length and pose.
     */
    private static CurveFitter.Motion motion(boolean loop, int duration, boolean root, int[] at, int[] over, double[]... poses) {
        double[][][] targets = new double[at.length][][];
        for (int e = 0; e < at.length; e++) {
            targets[e] = new double[][]{poses[e]};
        }
        return new CurveFitter.Motion(new CurveFitter.Channel(root ? new int[0] : new int[]{1}, at, over, targets, new double[][]{REST},
                new double[][][]{root ? new double[][]{{0, 0, 0}} : CUBE}, false), loop, duration, true);
    }

    private static double[][] client(CurveFitter.Motion motion, List<CurveFitter.Drawn> drawn, int part, java.util.function.IntUnaryOperator late) {
        return client(motion, drawn, part, late, 2);
    }

    /**
     * Where a client draws a part at every quarter of a tick over a round of a loop (the first is 0), or once from rest, each
     * packet {@code late} ticks after its time.
     */
    private static double[][] client(CurveFitter.Motion motion, List<CurveFitter.Drawn> drawn, int part, java.util.function.IntUnaryOperator late, int round) {
        int rounds = motion.loop ? round + 1 : 1;
        int first = motion.loop ? round * motion.length : 0;
        double[][] out = new double[4 * motion.length + 1][];
        double[] from = motion.channel.rest[part];
        double[] to = from;
        double since = 0;
        int glide = 0;
        int next = 0;
        for (int q = 0; q <= 4 * (first + motion.length); q++) {
            double time = q / 4.0;
            while (next < rounds * drawn.size()) {
                CurveFitter.Drawn piece = drawn.get(next % drawn.size());
                double at = piece.at() + next / drawn.size() * motion.length + late.applyAsInt(next);
                if (at > time) {
                    break;
                }
                double[] here = CurveFitter.interpolate(from, to, glide == 0 ? 1 : (at - since) / glide);
                glide = piece.glide()[part];
                from = glide == 0 ? piece.aim()[part] : here;
                to = piece.aim()[part];
                since = at;
                next++;
            }
            if (q >= 4 * first) {
                out[q - 4 * first] = CurveFitter.interpolate(from, to, glide == 0 ? 1 : (time - since) / glide);
            }
        }
        return out;
    }

    /**
     * The largest change of speed of the highest point of the part between two ticks, in pixels a tick, and its top speed.
     */
    private static double[] jolt(double[][] poses, boolean loop) {
        double most = 0;
        double top = 0;
        int n = poses.length - 1;
        for (int q = 4; q <= n - 4 + (loop ? 4 : 0); q += 1) {
            double before = (poses[q][1] - poses[q - 4][1]) / PIXEL;
            double after = (poses[loop ? (q + 4) % n : q + 4][1] - poses[q % (loop ? n : n + 1)][1]) / PIXEL;
            top = Math.max(top, Math.abs(before));
            most = Math.max(most, Math.abs(after - before));
        }
        return new double[]{most, top};
    }

    @Test
    void whatGoesUpThenDownNoLongerTurnsBackAtFullSpeed() {
        for (boolean root : new boolean[]{false, true}) {
            CurveFitter.Motion motion = motion(true, 60, root, new int[]{0, 30}, new int[]{30, 30}, up(2), up(0));
            CurveFitter.Fit fit = CurveFitter.fit(motion);
            assertNotNull(fit.at());
            assertTrue(fit.at().length <= 14, fit.at().length + " frames");
            double[][] drawn = client(motion, CurveFitter.draw(motion, fit), 0, k -> 0);
            double[] jolt = jolt(drawn, true);
            // straight lines: 0.133 pixels a tick at once
            assertTrue(jolt[0] < 0.05, "changes by " + jolt[0]);
            double high = 0;
            double low = 1;
            for (double[] pose : drawn) {
                high = Math.max(high, pose[1] / PIXEL);
                low = Math.min(low, pose[1] / PIXEL);
            }
            assertEquals(2, high, 0.12);
            assertEquals(0, low, 0.12);
            // no seam
            assertEquals(drawn[0][1], drawn[drawn.length - 1][1], 1.0E-6);
        }
    }

    @Test
    void aMotionThatGoesOnKeepsItsSpeed() {
        CurveFitter.Motion motion = motion(false, 60, false, new int[]{0, 20, 40}, new int[]{20, 20, 20}, up(4), up(8), up(12));
        double[][] drawn = client(motion, CurveFitter.draw(motion, CurveFitter.fit(motion)), 0, k -> 0);
        for (int q = 4 * 15; q < 4 * 45; q++) {
            assertTrue((drawn[q + 4][1] - drawn[q][1]) / PIXEL > 0.12, "slows down at " + q / 4.0);
        }
        assertEquals(4, drawn[4 * 20][1] / PIXEL, 0.3);
        assertEquals(12, drawn[4 * 60][1] / PIXEL, 1.0E-6);
    }

    @Test
    void aJumpStaysAJump() {
        double[] hidden = REST.clone();
        hidden[7] = hidden[8] = hidden[9] = 0.001;
        CurveFitter.Motion motion = motion(true, 80, false, new int[]{0, 20, 40}, new int[]{0, 10, 0}, REST, up(6), hidden);
        List<CurveFitter.Drawn> drawn = CurveFitter.draw(motion, CurveFitter.fit(motion));
        double[][] poses = client(motion, drawn, 0, k -> 0);
        assertEquals(1, poses[0][8], 1.0E-6);
        assertEquals(1, poses[4 * 39][8], 1.0E-6);
        assertEquals(0.001, poses[4 * 40][8], 1.0E-6);
        assertEquals(0.001, poses[4 * 79][8], 1.0E-6);
        for (int i = 0; i + 1 < drawn.size(); i++) {
            // a client only reads the last pose of a tick
            assertNotEquals(drawn.get(i).at(), drawn.get(i + 1).at());
        }
    }

    @Test
    void anAnimationThatMovesNothingIsLeftAsItIs() {
        // a flash alone: an eye that opens
        assertEquals("-", Curves.encode(List.of()));
        assertNull(Curves.decode(Curves.encode(List.of())));
        assertNull(Curves.decode(""));
    }

    @Test
    void aJumpThatEndsAnAnimationIsNotLost() {
        double[] hidden = REST.clone();
        hidden[7] = hidden[8] = hidden[9] = 0.001;
        for (boolean curved : new boolean[]{true, false}) {
            // a puff that rises, then is gone
            CurveFitter.Motion rises = motion(false, 40, false, new int[]{0, 10, 20}, new int[]{10, 10, 0}, up(1), up(9), hidden);
            CurveFitter.Motion motion = new CurveFitter.Motion(rises.channel, false, 40, curved);
            List<CurveFitter.Drawn> drawn = CurveFitter.draw(motion, CurveFitter.fit(motion));
            assertEquals(20, drawn.get(drawn.size() - 1).at());
            assertEquals(0, drawn.get(drawn.size() - 1).over());
            assertEquals(0.001, client(motion, drawn, 0, k -> 0)[4 * motion.length][8], 1.0E-6);
        }
    }

    @Test
    void aWheelThatStartsItsTurnOverNeverStops() {
        // back at once to where its turn starts, and on from there at the same tick: a client would only read the last of the two
        for (boolean curved : new boolean[]{true, false}) {
            CurveFitter.Motion turns = motion(true, 100, false, new int[]{0, 0}, new int[]{0, 99}, up(0), up(9.9));
            CurveFitter.Motion motion = new CurveFitter.Motion(turns.channel, true, 100, curved);
            List<CurveFitter.Drawn> drawn = CurveFitter.draw(motion, CurveFitter.fit(motion));
            assertEquals(drawn.size(), drawn.stream().map(CurveFitter.Drawn::at).distinct().count(), "two poses at the same tick");
            double[][] poses = client(motion, drawn, 0, k -> 0);
            assertEquals(0, poses[0][1] / PIXEL, 1.0E-6);
            for (int t = 1; t < 99; t++) {
                assertEquals(0.1, (poses[4 * t + 4][1] - poses[4 * t][1]) / PIXEL, 0.004, "speed at " + t);
            }
            // on until the very end of the turn, where the next one takes it back
            assertTrue((poses[4 * 99 + 3][1] - poses[4 * 99][1]) / PIXEL > 0.06, "stops before the end");
        }
    }

    @Test
    void whatALoopHoldsStillDoesNotStirWithItsNeighbour() {
        // a stand the loop only keeps two pixels higher than at rest, a cup on it that goes up and down
        double[] way = new double[61];
        for (int t = 0; t <= 60; t++) {
            way[t] = 2 + Math.sin(2 * Math.PI * t / 60);
        }
        CurveFitter.Channel stand = new CurveFitter.Channel(new int[]{0}, new int[]{0}, new int[]{60}, new double[][][]{{up(2)}}, new double[][]{REST}, new double[][][]{CUBE}, false);
        CurveFitter.Channel cup = channel(1, way, 0.1);
        for (List<CurveFitter.Channel> channels : List.of(List.of(stand, cup), List.of(cup, stand))) {
            List<CurveFitter.Fit> fits = CurveFitter.fit(channels, true, 60, true);
            List<CurveFitter.Motion> motions = CurveFitter.motions(channels, fits, true, 60, true);
            int at = channels.indexOf(stand);
            for (double[] pose : client(motions.get(at), CurveFitter.draw(motions.get(at), fits.get(at)), 0, k -> 0)) {
                assertEquals(2, pose[1] / PIXEL, 0.02);
            }
        }
    }

    @Test
    void nothingIsToldToGoFarPastItsEnd() {
        // a leap, then a slow way down: the short fast pieces must not aim blocks away
        for (boolean root : new boolean[]{false, true}) {
            CurveFitter.Motion motion = motion(false, 80, root, new int[]{0, 4, 10, 40}, new int[]{4, 6, 30, 40}, up(30), up(44), up(20), up(0));
            boolean further = false;
            for (CurveFitter.Drawn piece : CurveFitter.draw(motion, CurveFitter.fit(motion))) {
                double past = Math.abs(piece.aim()[0][1] - piece.end()[0][1]) / PIXEL;
                assertTrue(past <= (root ? 1.5 : 3) + 1.0E-3, past + " pixels past the end of the piece of tick " + piece.at());
                assertTrue(piece.glide()[0] >= piece.over());
                further |= past > 0.1;
            }
            assertTrue(further, "a late packet finds the parts stopped");
        }
    }

    @Test
    void anAnimationCutShortPlaysAsWritten() throws Exception {
        for (int duration : new int[]{31, 40, 59, 60, 70}) {
            org.bukkit.configuration.file.YamlConfiguration yaml = new org.bukkit.configuration.file.YamlConfiguration();
            yaml.loadFromString("""
                    animations:
                      jump:
                        trigger: click
                        duration: %d
                        curves: true
                        frames:
                          - {at: 0, over: 30, root: [0, 1, 0]}
                          - {at: 30, over: 30, root: [0, 0, 0]}
                    """.formatted(duration));
            DisplayAnimation animation = DisplayAnimation.read(yaml.getConfigurationSection("animations"), List.of(), null, new java.util.ArrayList<>()).get(0);
            String kept = Curves.encode(Curves.fit(animation, List.of(), java.util.Set.of(), false));
            if (duration < 60) {
                assertEquals("-", kept);
            } else {
                assertTrue(animation.with(Curves.decode(kept), List.of(), java.util.Set.of(), false, null).frames.length > 2);
            }
        }
    }

    @Test
    void aSlowWayBackGetsThere() {
        // too little between two ticks to be seen, but it adds up
        CurveFitter.Motion motion = motion(false, 40, false, new int[]{0, 7}, new int[]{7, 33}, up(0.12), up(0));
        double[][] drawn = client(motion, CurveFitter.draw(motion, CurveFitter.fit(motion)), 0, k -> 0);
        assertEquals(0, drawn[4 * motion.length][1] / PIXEL, 0.013);
    }

    /**
     * Frames that draw a way (a height in pixels at each tick) in straight lines, no further from it than allowed.
     */
    private static CurveFitter.Channel channel(int part, double[] way, double allowed) {
        java.util.List<Integer> at = new java.util.ArrayList<>(List.of(0));
        while (at.get(at.size() - 1) < way.length - 1) {
            int from = at.get(at.size() - 1);
            int to = from + 1;
            for (int end = to; end < way.length; end++) {
                double off = 0;
                for (int t = from; t <= end; t++) {
                    off = Math.max(off, Math.abs(way[from] + (way[end] - way[from]) * (t - from) / (end - from) - way[t]));
                }
                to = off <= allowed ? end : to;
            }
            at.add(to);
        }
        int n = at.size() - 1;
        double[][][] targets = new double[n][1][];
        int[] over = new int[n];
        for (int e = 0; e < n; e++) {
            over[e] = at.get(e + 1) - at.get(e);
            targets[e][0] = up(16 * part + way[at.get(e + 1)]);
        }
        return new CurveFitter.Channel(new int[]{part}, at.stream().limit(n).mapToInt(t -> t).toArray(), over, targets, new double[][]{up(16 * part)}, new double[][][]{CUBE}, false);
    }

    @Test
    void partsThatTouchStayTogetherWhateverTheirFrames() {
        Random random = new Random(5);
        int held = 0;
        for (int go = 0; go < 200; go++) {
            // a body that leaps, its head on it: the same way, each with frames of its own
            double[] way = new double[41];
            double high = 6 + random.nextInt(24);
            double leaps = 1 + random.nextInt(3);
            double fades = random.nextDouble();
            for (int t = 0; t < 40; t++) {
                way[t] = high * Math.abs(Math.sin(Math.PI * leaps * t / 40)) * (1 - fades * t / 40);
            }
            List<CurveFitter.Channel> channels = List.of(channel(0, way, 0.1 + 0.3 * random.nextDouble()), channel(1, way, 0.1 + 0.3 * random.nextDouble()));
            List<CurveFitter.Fit> fits = CurveFitter.fit(channels, false, 40, true);
            held += fits.stream().anyMatch(fit -> fit.holds() != null) ? 1 : 0;
            // as read again from the disk
            String kept = Curves.encode(fits);
            assertEquals(kept, Curves.encode(Curves.decode(kept)));
            List<CurveFitter.Motion> motions = CurveFitter.motions(channels, Curves.decode(kept), false, 40, true);
            double[][] body = client(motions.get(0), CurveFitter.draw(motions.get(0), fits.get(0)), 0, k -> 0);
            double[][] head = client(motions.get(1), CurveFitter.draw(motions.get(1), fits.get(1)), 0, k -> 0);
            for (int q = 0; q <= 4 * 40; q++) {
                double apart = Math.abs(head[Math.min(q, head.length - 1)][1] - 1 - body[Math.min(q, body.length - 1)][1]) / PIXEL;
                assertTrue(apart < 0.9, go + ": the head leaves the body by " + apart + " pixels at " + q / 4.0);
            }
        }
        assertTrue(held > 20, held + " held");
    }

    @Test
    void aWingKeepsItsBeats() {
        int[] at = new int[10];
        int[] over = new int[10];
        double[][] poses = new double[10][];
        for (int i = 0; i < 10; i++) {
            at[i] = 2 * i;
            over[i] = 2;
            poses[i] = up(i % 2 == 0 ? 4 : 0);
        }
        CurveFitter.Motion motion = motion(true, 20, false, at, over, poses);
        double[][] drawn = client(motion, CurveFitter.draw(motion, CurveFitter.fit(motion)), 0, k -> 0);
        assertEquals(4, drawn[4 * 2][1] / PIXEL, 1.0E-6);
        assertEquals(0, drawn[4 * 4][1] / PIXEL, 1.0E-6);
    }

    @Test
    void aPacketThatComesLateFindsThePartStillMoving() {
        for (boolean root : new boolean[]{false, true}) {
            CurveFitter.Motion motion = motion(true, 80, root, new int[]{0, 40}, new int[]{40, 40}, up(6), up(0));
            List<CurveFitter.Drawn> pieces = CurveFitter.draw(motion, CurveFitter.fit(motion));
            double[][] onTime = client(motion, pieces, 0, k -> 0);
            double[][] late = client(motion, pieces, 0, k -> k % 2);
            for (int q = 0; q + 4 < onTime.length; q++) {
                double speed = (onTime[q + 4][1] - onTime[q][1]) / PIXEL;
                if (Math.abs(speed) > 0.12) {
                    assertTrue(Math.abs((late[q + 4][1] - late[q][1]) / PIXEL) > 0.03, "stops at " + q / 4.0);
                }
                assertEquals(onTime[q][1] / PIXEL, late[q][1] / PIXEL, 0.5);
            }
        }
    }

    @Test
    void partsThatTurnTogetherStayTogether() {
        // two parts on the same arm, turning around it: the frames give both the same times
        double[][] rest = {REST.clone(), REST.clone()};
        rest[1][1] = 1;
        double[] angles = {0.6, -0.5, 0.3, 0};
        int[] at = {0, 12, 30, 44};
        int[] over = {12, 18, 14, 20};
        double[][][] targets = new double[4][2][];
        for (int e = 0; e < 4; e++) {
            for (int p = 0; p < 2; p++) {
                double[] pose = REST.clone();
                pose[0] = -Math.sin(angles[e]) * rest[p][1];
                pose[1] = Math.cos(angles[e]) * rest[p][1];
                pose[5] = Math.sin(angles[e] / 2);
                pose[6] = Math.cos(angles[e] / 2);
                targets[e][p] = pose;
            }
        }
        CurveFitter.Motion motion = new CurveFitter.Motion(new CurveFitter.Channel(new int[]{1, 2}, at, over, targets, rest, new double[][][]{CUBE, CUBE}, false), true, 64, true);
        List<CurveFitter.Drawn> pieces = CurveFitter.draw(motion, CurveFitter.fit(motion));
        double[][] low = client(motion, pieces, 0, k -> 0);
        double[][] high = client(motion, pieces, 1, k -> 0);
        double curved = 0;
        double straight = 0;
        for (int q = 0; q < low.length; q++) {
            curved = Math.max(curved, apart(low[q], high[q]));
            double[][] written = motion.written(q / 4.0);
            straight = Math.max(straight, apart(written[0], written[1]));
        }
        // a client moves them apart as they turn, in a straight line each
        assertTrue(curved < 1.02 * straight, "apart by " + curved + " pixels, " + straight + " as written");
    }

    /**
     * How far the bottom of the higher part is from the top of the lower one, in pixels.
     */
    private static double apart(double[] low, double[] high) {
        double[] a = CurveFitter.place(low, new double[]{0, 1, 0});
        double[] b = CurveFitter.place(high, new double[]{0, 0, 0});
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2)) / PIXEL;
    }

    @Test
    void whateverTheFramesTheCurveFollowsThemAndCloses() {
        Random random = new Random(7);
        for (int trial = 0; trial < 2000; trial++) {
            boolean loop = random.nextBoolean();
            boolean root = random.nextInt(4) == 0;
            int count = 1 + random.nextInt(8);
            int[] at = new int[count];
            int[] over = new int[count];
            double[][] poses = new double[count][];
            int time = random.nextInt(6);
            for (int e = 0; e < count; e++) {
                at[e] = time;
                over[e] = random.nextInt(12) == 0 ? 0 : 1 + random.nextInt(random.nextBoolean() ? 6 : 40);
                // sometimes cut short by the next, sometimes at rest before it
                time += Math.max(1, over[e] + (random.nextInt(4) == 0 ? random.nextInt(20) - 6 : 0));
                poses[e] = up(random.nextInt(3) == 0 ? 0 : random.nextInt(160) / 10.0);
                double angle = random.nextInt(4) == 0 ? random.nextDouble() : 0;
                poses[e][4] = Math.sin(angle / 2);
                poses[e][6] = Math.cos(angle / 2);
            }
            int duration = Math.max(time, at[count - 1] + 1) + random.nextInt(10);
            CurveFitter.Motion motion = motion(loop, duration, root, at, over, poses);
            CurveFitter.Fit fit = CurveFitter.fit(motion);
            List<CurveFitter.Fit> back = Curves.decode(Curves.encode(List.of(fit)));
            assertEquals(1, back.size());
            assertArrayEquals(fit.at(), back.get(0).at());
            assertArrayEquals(fit.over(), back.get(0).over());
            List<CurveFitter.Drawn> pieces = CurveFitter.draw(motion, fit);
            for (int i = 0; i + 1 < pieces.size(); i++) {
                assertTrue(pieces.get(i).at() <= pieces.get(i + 1).at());
            }
            double[][] drawn = client(motion, pieces, 0, k -> 0);
            for (int t = 0; t <= motion.length; t++) {
                double y = drawn[4 * t][1] / PIXEL;
                double nearest = Double.MAX_VALUE;
                // the same place, at most a few ticks sooner or later
                for (int d = -16; d <= 16; d++) {
                    double s = t + d / 2.0 - motion.origin;
                    if (loop || s >= 0 && s <= motion.length) {
                        nearest = Math.min(nearest, Math.abs(motion.written(s)[0][1] / PIXEL - y));
                    }
                }
                // a leap of a block in a few ticks rounds its top a little
                assertTrue(nearest < 3, "trial " + trial + ": strays by " + nearest + " at " + t);
            }
            if (loop) {
                // once the client, which starts here from rest, has caught up with the loop
                double[][] round = client(motion, pieces, 0, k -> 0, 6);
                double[][] again = client(motion, pieces, 0, k -> 0, 7);
                for (int q = 0; q < round.length; q++) {
                    assertEquals(round[q][1], again[q][1], 0.004, "trial " + trial + " does not close, at " + q / 4.0);
                }
            }
        }
    }

    @Test
    void aStartWrittenInThreeTicksTakesLonger() {
        // up in three ticks, up there for a while, down in three: no cut makes that smooth, only time does
        CurveFitter.Channel part = new CurveFitter.Channel(new int[]{0}, new int[]{20, 40}, new int[]{3, 3}, new double[][][]{{up(4)}, {up(0)}}, new double[][]{REST}, new double[][][]{CUBE}, false);
        List<CurveFitter.Fit> fits = CurveFitter.fit(List.of(part), true, 60, true);
        CurveFitter.Motion motion = CurveFitter.motions(List.of(part), fits, true, 60, true).get(0);
        double[][] drawn = client(motion, CurveFitter.draw(motion, fits.get(0)), 0, k -> 0, 3);
        double sudden = 0;
        double high = 0;
        for (int q = 8; q + 4 < drawn.length; q++) {
            sudden = Math.max(sudden, Math.abs(drawn[q + 4][1] - 2 * drawn[q][1] + drawn[q - 4][1]) / PIXEL);
            high = Math.max(high, drawn[q][1] / PIXEL);
        }
        assertEquals(4, high, 0.05);
        assertTrue(sudden < 0.45, "it still starts at once: " + sudden);
    }

    @Test
    void aTwitchKeepsMostOfItsWay() {
        CurveFitter.Channel part = new CurveFitter.Channel(new int[]{0}, new int[]{20, 23}, new int[]{3, 3}, new double[][][]{{up(4)}, {up(0)}}, new double[][]{REST}, new double[][][]{CUBE}, false);
        List<CurveFitter.Fit> fits = CurveFitter.fit(List.of(part), true, 60, true);
        CurveFitter.Motion motion = CurveFitter.motions(List.of(part), fits, true, 60, true).get(0);
        double high = java.util.Arrays.stream(client(motion, CurveFitter.draw(motion, fits.get(0)), 0, k -> 0, 3)).mapToDouble(pose -> pose[1] / PIXEL).max().orElseThrow();
        assertTrue(high > 3, "it only goes " + high + " pixels up out of 4");
    }

    @Test
    void withoutTheCurveTheLinesStayStraight() {
        double[][][] targets = {{up(2)}, {up(4)}, {up(6)}, {up(0)}};
        CurveFitter.Motion motion = new CurveFitter.Motion(new CurveFitter.Channel(new int[]{1}, new int[]{0, 10, 20, 30}, new int[]{10, 10, 10, 30}, targets, new double[][]{REST},
                new double[][][]{CUBE}, false), true, 60, false);
        CurveFitter.Fit fit = CurveFitter.fit(motion);
        double[][] drawn = client(motion, CurveFitter.draw(motion, fit), 0, k -> 0);
        assertEquals(3, drawn[4 * 15][1] / PIXEL, 0.3);
        assertEquals(3, drawn[4 * 45][1] / PIXEL, 0.3);
    }
}
