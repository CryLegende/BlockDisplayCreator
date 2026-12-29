package me.general_breddok.blockdisplaycreator.render;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CullingBoxTest {

    /**
     * What a client makes of a width and a height: from the entity up, or down for a height below zero, with half a block of room all around.
     */
    private static void holds(float[] reach, float[] box) {
        float from = Math.min(0, box[1]) - 0.5f - box[2];
        float to = Math.max(0, box[1]) + 0.5f - box[2];
        assertTrue(from <= reach[2] && to >= reach[1], "from " + from + " to " + to + " for a part from " + reach[2] + " to " + reach[1]);
        assertTrue(box[0] / 2 + 0.5f >= reach[0], "wide enough");
        assertTrue(box[0] != 0 && box[1] != 0, "a client takes a size of nothing for none");
    }

    @Test
    void aPartAboveItsEntityHasItsBoxAboveIt() {
        float[] box = DisplayModel.cullingBox(new float[]{0.5f, 2f, 0f}, true);
        assertNotNull(box);
        assertEquals(0f, box[2]);
        assertTrue(box[1] > 2f);
    }

    @Test
    void aThinPartUnderItsEntityHasItsBoxUnderIt() {
        // the roots of the trees: a tenth of a block thick, a block under the ground
        float[] reach = {1f, -0.9f, -1f};
        float[] box = DisplayModel.cullingBox(reach, true);
        assertNotNull(box);
        assertTrue(box[1] < 0);
        assertEquals(0f, box[2]);
        holds(reach, box);
    }

    @Test
    void aPartThatRidesTheCarrierIsNotLowered() {
        float[] reach = {0.3f, 0.2f, -1.4f};
        float[] box = DisplayModel.cullingBox(reach, false);
        assertNotNull(box);
        assertEquals(0f, box[2]);
        holds(reach, box);
        assertNull(DisplayModel.cullingBox(new float[]{0.3f, 1f, -1.4f}, false), "both above and under");
    }

    @Test
    void whateverTheBoxItHoldsThePart() {
        Random random = new Random(3);
        int none = 0;
        for (int i = 0; i < 20000; i++) {
            float bottom = random.nextFloat() * 8 - 5;
            float[] reach = {random.nextFloat() * 3, bottom + random.nextFloat() * 3, bottom};
            float[] box = DisplayModel.cullingBox(reach, random.nextBoolean());
            if (box == null) {
                none++;
                assertTrue(reach[1] > 0.4f && reach[2] < -0.5f, "none for a part from " + reach[2] + " to " + reach[1]);
            } else {
                holds(reach, box);
            }
        }
        assertTrue(none < 3000, none + " without");
    }
}
