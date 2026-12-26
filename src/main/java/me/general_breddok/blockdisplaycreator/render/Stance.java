package me.general_breddok.blockdisplaycreator.render;

import java.util.List;

/**
 * What the blocks of a model that stand alike are sent, worked out once for all of them and off the server thread: the values each
 * part is created with, and those of each frame that moves it. They are the values of the model, raised for a part that stands lower,
 * lowered for one that rides a higher carrier, multiplied for a block of another size: the same for every block that stands upright,
 * the same for every one hung on a wall. A block only puts the numbers of its own entities on them.
 */
final class Stance {

    /**
     * What tells how a block stands apart from another of its model.
     *
     * @param fixed   whether its entities keep a place of their own
     * @param size    what its size is multiplied by
     * @param pitches how its entities are tipped, for each pitch the parts of the model are summoned with; whether they are tipped at
     *                all, for a model without a raised carrier: nothing else depends on it
     */
    record Way(boolean fixed, double size, List<Float> pitches) {
    }

    final Way way;
    /**
     * For each part, the synced values it is created with. A part lowered for its culling box is given the light of its block among
     * them, at the place {@link #lightAt} tells: the one here holds the place.
     */
    final List<?>[] rest;
    /**
     * For each part, where the light of its block goes in {@link #rest}, -1 for a part that takes none.
     */
    final int[] lightAt;
    /**
     * For each animation, for each of its frames, for each part it moves: the values that start it towards its pose, without the fields
     * that never change.
     */
    final List<?>[][][] whole;
    /**
     * The same for a loop, with only what changed since the frame before (see {@link DisplayModel#deltas}), null for an animation
     * without. Null for a part the frame holds where it is.
     */
    final List<?>[][][] delta;
    /**
     * The values that put it in its pose at once.
     */
    final List<?>[][][] jump;

    private Stance(Way way, int parts, int animations) {
        this.way = way;
        this.rest = new List<?>[parts];
        this.lightAt = new int[parts];
        this.whole = new List<?>[animations][][];
        this.delta = new List<?>[animations][][];
        this.jump = new List<?>[animations][][];
    }

    /**
     * Works out what the blocks that stand as this one are sent.
     *
     * @param like a block of the model, that no other thread changes meanwhile
     */
    static Stance of(PlacedDisplay like, NmsBridge nms) {
        DisplayModel model = like.model;
        Stance stance = new Stance(like.way(), model.elements.size(), model.animations.size());
        for (int part = 0; part < stance.rest.length; part++) {
            DisplayModel.Element element = model.elements.get(part);
            List<?> data = like.upright(element) ? element.upright() : element.data();
            stance.lightAt[part] = -1;
            if (like.sink(part) > 0) {
                List<?> lit = nms.litValues(data, 0, 0);
                if (lit != data) {
                    // added last, and what is added after leaves it where it is
                    stance.lightAt[part] = data.size();
                    data = lit;
                }
            }
            stance.rest[part] = like.sent(nms, part, data);
        }
        for (int a = 0; a < stance.whole.length; a++) {
            try {
                stance.animation(like, nms, a);
            } catch (RuntimeException e) {
                throw new ModelReader.Unplayable(model.animations.get(a).name, e);
            }
        }
        return stance;
    }

    private void animation(PlacedDisplay like, NmsBridge nms, int a) {
        DisplayModel model = like.model;
        DisplayAnimation.Frame[] frames = model.animations.get(a).frames;
        byte[][] masks = model.deltas == null ? null : model.deltas[a];
        this.whole[a] = new List<?>[frames.length][];
        this.jump[a] = new List<?>[frames.length][];
        this.delta[a] = masks == null ? null : new List<?>[frames.length][];
        for (int f = 0; f < frames.length; f++) {
            int[] parts = frames[f].parts();
            List<?>[] whole = this.whole[a][f] = new List<?>[parts.length];
            List<?>[] jump = this.jump[a][f] = new List<?>[parts.length];
            List<?>[] delta = masks == null ? null : (this.delta[a][f] = new List<?>[parts.length]);
            for (int i = 0; i < parts.length; i++) {
                int varying = model.varying[parts[i]];
                jump[i] = like.sent(nms, parts[i], frames[f].jumping()[i]);
                if (varying == 0) {
                    // it never leaves its rest: no frame is sent it
                    continue;
                }
                List<?> values = like.sent(nms, parts[i], frames[f].moving()[i]);
                whole[i] = nms.varyingValues(values, varying);
                if (delta != null && !DisplayModel.isHeld(masks[f][i])) {
                    delta[i] = nms.frameValues(values, masks[f][i]);
                }
            }
        }
    }
}
