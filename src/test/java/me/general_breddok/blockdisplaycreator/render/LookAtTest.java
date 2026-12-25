package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Transformation;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A head turned towards a player stays on its neck, wherever an animation takes the body under it.
 */
class LookAtTest {

    /**
     * The model: its empty root, a beard, a head (half a block high, its bottom on the neck, at one block) and its hat.
     */
    private static final int BEARD = 1;
    private static final int HEAD = 2;
    private static final int HAT = 3;
    private static final Vector3f NECK = new Vector3f(0, 1, 0);
    private static final List<DisplayModel.Element> MODEL = List.of(
            element(pose(0, 0, 0, 1), false, true, null),
            element(pose(0, 1.2f, 0.26f, 0.3f), true, false, new float[]{-0.25f, -0.5f, -0.25f, 0.25f, 0, 0.25f}),
            element(pose(0, 1.5f, 0, 1), true, false, new float[]{-0.25f, -0.5f, -0.25f, 0.25f, 0, 0.25f}),
            element(pose(-0.3f, 1.5f, -0.3f, 0.6f), true, true, new float[]{0, 0, 0, 1, 1, 1}));

    private static DisplayModel.Element element(Transformation pose, boolean drawn, boolean block, float[] body) {
        return new DisplayModel.Element(null, List.of(), 0, 0, pose, block, drawn, body, DisplayModel.BILLBOARD_FIXED, null, 0, body);
    }

    private static Transformation pose(float x, float y, float z, float scale) {
        return new Transformation(new Vector3f(x, y, z), new Quaternionf(), new Vector3f(scale), new Quaternionf());
    }

    private static LookAt look() {
        YamlConfiguration file = new YamlConfiguration();
        file.set("look-at.parts", "1-3");
        file.set("look-at.pivot", List.of(0, 1, 0));
        file.set("look-at.yaw", 60);
        return LookAt.read(file.getConfigurationSection("look-at"), MODEL);
    }

    /**
     * Where a part goes when the whole head turns around the neck, then follows the body.
     */
    private static Transformation carried(int part, Quaternionf nod, Vector3f body) {
        Transformation rest = MODEL.get(part).transformation();
        return new Transformation(new Vector3f(rest.getTranslation()).sub(NECK).rotate(nod).add(NECK).add(body),
                new Quaternionf(nod).mul(rest.getLeftRotation()), new Vector3f(rest.getScale()), new Quaternionf(rest.getRightRotation()));
    }

    private static Vector3f at(Transformation pose, Vector3f point) {
        return new Matrix4f().translate(pose.getTranslation()).rotate(pose.getLeftRotation()).scale(pose.getScale()).rotate(pose.getRightRotation())
                .transformPosition(new Vector3f(point));
    }

    private static void near(Vector3f expected, Vector3f actual) {
        assertTrue(expected.distance(actual) < 1.0E-4f, "expected " + expected + ", got " + actual);
    }

    private static DisplayAnimation.Frame frame(int at, int over, int part, Transformation target) {
        return new DisplayAnimation.Frame(at, over, new int[]{part}, new List<?>[1], new List<?>[1], new Transformation[]{target}, null, 1, 1, null);
    }

    @Test
    void theHeadIsThePartOnTheNeckNotWhatItWears() {
        assertEquals(HEAD, look().parts[look().head]);
        // a scarf around the neck is closer to it than anything, but the head stands on it too, and is larger
        assertEquals(1, LookAt.head(new int[]{BEARD, HEAD}, NECK, MODEL));
        // no part on the neck: the closest one
        assertEquals(1, LookAt.head(new int[]{BEARD, HAT}, new Vector3f(0, 1.4f, -0.3f), MODEL));
    }

    @Test
    void aRodThroughTheHeadIsNotTheHead() {
        // the lightning rod of a copper golem: its block, larger than the head, holds the neck without standing on it
        List<DisplayModel.Element> golem = new ArrayList<>(MODEL);
        golem.add(element(pose(-0.5f, 0.75f, -0.5f, 1), true, true, new float[]{0, 0, 0, 1, 1, 1}));
        assertEquals(1, LookAt.head(new int[]{golem.size() - 1, HEAD}, NECK, golem));
        assertEquals(0, LookAt.head(new int[]{HEAD, golem.size() - 1}, NECK, golem));
    }

