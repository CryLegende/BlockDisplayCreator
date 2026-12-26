package me.general_breddok.blockdisplaycreator.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModelReaderTest {

    /**
     * The server makes one plain space of the spaces of a command before it runs it: a model read without running it draws the same texts.
     */
    @Test
    void spacesAreThoseOfACommandThatRuns() {
        assertEquals("{text:\"CB 12\"}", ModelReader.asRun("{text:\"CB\u2000 12\"}"));
        assertEquals("{text:\"1, 2, 3 \"}", ModelReader.asRun("  {text:\"1,\u00A02,\u00A03\u00A0\"} "));
        assertEquals("{a:1, b:[ 2 ]}", ModelReader.asRun("{a:1,\t\n  b:[ 2   ]}"));
        // one that does not break is taken for a letter: two of them stay two
        assertEquals("a  b", ModelReader.asRun("a\u00A0\u00A0b"));
        assertEquals("a\u202Fb", ModelReader.asRun("a\u202Fb"));
        assertEquals("", ModelReader.asRun("   "));
    }
}
