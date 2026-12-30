package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Transformation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Parts that go back and forth: what hangs turns around what it hangs from, evenly, in as few packets as asked.
 */
class SwingTest {

    private static final float[] CUBE = {0, 0, 0, 1, 1, 1};
    private static final Object TYPE = new Object();
    private static final List<DisplayModel.Element> ELEMENTS = List.of(
            new DisplayModel.Element(TYPE, List.of(), 0, 0, new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1), new Quaternionf()),
                    true, false, null, (byte) 0, null, 0, null),
            new DisplayModel.Element(TYPE, List.of(), 0, 0, new Transformation(new Vector3f(-0.4f, -4.5f, 0.1f), new Quaternionf().rotateXYZ(0.1f, 3, 0.15f),
                    new Vector3f(0.5f, 1, 0.5f), new Quaternionf()), true, true, CUBE, (byte) 0, null, 0, CUBE));

    private static Spin read(String yaml, boolean... moved) {
        YamlConfiguration file = new YamlConfiguration();
        assertDoesNotThrow(() -> file.loadFromString("parts: [1]\n" + yaml));
        boolean[] all = new boolean[ELEMENTS.size()];
        System.arraycopy(moved, 0, all, 0, moved.length);
        return Spin.read(file, ELEMENTS, all);
    }

    private static Matrix4f matrix(Transformation pose) {
        return new Matrix4f().translate(pose.getTranslation()).rotate(pose.getLeftRotation()).scale(pose.getScale()).rotate(pose.getRightRotation());
    }

    @Test
    void goesBackAndForthWithoutAJoltAndRestsAtEachEnd() {
        for (String glides : new String[]{"", "\nglides: 1", "\nglides: 5"}) {
            for (int period : new int[]{94, 28, 200, 60}) {
                Spin spin = read("swing: 11.25\nperiod: " + period + glides);
                assertTrue(spin.swings());
                assertFalse(spin.wheel());
                float most = 0;
                float jolt = 0;
                int sent = 0;
                for (int tick = 0; tick < period; tick++) {
                    float now = spin.angle(tick);
                    float speed = spin.angle(tick + 1) - now;
                    float before = now - spin.angle(tick - 1);
                    most = Math.max(most, Math.abs(now));
                    jolt = Math.max(jolt, Math.abs(speed - before));
                    // the same way back half a period later
                    assertEquals(-now, spin.angle(tick + period / 2), 1.0E-4f, "tick " + tick);
                    if (spin.starts(tick)) {
                        sent++;
                        // the glide it starts goes straight to where the next one leaves from
                        for (int gone = 0; gone <= spin.step; gone++) {
                            float expected = now + (spin.angle(tick + spin.step) - now) * gone / spin.step;
                            assertEquals(expected, spin.angle(tick + gone), 1.0E-3f, "tick " + tick + " + " + gone);
                        }
                    } else if (Math.abs(now) > 11.2499f) {
                        assertTrue(Math.abs(speed) < 1.0E-3f || spin.starts(tick), "it moves at tick " + tick + " and nothing was sent");
                    }
                }
                assertEquals(11.25f, most, 1.0E-4f);
                int way = glides.isEmpty() ? 3 : glides.endsWith("1") ? 1 : 5;
                assertEquals(2 * way, sent, "packets each way there and back, period " + period);
                // the speed changes by the same amount each time: half that of the fastest glide for three of them
                float fastest = (way == 1 ? 22.5f : way == 3 ? 11.25f : 7.5f) / spin.step;
                assertTrue(jolt <= fastest / ((way + 1) / 2f) + 1.0E-3f, "jolt " + jolt + " for " + fastest);
            }
        }
        // slower than a glide can be: more of them
        assertTrue(read("swing: 20\nperiod: 1200").step <= Spin.MAX_STEP);
    }

    @Test
    void turnsAroundWhatItHangsFrom() {
        for (String axis : new String[]{"y", "x", "z"}) {
            Spin spin = read("axis: " + axis + "\nswing: 22.5\nperiod: 80\npivot: [-0.15, 0.06, 0.2]");
            Vector3f pivot = new Vector3f(-0.15f, 0.06f, 0.2f);
            assertTrue(spin.pivot.equals(pivot, 1.0E-6f));
            for (int tick = 0; tick < 80; tick += 5) {
                float angle = spin.angle(tick);
                // the entity stands at the pivot, turned for the axis, then by the swing; what it is sent is counted from there
                float yaw = spin.yaw() + (axis.equals("y") ? angle : 0);
                float pitch = axis.equals("y") ? 0 : angle;
                Transformation rest = ELEMENTS.get(1).transformation();
                Transformation sent = Spin.turned(new Transformation(new Vector3f(rest.getTranslation()).sub(pivot), rest.getLeftRotation(), rest.getScale(), rest.getRightRotation()),
                        spin.setting());
                Matrix4f drawn = new Matrix4f().translate(pivot).rotate(new Quaternionf(PlacedDisplay.orientation(yaw, pitch))).mul(matrix(sent));
                Quaternionf turn = switch (axis) {
                    case "y" -> new Quaternionf().rotateY((float) -Math.toRadians(angle));
                    case "x" -> new Quaternionf().rotateX((float) Math.toRadians(angle));
                    default -> new Quaternionf().rotateZ((float) Math.toRadians(angle));
                };
                Matrix4f expected = new Matrix4f().translate(pivot).rotate(turn).translate(new Vector3f(pivot).negate()).mul(matrix(rest));
                assertTrue(drawn.equals(expected, 1.0E-4f), axis + " tick " + tick);
                // what the culling box is made from
                assertTrue(matrix(spin.swung(rest, angle)).equals(new Matrix4f().translate(new Vector3f(pivot).negate()).mul(expected), 1.0E-4f), axis + " tick " + tick);
            }
        }
    }

    @Test
    void saysWhatIsWrong() {
        for (String[] wrong : new String[][]{
                {"swing: 0\nperiod: 80", "swing must be"}, {"swing: 90\naxis: x\nperiod: 80", "at most 85"}, {"swing: 10\nperiod: 80\nglides: 12", "glides must be"},
                {"swing: 10\nperiod: 80\nstep: 4", "no step"}, {"period: 80\npivot: [0, 1, 0]", "pivot is for"}}) {
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> read(wrong[0]));
            assertTrue(error.getMessage().contains(wrong[1]), error.getMessage());
        }
        assertTrue(assertThrows(IllegalArgumentException.class, () -> read("swing: 10\nperiod: 80", false, true)).getMessage().contains("does nothing else"));
    }
}
