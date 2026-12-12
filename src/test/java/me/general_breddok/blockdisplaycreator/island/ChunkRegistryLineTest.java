package me.general_breddok.blockdisplaycreator.island;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkRegistryLineTest {

    /**
     * How the plugin read the file before the counts (DisplayRenderer.loadRegistry of fa34e79): the key and whether the
     * chunk waits to be wiped.
     */
    private static Map.Entry<String, Boolean> readByOlderPlugin(String line) {
        line = line.trim();
        if (line.endsWith(";reset")) {
            return Map.entry(line.substring(0, line.length() - ";reset".length()), Boolean.TRUE);
        }
        return Map.entry(line, Boolean.FALSE);
    }

    @Test
    void anOlderLineIsAChunkNotCounted() {
        ChunkRegistryLine line = ChunkRegistryLine.parse("SuperiorWorld;1723;-2702");
        assertTrue(line.isChunk());
        assertEquals("SuperiorWorld;1723;-2702", line.key());
        assertEquals("SuperiorWorld", line.world());
        assertEquals(1723, line.x());
        assertEquals(-2702, line.z());
        assertFalse(line.reset());
        assertSame(DecorationTally.UNKNOWN, line.tally());
    }

    @Test
    void aResetLineHoldsNothing() {
        ChunkRegistryLine line = ChunkRegistryLine.parse("  SuperiorWorld;5;6;reset ");
        assertEquals("SuperiorWorld;5;6", line.key());
        assertTrue(line.reset());
        assertSame(DecorationTally.EMPTY, line.tally());
    }

    @Test
    void aCountedLine() {
        ChunkRegistryLine line = ChunkRegistryLine.parse("SuperiorWorld;-3;4;Frog_guitar=2,N26_Canne_sucre=1");
        assertEquals("SuperiorWorld;-3;4", line.key());
        assertFalse(line.reset());
        assertEquals(2, line.tally().count("Frog_guitar"));
        assertEquals(1, line.tally().count("N26_Canne_sucre"));
        assertTrue(line.tally().isKnown());
    }

    @Test
    void aChunkCountedEmpty() {
        ChunkRegistryLine line = ChunkRegistryLine.parse("spawn;0;0;");
        assertEquals("spawn;0;0", line.key());
        assertSame(DecorationTally.EMPTY, line.tally());
    }

    @Test
    void aBrokenTallyIsReadAgain() {
        ChunkRegistryLine line = ChunkRegistryLine.parse("spawn;0;0;Frog");
        assertEquals("spawn;0;0", line.key());
        assertSame(DecorationTally.UNKNOWN, line.tally());
    }

    @Test
    void whatIsNotAChunkIsKeptWhole() {
        ChunkRegistryLine line = ChunkRegistryLine.parse("something else");
        assertFalse(line.isChunk());
        assertEquals("something else", line.key());
        assertNull(line.tally());
        line = ChunkRegistryLine.parse("world;a;b;Frog=1");
        assertFalse(line.isChunk());
        assertEquals("world;a;b;Frog=1", line.key());
        assertNull(ChunkRegistryLine.parse("   "));
        assertNull(ChunkRegistryLine.parse(null));
    }

    @Test
    void formatAndParseAgree() {
        DecorationTally tally = DecorationTally.of(Map.of("Frog_guitar", 2, "X_dollar", 1));
        String key = ChunkRegistryLine.key("SuperiorWorld", -12, 40);
        assertEquals("SuperiorWorld;-12;40", key);
        String text = ChunkRegistryLine.format(key, false, tally);
        assertEquals("SuperiorWorld;-12;40;Frog_guitar=2,X_dollar=1", text);
        assertEquals(tally, ChunkRegistryLine.parse(text).tally());
        assertEquals(key, ChunkRegistryLine.format(key, false, null));
        assertEquals(key, ChunkRegistryLine.format(key, false, DecorationTally.UNKNOWN));
        assertEquals(key + ";", ChunkRegistryLine.format(key, false, DecorationTally.EMPTY));
        assertEquals(key + ";reset", ChunkRegistryLine.format(key, true, tally));
    }

    @Test
    void anOlderPluginStillReadsTheResetMarks() {
        // a jar put back after this one: wipes still waiting are found, counted lines are keys of no chunk to it
        assertEquals(Map.entry("SuperiorWorld;5;6", Boolean.TRUE), readByOlderPlugin(ChunkRegistryLine.format("SuperiorWorld;5;6", true, null)));
        assertEquals(Map.entry("SuperiorWorld;5;6", Boolean.FALSE), readByOlderPlugin(ChunkRegistryLine.format("SuperiorWorld;5;6", false, null)));
        assertFalse(readByOlderPlugin("SuperiorWorld;5;6;Frog=1").getValue());
    }

    @Test
    void fileLines() {
        Map<String, DecorationTally> tallies = new LinkedHashMap<>();
        tallies.put("w;0;0", DecorationTally.of(Map.of("Frog", 1)));
        // known empty, listed by the renderer: written empty, not read again
        tallies.put("w;1;0", DecorationTally.EMPTY);
        // known empty, not listed: nothing to write
        tallies.put("w;2;0", DecorationTally.EMPTY);
        tallies.put("w;3;0", DecorationTally.UNKNOWN);
        // waiting to be wiped: the mark alone
        tallies.put("w;4;0", DecorationTally.of(Map.of("Frog", 3)));
        // custom blocks the renderer does not list (no model): written all the same
        tallies.put("w;5;0", DecorationTally.of(Map.of("Old", 2)));
        Map<String, Boolean> registry = new LinkedHashMap<>();
        registry.put("w;0;0", false);
        registry.put("w;1;0", false);
        registry.put("w;3;0", false);
        registry.put("w;4;0", true);
        // listed but never tallied: written without a tally
        registry.put("w;6;0", false);
        registry.put("w;7;0", true);
        List<String> lines = ChunkRegistryLine.fileLines(tallies, registry);
        assertEquals(List.of("w;0;0;Frog=1", "w;1;0;", "w;3;0", "w;5;0;Old=2", "w;4;0;reset", "w;6;0", "w;7;0;reset"), lines);
    }
}
