package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What a player with reduced effects is not sent: the models too far for him, and the loops that only bring them to life.
 */
class ReducedEffectsTest {

    private static final int BODY = 1;
    private static final int LINE = 2;
    private static final int NEXT_LINE = 3;
    /**
     * A character whose two lines both show at rest, and a third text kept out of sight.
     */
    private static final int HIDDEN = 4;
    private static final List<DisplayModel.Element> MODEL = List.of(
            element(0.5f, false), element(1, false), element(1, true), element(1, true), element(0.001f, true));

    private static DisplayModel.Element element(float scale, boolean text) {
        // a text is drawn flat, an item in a whole block
        float[] shape = text ? new float[]{-0.5f, -0.1f, -0.1f, 0.5f, 0.35f, 0.1f} : new float[]{-0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f};
        return new DisplayModel.Element(null, List.of(), 0, 0, pose(0, scale), false, true, shape, DisplayModel.BILLBOARD_FIXED, null, 0, shape);
    }

    private static Transformation pose(float y, float scale) {
        return new Transformation(new Vector3f(0, y, 0), new Quaternionf(), new Vector3f(scale), new Quaternionf());
    }

    private static DisplayAnimation.Frame frame(int at, int part, Transformation target) {
        return new DisplayAnimation.Frame(at, 8, new int[]{part}, new List<?>[1], new List<?>[1], new Transformation[]{target}, null, 1, 1, null);
    }

    private static boolean content(double distance, DisplayAnimation.Frame... frames) {
        return DisplayModel.carriesContent(distance, frames, MODEL);
    }

    @Test
    void aCharacterWhoSpeaksGoesOnSpeaking() {
        // one line after the other: at rest they would show together
        assertTrue(content(0, frame(0, NEXT_LINE, pose(0, 0)), frame(200, LINE, pose(0, 0)), frame(208, NEXT_LINE, pose(0, 1))));
        // one kept out of sight at rest: it would never show
        assertTrue(content(0, frame(0, BODY, pose(0.1f, 1)), frame(20, HIDDEN, pose(0, 1))));
        // a pose the server could not split: nothing can be told of it
        assertTrue(content(0, frame(0, LINE, null)));
    }

    @Test
    void aModelThatOnlyMovesStaysAtRest() {
        assertFalse(content(0, frame(0, BODY, pose(0.1f, 1)), frame(20, BODY, pose(0, 1))));
        // a part shown and hidden that says nothing: eyes that blink
        assertFalse(content(0, frame(0, BODY, pose(0, 0)), frame(3, BODY, pose(0, 1))));
        // a sign that sways or breathes still says what it says
        assertFalse(content(0, frame(0, LINE, pose(0.2f, 1)), frame(20, LINE, pose(0, 1.2f)), frame(40, HIDDEN, pose(1, 0.001f))));
        assertFalse(content(0));
    }

    @Test
    void aLoopThatStopsForThoseWhoStandFurtherCarriesNothing() {
        // the letters of someone who snores: its file already stops it with the distance
        assertFalse(content(32, frame(0, HIDDEN, pose(0, 1)), frame(20, HIDDEN, pose(1, 0))));
    }

    @Test
    void modelsAreSentFromLessFar() {
        assertEquals(24, ReducedEffects.distance(48, 0.5));
        assertEquals(64, ReducedEffects.distance(128, 0.5));
        assertEquals(17, ReducedEffects.distance(33, 0.5));
        assertEquals(16, ReducedEffects.distance(48, 0.25));
    }

    @Test
    void theOnesClickedAreAlwaysThere() {
        for (double share : new double[]{0, 0.1, 0.5, 0.75, 1}) {
            for (int blocks = 0; blocks <= 256; blocks++) {
                int distance = ReducedEffects.distance(blocks, share);
                assertTrue(distance <= blocks, "never from further than the others");
                assertTrue(distance >= Math.min(blocks, ReducedEffects.FLOOR), blocks + " blocks at " + share + ": " + distance);
            }
        }
        // the whole share is the distance of the others
        assertEquals(48, ReducedEffects.distance(48, 1));
        assertEquals(6, ReducedEffects.distance(6, 0));
    }
}
