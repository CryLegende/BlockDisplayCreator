package me.general_breddok.blockdisplaycreator.render;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the frames of a loop send leaves a client drawing exactly what it draws when every frame is sent whole.
 */
class LoopDeltasTest {

    private static final int[] FIELDS = {DisplayModel.TRANSLATION, DisplayModel.SCALE, DisplayModel.LEFT_ROTATION, DisplayModel.RIGHT_ROTATION};
    private static final int WHOLE = DisplayModel.WHOLE_POSE | DisplayModel.DURATION;

    /**
     * The frames of a loop that move one part: each takes the four numbers of its pose somewhere.
     */
    private record Loop(int[] at, int[] over, float[][] poses, int round) {

        int changed(int before, int after) {
            int changed = this.over[before] == this.over[after] ? 0 : DisplayModel.DURATION;
            for (int i = 0; i < 4; i++) {
                changed |= this.poses[before][i] == this.poses[after][i] ? 0 : FIELDS[i];
            }
            return changed;
        }

        int varying() {
            int varying = 0;
            for (float[] pose : this.poses) {
                for (int i = 0; i < 4; i++) {
                    varying |= pose[i] == 0 ? 0 : FIELDS[i];
                }
            }
            return varying;
        }

        byte[] deltas() {
            return DisplayModel.deltas(this.at, this.over, this.round, varying(), this::changed);
        }
    }

    /**
     * A display entity as the game draws it: a pose written starts from where the entity is drawn at that moment, over
     * the duration it holds.
     */
    private static final class Client {
        private final float[] pose = new float[4];
        private int duration;
        private float[] from = new float[4];
        private float[] to = new float[4];
        private int start;
        private int length;

        void receive(int tick, int fields, float[] pose, int duration) {
            if ((fields & DisplayModel.DURATION) != 0) {
                this.duration = duration;
            }
            for (int i = 0; i < 4; i++) {
                if ((fields & FIELDS[i]) != 0) {
                    this.pose[i] = pose[i];
                }
            }
            if ((fields & DisplayModel.WHOLE_POSE) != 0) {
                this.from = this.duration == 0 ? this.pose.clone() : drawn(tick);
                this.to = this.pose.clone();
            }
            // the start of the interpolation goes in every frame
            this.start = tick;
            this.length = this.duration;
        }

        float[] drawn(double time) {
            double progress = this.length <= 0 ? 1 : Math.max(0, Math.min(1, (time - this.start) / this.length));
            float[] drawn = new float[4];
            for (int i = 0; i < 4; i++) {
                drawn[i] = (float) (this.from[i] + (this.to[i] - this.from[i]) * progress);
            }
            return drawn;
        }
    }

    private static int check(Loop loop) {
        byte[] deltas = loop.deltas();
        // a player who gets the block is put where the loop has its parts: from there, his first frames go whole
        Client whole = new Client();
        Client light = new Client();
        for (Client client : new Client[]{whole, light}) {
            client.receive(0, WHOLE, loop.poses[loop.at.length - 1], 0);
        }
        boolean unsure = true;
        int saved = 0;
        for (int tick = 0; tick < 5 * loop.round; tick++) {
            for (int f = 0; f < loop.at.length; f++) {
                if (loop.at[f] != tick % loop.round) {
                    continue;
                }
                whole.receive(tick, loop.varying() | DisplayModel.DURATION, loop.poses[f], loop.over[f]);
                boolean held = deltas[f] == DisplayModel.HELD || deltas[f] == DisplayModel.HELD_UNEVEN;
                if (unsure) {
                    // the first frames go whole, until one leaves the client with what the next deltas count on
                    light.receive(tick, loop.varying() | DisplayModel.DURATION, loop.poses[f], loop.over[f]);
                    unsure = deltas[f] == DisplayModel.HELD_UNEVEN;
                } else if (held) {
                    saved++;
                } else {
                    assertNotEquals(0, deltas[f] & DisplayModel.WHOLE_POSE);
                    light.receive(tick, deltas[f], loop.poses[f], loop.over[f]);
                }
            }
            for (double part = 0; part < 1; part += 0.25) {
                assertArrayEquals(whole.drawn(tick + part), light.drawn(tick + part), 1.0E-4f,
                        "tick " + tick + " of " + Arrays.toString(loop.at) + " over " + Arrays.toString(loop.over) + " " + Arrays.deepToString(loop.poses)
                                + " round " + loop.round + " deltas " + Arrays.toString(deltas));
            }
        }
        return saved;
    }

