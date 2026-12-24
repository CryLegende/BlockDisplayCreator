package me.general_breddok.blockdisplaycreator.render;

import java.util.ArrayList;
import java.util.List;

/**
 * The packets a player is about to be sent, cut into bundles: what is added together stays together and in its order, and
 * what fits goes in the same bundle as what came before.
 */
final class Parcel {

    /**
     * A bundle takes no more once it holds this many packets: a player who arrives among a hundred models gets them a
     * few at a time, the first ones without waiting for the last.
     */
    static final int FULL = 256;
    /**
     * A client disconnects on a bundle of more than 4096 packets ("Too many packets in a bundle"), and a proxy or
     * ViaVersion may add some on the way: packets added together are only parted past this many.
     */
    static final int LIMIT = 2000;

    private final List<List<Object>> bundles = new ArrayList<>();

    /**
     * Adds packets a client is to apply in a single frame.
     */
    void add(List<Object> together) {
        for (int from = 0; from < together.size(); from += LIMIT) {
            List<Object> part = together.subList(from, Math.min(together.size(), from + LIMIT));
            List<Object> last = this.bundles.isEmpty() ? null : this.bundles.get(this.bundles.size() - 1);
            if (last != null && last.size() + part.size() <= FULL) {
                last.addAll(part);
            } else {
                this.bundles.add(new ArrayList<>(part));
            }
        }
    }

    /**
     * The bundles, in order, none of them empty. They are not to be changed once sent.
     */
    List<List<Object>> bundles() {
        return this.bundles;
    }
}
