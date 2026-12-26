package me.general_breddok.blockdisplaycreator.island;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecorationTallyTest {

    @Test
    void addsAndRemovesByName() {
        DecorationTally tally = DecorationTally.EMPTY.plus("Frog_guitar", 1).plus("Frog_guitar", 1).plus("ADMIN_Moulin", 1);
        assertEquals(2, tally.count("Frog_guitar"));
        assertEquals(3, tally.all());
        tally = tally.plus("Frog_guitar", -1).plus("ADMIN_Moulin", -1);
        assertEquals(1, tally.all());
        assertEquals(0, tally.count("ADMIN_Moulin"));
        // never below 0, an emptied tally is the empty one
        tally = tally.plus("Frog_guitar", -5);
        assertTrue(tally.isEmpty());
        assertTrue(tally.isKnown());
        assertSame(DecorationTally.EMPTY, tally);
    }

    @Test
    void countsTheNamesOfTheBlocksOfAChunk() {
        DecorationTally tally = DecorationTally.of(List.of("Frog_guitar", "ADMIN_Moulin", "Frog_guitar"));
        assertEquals(2, tally.count("Frog_guitar"));
        assertEquals(3, tally.all());
        assertEquals(DecorationTally.of(Map.of("Frog_guitar", 2, "ADMIN_Moulin", 1)), tally);
        assertSame(DecorationTally.EMPTY, DecorationTally.of(List.of()));
    }

    @Test
    void unknownStaysUnknown() {
        DecorationTally tally = DecorationTally.UNKNOWN.plus("Frog_guitar", 1);
        assertSame(DecorationTally.UNKNOWN, tally);
        assertFalse(tally.isKnown());
        assertEquals(0, tally.total(name -> true));
        assertThrows(IllegalStateException.class, tally::encode);
    }

    @Test
    void totalCountsOnlyTheNamesThatCount() {
        DecorationTally tally = DecorationTally.of(Map.of("Frog_guitar", 2, "ADMIN_Moulin", 3, "N26_Canne_sucre", 1));
        Set<String> counted = Set.of("Frog_guitar", "N26_Canne_sucre");
        assertEquals(3, tally.total(counted::contains));
        assertEquals(6, tally.all());
    }

    @Test
    void encodeAndDecodeAgree() {
        DecorationTally tally = DecorationTally.of(Map.of("Frog_guitar", 2, "ADMIN_Moulin", 1, "odd,name=x;y é", 4));
        String text = tally.encode();
        assertEquals("ADMIN_Moulin=1,Frog_guitar=2,odd%2Cname%3Dx%3By+%C3%A9=4", text);
        assertEquals(tally, DecorationTally.decode(text));
        assertEquals("", DecorationTally.EMPTY.encode());
        assertSame(DecorationTally.EMPTY, DecorationTally.decode(""));
        assertSame(DecorationTally.EMPTY, DecorationTally.decode("Frog=0"));
    }

    @Test
    void decodeRefusesWhatItDidNotWrite() {
        assertThrows(IllegalArgumentException.class, () -> DecorationTally.decode("Frog"));
        assertThrows(IllegalArgumentException.class, () -> DecorationTally.decode("Frog="));
        assertThrows(IllegalArgumentException.class, () -> DecorationTally.decode("=3"));
        assertThrows(IllegalArgumentException.class, () -> DecorationTally.decode("Frog=two"));
        assertThrows(IllegalArgumentException.class, () -> DecorationTally.decode("Frog=-1"));
    }

    @Test
    void sameNameTwiceAddsUp() {
        assertEquals(5, DecorationTally.decode("Frog=2,Frog=3").count("Frog"));
    }
}