    @Test
    void atRestAndForAHeadThatOnlyNodsNothingChanges() {
        LookAt look = look();
        assertSame(look.pivot, look.neck(null));
        assertSame(look.pivot, look.neck(MODEL.get(HEAD).transformation()));
        Transformation nod = carried(HEAD, new Quaternionf().rotationXYZ(0.4f, -0.2f, 0.3f), new Vector3f());
        assertSame(look.pivot, look.neck(nod));
        assertNull(look.necks(new DisplayAnimation.Frame[]{frame(0, 10, HEAD, nod), frame(0, 10, HAT, pose(0, 3, 0, 1))}, false, 20));
    }

    @Test
    void theHeadOfSomeoneWhoGetsUpStaysOnHisNeck() {
        LookAt look = look();
        Quaternionf nod = new Quaternionf().rotationXYZ(-0.3f, 0.1f, 0.2f);
        Vector3f body = new Vector3f(0.05f, 0.35f, -0.7f);
        Vector3f shoulders = new Vector3f(NECK).add(body);
        Transformation head = carried(HEAD, nod, body);
        Transformation hat = carried(HAT, nod, body);
        Vector3f neck = look.neck(head);
        near(shoulders, neck);
        for (float yaw : new float[]{-60, -34, 0, 20, 60}) {
            for (float pitch : new float[]{-30, 0, 30}) {
                Quaternionf turn = look.turn(yaw, pitch);
                Transformation turned = LookAt.turned(head, turn, neck);
                // the middle of the bottom of the head: on the shoulders whichever way he looks
                near(shoulders, at(turned, new Vector3f(0, -0.5f, 0)));
                // the hat where it was on the head
                Matrix4f before = new Matrix4f().translate(head.getTranslation()).rotate(head.getLeftRotation()).invert();
                Matrix4f after = new Matrix4f().translate(turned.getTranslation()).rotate(turned.getLeftRotation()).invert();
                Vector3f corner = new Vector3f(1, 0, 1);
                near(before.transformPosition(at(hat, corner)), after.transformPosition(at(LookAt.turned(hat, turn, neck), corner)));
            }
        }
        // around the pivot of the rest pose, as it was: half a block beside them
        assertTrue(at(LookAt.turned(head, look.turn(60, 0), look.pivot), new Vector3f(0, -0.5f, 0)).distance(shoulders) > 0.5f);
    }

    @Test
    void aHeadOutOfSightSaysNothingOfTheNeck() {
        LookAt look = look();
        assertSame(look.pivot, look.neck(pose(0.2f, 3, 0.4f, 0.001f)));
    }

    @Test
    void whatHasFramesOfItsOwnTurnsAroundTheNeckOfThatInstant() {
        LookAt look = look();
        Transformation up = carried(HEAD, new Quaternionf(), new Vector3f(0, 0, 1));
        Transformation any = pose(0, 0, 0, 1);
        Vector3f[] necks = look.necks(new DisplayAnimation.Frame[]{frame(0, 10, HEAD, up), frame(0, 5, HAT, any), frame(2, 8, HAT, any),
                frame(10, 20, HAT, any), frame(30, 10, HEAD, MODEL.get(HEAD).transformation()), frame(30, 5, HAT, any), frame(40, 0, HAT, any)}, false, 40);
        near(new Vector3f(0, 1, 1), necks[0]);
        // half way of the head, then with it, then where it stays
        near(new Vector3f(0, 1, 0.5f), necks[1]);
        near(new Vector3f(0, 1, 1), necks[2]);
        near(new Vector3f(0, 1, 1), necks[3]);
        // and back: null where it is at rest
        assertNull(necks[4]);
        near(new Vector3f(0, 1, 0.5f), necks[5]);
        assertNull(necks[6]);
    }

    @Test
    void aLoopGoesOnFromItsLastRound() {
        LookAt look = look();
        Transformation up = carried(HEAD, new Quaternionf(), new Vector3f(0, 0, 1));
        Transformation any = pose(0, 0, 0, 1);
        // out from tick 5 to 10, back over the end of the round, from 15 to 25: at tick 5 of the next one
        DisplayAnimation.Frame[] frames = {frame(0, 1, HAT, any), frame(5, 5, HEAD, up), frame(12, 2, HAT, any),
                frame(15, 10, HEAD, MODEL.get(HEAD).transformation()), frame(16, 4, HAT, any), frame(18, 7, HAT, any)};
        Vector3f[] necks = look.necks(frames, true, 20);
        near(new Vector3f(0, 1, 0.4f), necks[0]);
        near(new Vector3f(0, 1, 1), necks[2]);
        near(new Vector3f(0, 1, 0.5f), necks[4]);
        // it ends with the frame that takes the head back
        assertNull(necks[5]);
    }
}
