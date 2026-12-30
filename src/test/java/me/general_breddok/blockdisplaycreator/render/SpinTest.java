package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Transformation;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A wheel: turned by the pitch of its entities, half a turn at a time, it is drawn as if it went round and round its axis.
 */
class SpinTest {

    private static final Object TYPE = new Object();

    private static DisplayModel.Element box(float x, float y, float z, Quaternionf turn) {
        float[] cube = {0, 0, 0, 1, 1, 1};
        return new DisplayModel.Element(TYPE, List.of(), 0, 0,
                new Transformation(new Vector3f(x, y, z), turn, new Vector3f(0.5f, 2, 0.25f), new Quaternionf()), true, true, cube, (byte) 0, null, 0, cube);
    }

    /**
     * Two parts, each with its twin on the other side of the axis; the root draws nothing.
     */
    private static List<DisplayModel.Element> wheel(Spin.Axis axis) {
        List<DisplayModel.Element> elements = new ArrayList<>();
        elements.add(new DisplayModel.Element(TYPE, List.of(), 0, 0, new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1), new Quaternionf()),
                true, false, null, (byte) 0, null, 0, null));
        for (DisplayModel.Element part : List.of(box(0.2f, 5, 0.2f, new Quaternionf().rotateY(0.3f)), box(6, 0.4f, -6, new Quaternionf().rotateX(1)))) {
            Transformation twin = Spin.turned(part.transformation(), Spin.turn(axis, 180));
            elements.add(part);
            elements.add(new DisplayModel.Element(TYPE, List.of(), 0, 0, twin, true, true, part.shape(), (byte) 0, null, 0, part.body()));
        }
        return elements;
    }

    private static Spin read(String yaml, List<DisplayModel.Element> elements, boolean... moved) {
        YamlConfiguration file = new YamlConfiguration();
        assertDoesNotThrow(() -> file.loadFromString(yaml));
        boolean[] all = new boolean[elements.size()];
        System.arraycopy(moved, 0, all, 0, moved.length);
        return Spin.read(file, elements, all);
    }

    private static Matrix4f matrix(Transformation pose) {
        return new Matrix4f().translate(pose.getTranslation()).rotate(pose.getLeftRotation()).scale(pose.getScale()).rotate(pose.getRightRotation());
    }

    /**
     * What a client draws of a part: its entity turned by its yaw and its pitch, then the transformation it was sent.
     */
    private static Matrix4f drawn(Spin spin, DisplayModel.Element element, int part, float blockYaw, float pitch) {
        Quaterniond entity = PlacedDisplay.orientation(blockYaw + spin.yaw(), pitch);
        return new Matrix4f().rotate(new Quaternionf(entity)).mul(matrix(Spin.turned(element.transformation(), spin.setting(spin.late(part)))));
    }

    @Test
    void aWheelIsDrawnAsIfItWentRoundItsAxis() {
        for (Spin.Axis axis : new Spin.Axis[]{Spin.Axis.X, Spin.Axis.Z}) {
            for (int period : new int[]{360, -360, 200, -52}) {
                List<DisplayModel.Element> elements = wheel(axis);
                Spin spin = read("axis: " + axis.name().toLowerCase() + "\nparts: [\"1-4\"]\nperiod: " + period, elements);
                assertTrue(spin.wheel());
                for (int tick = 0; tick < 3 * Math.abs(period); tick++) {
                    for (int part = 1; part <= 4; part++) {
                        Matrix4f shown = drawn(spin, elements.get(part), part, 35, spin.pitch(spin.late(part), tick));
                        Matrix4f block = new Matrix4f().rotate(new Quaternionf(PlacedDisplay.orientation(35, 0))).rotate(Spin.turn(axis, spin.angle(tick)));
                        // where it is, or where its twin is: they trade places each half turn
                        int twin = part % 2 == 1 ? part + 1 : part - 1;
                        Matrix4f own = new Matrix4f(block).mul(matrix(elements.get(part).transformation()));
                        Matrix4f other = new Matrix4f(block).mul(matrix(elements.get(twin).transformation()));
                        assertTrue(shown.equals(own, 1.0E-4f) || shown.equals(other, 1.0E-4f), axis + " " + period + " tick " + tick + " part " + part);
                    }
                }
            }
        }
    }

    @Test
    void aWheelAtRestIsDrawnAsItsFileSays() {
        List<DisplayModel.Element> elements = wheel(Spin.Axis.Z);
        Spin spin = read("axis: z\nparts: [\"1-4\"]\nperiod: -360", elements);
        for (int part = 1; part <= 4; part++) {
            Matrix4f rest = new Matrix4f().rotate(new Quaternionf(PlacedDisplay.orientation(90, 0))).mul(matrix(elements.get(part).transformation()));
            assertTrue(drawn(spin, elements.get(part), part, 90, spin.restPitch(spin.late(part))).equals(rest, 1.0E-4f), "part " + part);
        }
    }

    @Test
    void thePitchStaysBetweenUpAndDownAndGoesOneWay() {
        Spin spin = read("axis: z\nparts: [\"1-4\"]\nperiod: -360", wheel(Spin.Axis.Z));
        for (boolean late : new boolean[]{false, true}) {
            for (int tick = 0; tick < 720; tick++) {
                float now = spin.pitch(late, tick);
                assertTrue(Math.abs(now) <= 90);
                // back at the start on the tick the packet goes, then down a degree a tick
                assertEquals(spin.since(late, tick) == 0 ? 90f : spin.pitch(late, tick - 1) - 1f, now, 1.0E-3f);
            }
        }
        // the ones and the others a quarter of a turn apart
        assertEquals(0, spin.since(true, 0));
        assertEquals(0, spin.since(false, 90));
    }

    /**
     * What a client does with what it is sent: it goes on by the same share of what is left each tick, and is put somewhere at once by a glide of none.
     */
    @Test
    void aClientFollowsTheWheelWheneverItComes() {
        for (int period : new int[]{360, -360, 200, -480, 52}) {
            Spin spin = read("axis: z\nparts: [\"1-4\"]\nperiod: " + period, wheel(Spin.Axis.Z));
            assertTrue(spin.step <= Spin.MAX_STEP);
            assertEquals(0, spin.half() % spin.step);
            for (boolean late : new boolean[]{false, true}) {
                for (int came = 0; came < spin.half(); came += 7) {
                    float pitch = spin.pitch(late, came);
                    float to = spin.next(late, came);
                    int left = spin.left(late, came);
                    for (int tick = came + 1; tick < came + 3 * spin.half(); tick++) {
                        pitch += (to - pitch) / left--;
                        if (spin.left(late, tick) == spin.step) {
                            assertEquals(0, left, "the glide ends when the next one is sent");
                            assertEquals(Math.abs(to), Math.abs(spin.since(late, tick) == 0 ? spin.start() : spin.pitch(late, tick)), 1.0E-2f);
                            pitch = spin.since(late, tick) == 0 ? spin.start() : pitch;
                            to = spin.next(late, tick);
                            left = spin.step;
                        }
                        assertEquals(spin.pitch(late, tick), pitch, 2.0E-2f, period + " " + late + " came " + came + " tick " + tick);
                    }
                }
            }
        }
    }

    @Test
    void theGlidesOfAWheelShareItsHalfTurn() {
        List<DisplayModel.Element> elements = wheel(Spin.Axis.Z);
        assertEquals(45, read("axis: z\nparts: [\"1-4\"]\nperiod: 360", elements).step);
        assertEquals(180, read("axis: z\nparts: [\"1-4\"]\nperiod: 360\nstep: 180", elements).step);
        assertEquals(26, read("axis: z\nparts: [\"1-4\"]\nperiod: 52", elements).step);
        assertThrows(IllegalArgumentException.class, () -> read("axis: z\nparts: [\"1-4\"]\nperiod: 360\nstep: 50", elements));
        assertThrows(IllegalArgumentException.class, () -> read("axis: z\nparts: [\"1-4\"]\nperiod: 244", elements));
    }

    @Test
    void eachPartKeepsToItsSideOfTheAxis() {
        List<DisplayModel.Element> elements = wheel(Spin.Axis.Z);
        Spin spin = read("axis: z\nparts: [\"1-4\"]\nperiod: -360", elements);
        assertFalse(spin.late(1));
        assertTrue(spin.late(3));
        assertEquals(spin.late(1), spin.late(2));
        assertEquals(spin.late(3), spin.late(4));
        for (int part = 1; part <= 4; part++) {
            float[] range = spin.range(spin.late(part));
            assertEquals(180, range[1] - range[0], 1.0E-3f);
            boolean above = false;
            boolean under = false;
            for (int angle = 10; angle <= 170; angle += 10) {
                Vector3f middle = matrix(Spin.turned(elements.get(part).transformation(), Spin.turn(Spin.Axis.Z, range[0] + angle)))
                        .transformPosition(new Vector3f(0.5f, 0.5f, 0.5f));
                above |= middle.y > 0.2f;
                under |= middle.y < -0.2f;
            }
            assertTrue(above ^ under, "part " + part);
        }
    }

    @Test
    void aWheelWithoutTwinsIsRefused() {
        List<DisplayModel.Element> elements = wheel(Spin.Axis.Z);
        String yaml = "axis: z\nparts: [\"1-4\"]\nperiod: -360";
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read("axis: z\nparts: [\"1-3\"]\nperiod: -360", elements)).getMessage().contains("part 3"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read(yaml, elements, false, false, true)).getMessage().contains("part 2"));
        assertThrows(IllegalArgumentException.class, () -> read("axis: z\nparts: [\"1-4\"]\nperiod: 90", elements));
        assertThrows(IllegalArgumentException.class, () -> read("axis: w\nparts: [\"1-4\"]\nperiod: 90", elements));
    }

    @Test
    void aCarouselIsAsBefore() {
        Spin spin = read("parts: [1, 3]\nperiod: 240", wheel(Spin.Axis.Z), false, true, true, true, true);
        assertFalse(spin.wheel());
        assertEquals(40, spin.step);
        assertEquals(90f, spin.angle(60), 1.0E-4f);
        assertEquals(0f, spin.yaw());
    }

    @Test
    void theBoxOfAWheelGoesTheWayOfItsPart() {
        assertTrue(DisplayModel.wheelBox(new float[]{3, 5, -0.5f})[1] > 5);
        assertTrue(DisplayModel.wheelBox(new float[]{3, 0.5f, -5})[1] < -5);
    }
}
