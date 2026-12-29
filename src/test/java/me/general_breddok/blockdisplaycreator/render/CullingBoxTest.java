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

    @Test
    void aBlockHungOrTippedIsHeldWhicheverWayItIsTurnedAndSized() {
        Random random = new Random(5);
        int none = 0;
        for (int i = 0; i < 20000; i++) {
            float[] filled = new float[6];
            for (int side = 0; side < 3; side++) {
                filled[side] = random.nextFloat() * 2 - 1.5f;
                filled[side + 3] = filled[side] + random.nextFloat() * 2;
            }
            double pitch = i % 3 == 0 ? 90 : i % 3 == 1 ? -90 : random.nextDouble() * 180 - 90;
            double size = 0.25 + random.nextDouble() * 3;
            float[] box = DisplayModel.hungBox(filled, pitch, size, 0);
            if (box == null) {
                none++;
                continue;
            }
            org.joml.Quaterniond turned = PlacedDisplay.orientation(random.nextDouble() * 360, pitch);
            double half = box[0] * size / 2 + 0.5;
            double from = Math.min(0, box[1] * size) - 0.5;
            double to = Math.max(0, box[1] * size) + 0.5;
            for (int k = 0; k < 8; k++) {
                org.joml.Vector3d corner = turned.transform(new org.joml.Vector3d(filled[(k & 1) == 0 ? 0 : 3], filled[(k & 2) == 0 ? 1 : 4],
                        filled[(k & 4) == 0 ? 2 : 5]).mul(size));
                assertTrue(Math.abs(corner.x) <= half && Math.abs(corner.z) <= half && corner.y >= from && corner.y <= to,
                        "corner " + corner + " out of " + half + ", " + from + " to " + to);
            }
        }
        assertTrue(none < 12000, none + " without");
    }
}
