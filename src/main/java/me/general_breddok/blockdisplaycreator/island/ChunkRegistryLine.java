package me.general_breddok.blockdisplaycreator.island;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One line of {@code packet-display-chunks.txt}, the chunks holding custom blocks:
 * <ul>
 *     <li>{@code world;x;z}: a chunk whose custom blocks were never counted (the form written before the counts);</li>
 *     <li>{@code world;x;z;Name=2,Other=1}: the custom blocks it holds, by name ({@link DecorationTally#encode()});
 *     {@code world;x;z;} when it holds none;</li>
 *     <li>{@code world;x;z;reset}: a chunk wiped while it was not loaded, cleaned when it next loads (it holds none).</li>
 * </ul>
 * An older plugin reads the first and last forms as before; a counted line is a key of no chunk to it, which changes
 * nothing it does.
 */
public final class ChunkRegistryLine {

    public static final String RESET_MARK = ";reset";

    private final String key;
    private final boolean reset;
    @Nullable
    private final DecorationTally tally;
    private final boolean chunk;
    private final String world;
    private final int x;
    private final int z;

    private ChunkRegistryLine(String key, boolean reset, @Nullable DecorationTally tally, boolean chunk, String world, int x, int z) {
        this.key = key;
        this.reset = reset;
        this.tally = tally;
        this.chunk = chunk;
        this.world = world;
        this.x = x;
        this.z = z;
    }

    /**
     * The key of a chunk in the registry, as the renderer writes it.
     */
    public static String key(String world, int chunkX, int chunkZ) {
        return world + ";" + chunkX + ";" + chunkZ;
    }

    /**
     * Reads a line of the file.
     *
     * @return null for an empty line
     */
    @Nullable
    public static ChunkRegistryLine parse(String line) {
        if (line == null) {
            return null;
        }
        line = line.trim();
        if (line.isEmpty()) {
            return null;
        }
        if (line.endsWith(RESET_MARK)) {
            String key = line.substring(0, line.length() - RESET_MARK.length());
            return withKey(key, true, DecorationTally.EMPTY);
        }
        int first = line.indexOf(';');
        int second = first < 0 ? -1 : line.indexOf(';', first + 1);
        int third = second < 0 ? -1 : line.indexOf(';', second + 1);
        if (third < 0) {
            return withKey(line, false, DecorationTally.UNKNOWN);
        }
        String key = line.substring(0, third);
        DecorationTally tally;
        try {
            tally = DecorationTally.decode(line.substring(third + 1));
        } catch (IllegalArgumentException e) {
            tally = DecorationTally.UNKNOWN;
        }
        ChunkRegistryLine parsed = withKey(key, false, tally);
        // not a chunk: kept whole, as an older plugin keeps any line
        return parsed.chunk ? parsed : new ChunkRegistryLine(line, false, null, false, null, 0, 0);
    }

    private static ChunkRegistryLine withKey(String key, boolean reset, DecorationTally tally) {
        String[] parts = key.split(";", -1);
        if (parts.length == 3 && !parts[0].isEmpty()) {
            try {
                int x = Integer.parseInt(parts[1]);
                int z = Integer.parseInt(parts[2]);
                return new ChunkRegistryLine(key, reset, tally, true, parts[0], x, z);
            } catch (NumberFormatException ignored) {
                // not a chunk
            }
        }
        return new ChunkRegistryLine(key, reset, null, false, null, 0, 0);
    }

    /**
     * Writes a line of the file.
     *
     * @param tally null or {@link DecorationTally#UNKNOWN} when the custom blocks of the chunk are not counted
     */
    public static String format(String key, boolean reset, @Nullable DecorationTally tally) {
        if (reset) {
            return key + RESET_MARK;
        }
        if (tally == null || !tally.isKnown()) {
            return key;
        }
        return key + ";" + tally.encode();
    }

    /**
     * The lines of the file: each chunk tallied (an empty tally only for a chunk the registry lists), then each chunk of
     * the registry not tallied (without a tally, read again at the next start). A chunk waiting to be wiped is written
     * with its mark alone: it holds nothing any more.
     *
     * @param tallies  by chunk key, what each chunk holds
     * @param registry by chunk key, the chunks the renderer lists, true for those waiting to be wiped
     */
    public static List<String> fileLines(Map<String, DecorationTally> tallies, Map<String, Boolean> registry) {
        Map<String, String> lines = new LinkedHashMap<>();
        tallies.forEach((chunk, tally) -> {
            Boolean reset = registry.get(chunk);
            if (Boolean.TRUE.equals(reset) || reset == null && tally.isKnown() && tally.isEmpty()) {
                return;
            }
            lines.put(chunk, format(chunk, false, tally));
        });
        registry.forEach((chunk, reset) -> {
            if (Boolean.TRUE.equals(reset)) {
                lines.put(chunk, format(chunk, true, null));
            } else {
                lines.putIfAbsent(chunk, chunk);
            }
        });
        return new ArrayList<>(lines.values());
    }

    /**
     * The key of the line in the registry: {@code world;x;z} for a chunk.
     */
    public String key() {
        return this.key;
    }

    public boolean reset() {
        return this.reset;
    }

    /**
     * What the chunk holds, {@link DecorationTally#UNKNOWN} when it was not counted; null for a line that is not a chunk.
     */
    @Nullable
    public DecorationTally tally() {
        return this.tally;
    }

    /**
     * Whether the line is a chunk ({@code world;x;z} with whole numbers).
     */
    public boolean isChunk() {
        return this.chunk;
    }

    public String world() {
        return this.world;
    }

    public int x() {
        return this.x;
    }

    public int z() {
        return this.z;
    }
}