    private static float[] pose(float... numbers) {
        return Arrays.copyOf(numbers, 4);
    }

    @Test
    void aFrameThatHoldsThePoseIsNotSent() {
        // there at 4, held at 10, back at 20 and there at 24
        Loop loop = new Loop(new int[]{0, 10, 20}, new int[]{4, 4, 4}, new float[][]{pose(1), pose(1), pose(0)}, 30);
        assertArrayEquals(new byte[]{DisplayModel.TRANSLATION, DisplayModel.HELD, DisplayModel.TRANSLATION}, loop.deltas());
        assertTrue(check(loop) > 0);
    }

    @Test
    void aFrameThatHoldsAPoseStillOnItsWayIsSent() {
        // at 10 the part is half way: starting again from there over 20 ticks slows it down
        Loop loop = new Loop(new int[]{0, 10, 40}, new int[]{20, 20, 5}, new float[][]{pose(1), pose(1), pose(0)}, 60);
        assertEquals(DisplayModel.TRANSLATION, loop.deltas()[1]);
        check(loop);
    }

    @Test
    void theDurationIsComparedWithTheLastFrameSent() {
        // the frame held lasts as long as the next one: the client holds the duration of the one before
        Loop loop = new Loop(new int[]{0, 10, 20}, new int[]{4, 8, 8}, new float[][]{pose(1), pose(1), pose(0)}, 30);
        byte[] deltas = loop.deltas();
        assertEquals(DisplayModel.HELD_UNEVEN, deltas[1]);
        assertEquals(DisplayModel.TRANSLATION | DisplayModel.DURATION, deltas[2]);
        check(loop);
    }

    @Test
    void theDurationAlsoWhenTheLastFramesOfARoundAreHeld() {
        Loop loop = new Loop(new int[]{0, 10, 20}, new int[]{8, 4, 8}, new float[][]{pose(0), pose(1), pose(1)}, 30);
        byte[] deltas = loop.deltas();
        assertEquals(DisplayModel.HELD_UNEVEN, deltas[2]);
        assertEquals(DisplayModel.TRANSLATION | DisplayModel.DURATION, deltas[0]);
        check(loop);
    }

    @Test
    void aPartThatNeverMovesIsSentNothingOnceItIsThere() {
        Loop loop = new Loop(new int[]{0, 20}, new int[]{0, 0}, new float[][]{pose(1, 2), pose(1, 2)}, 40);
        assertArrayEquals(new byte[]{DisplayModel.HELD, DisplayModel.HELD}, loop.deltas());
        check(loop);
        assertArrayEquals(new byte[]{DisplayModel.HELD}, new Loop(new int[]{5}, new int[]{0}, new float[][]{pose(1)}, 40).deltas());
    }

    @Test
    void anyLoopIsDrawnAsWithWholeFrames() {
        Random random = new Random(26);
        int saved = 0;
        for (int i = 0; i < 20_000; i++) {
            int frames = 1 + random.nextInt(7);
            int round = 8 + random.nextInt(50);
            int[] at = random.ints(frames, 0, round).sorted().toArray();
            int[] over = random.ints(frames, 0, 25).map(ticks -> random.nextInt(3) == 0 ? 0 : ticks).toArray();
            float[][] poses = new float[frames][];
            for (int f = 0; f < frames; f++) {
                poses[f] = f > 0 && random.nextInt(3) == 0 ? poses[f - 1].clone() : pose(random.nextInt(3), random.nextInt(2), 0, random.nextInt(2));
            }
            Loop loop = new Loop(at, over, poses, round);
            if (loop.varying() != 0) {
                saved += check(loop);
            }
        }
        assertTrue(saved > 1000);
    }
}
