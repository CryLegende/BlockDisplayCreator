package me.general_breddok.blockdisplaycreator.island;

import me.general_breddok.blockdisplaycreator.custom.block.FormerNames;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * How many custom blocks of each name stand in one chunk. Immutable: a change gives a new tally, so that a tally read
 * by one thread never changes under it.
 * <p>
 * Every custom block is counted, whatever its folder: which of them are decorations is only asked when an island is
 * counted, so a folder added to or taken from the excluded ones, or a file moved to another folder, needs no chunk to
 * be read again.
 */
public final class DecorationTally {

    /**
     * A chunk known to hold no custom block.
     */
    public static final DecorationTally EMPTY = new DecorationTally(Map.of(), true);
    /**
     * A chunk known to hold custom blocks whose names were never counted (a line of an older registry file): it is read
     * once in the background.
     */
    public static final DecorationTally UNKNOWN = new DecorationTally(Map.of(), false);

    private final Map<String, Integer> counts;
    private final boolean known;

    private DecorationTally(Map<String, Integer> counts, boolean known) {
        this.counts = counts;
        this.known = known;
    }

    /**
     * A tally of the counts given, those of 0 or less left out. Blocks counted under a name their file had before it was renamed are
     * counted under the one it has now.
     */
    public static DecorationTally of(Map<String, Integer> counts) {
        Map<String, Integer> kept = new HashMap<>();
        counts.forEach((name, count) -> {
            if (name != null && !name.isEmpty() && count != null && count > 0) {
                kept.merge(FormerNames.now(name), count, Integer::sum);
            }
        });
        return kept.isEmpty() ? EMPTY : new DecorationTally(Collections.unmodifiableMap(kept), true);
    }

    /**
     * A tally of the names given, one for each block.
     */
    public static DecorationTally of(Collection<String> names) {
        Map<String, Integer> counts = new HashMap<>();
        for (String name : names) {
            counts.merge(name, 1, Integer::sum);
        }
        return of(counts);
    }

    /**
     * The same tally once files were renamed.
     */
    public DecorationTally renamed() {
        return this.known && this.counts.keySet().stream().anyMatch(FormerNames::isFormer) ? of(this.counts) : this;
    }

    public boolean isKnown() {
        return this.known;
    }

    public boolean isEmpty() {
        return this.counts.isEmpty();
    }

    /**
     * The same tally with {@code delta} more blocks of that name (fewer when negative, never below 0). An unknown
     * tally stays unknown: the chunk is read whole later.
     */
    public DecorationTally plus(String name, int delta) {
        if (!this.known || name == null || name.isEmpty() || delta == 0) {
            return this;
        }
        String now = FormerNames.now(name);
        Map<String, Integer> next = new HashMap<>(this.counts);
        int count = next.getOrDefault(now, 0) + delta;
        if (count > 0) {
            next.put(now, count);
        } else {
            next.remove(now);
        }
        return of(next);
    }

    /**
     * How many blocks of the names that count.
     */
    public int total(Predicate<String> counted) {
        int total = 0;
        for (Map.Entry<String, Integer> entry : this.counts.entrySet()) {
            if (counted.test(entry.getKey())) {
                total += entry.getValue();
            }
        }
        return total;
    }

    /**
     * How many custom blocks, of any name.
     */
    public int all() {
        int total = 0;
        for (int count : this.counts.values()) {
            total += count;
        }
        return total;
    }

    /**
     * The names counted.
     */
    public Set<String> names() {
        return this.counts.keySet();
    }

    public int count(String name) {
        return this.counts.getOrDefault(name, 0);
    }

    /**
     * As written in the registry file: {@code name=count} pairs separated by commas, names URL-encoded so that a comma,
     * an equals sign or a semicolon in a name cannot break the line. Empty for an empty tally.
     */
    public String encode() {
        if (!this.known) {
            throw new IllegalStateException("An unknown tally is not written");
        }
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Integer> entry : new TreeMap<>(this.counts).entrySet()) {
            if (text.length() > 0) {
                text.append(',');
            }
            text.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8)).append('=').append(entry.getValue());
        }
        return text.toString();
    }

    /**
     * Reads what {@link #encode()} wrote.
     *
     * @throws IllegalArgumentException when the text is not a list of {@code name=count} pairs
     */
    public static DecorationTally decode(String text) {
        if (text == null || text.isBlank()) {
            return EMPTY;
        }
        Map<String, Integer> counts = new HashMap<>();
        for (String pair : text.trim().split(",")) {
            int equals = pair.lastIndexOf('=');
            if (equals <= 0 || equals == pair.length() - 1) {
                throw new IllegalArgumentException("Not a name=count pair: " + pair);
            }
            String name = URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8);
            int count;
            try {
                count = Integer.parseInt(pair.substring(equals + 1));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Not a count: " + pair, e);
            }
            if (count < 0) {
                throw new IllegalArgumentException("Negative count: " + pair);
            }
            counts.merge(name, count, Integer::sum);
        }
        return of(counts);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof DecorationTally tally && tally.known == this.known && tally.counts.equals(this.counts);
    }

    @Override
    public int hashCode() {
        return this.counts.hashCode() * 31 + (this.known ? 1 : 0);
    }

    @Override
    public String toString() {
        return this.known ? "{" + encode() + "}" : "unknown";
    }
}
