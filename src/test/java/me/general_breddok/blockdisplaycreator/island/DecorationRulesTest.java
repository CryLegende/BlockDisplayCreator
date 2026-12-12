package me.general_breddok.blockdisplaycreator.island;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecorationRulesTest {

    private static final Path REPOSITORY = Path.of("plugins", "BlockDisplayCreator", "custom-blocks");

    @Test
    void folderIsTheFirstOneUnderCustomBlocks() {
        assertEquals("deco", DecorationRules.folderOf(REPOSITORY, REPOSITORY.resolve("deco/Frog_guitar.yml")));
        assertEquals("noel2026", DecorationRules.folderOf(REPOSITORY, REPOSITORY.resolve("noel2026/sapins/Sapin.yml")));
        assertEquals("admin", DecorationRules.folderOf(REPOSITORY, REPOSITORY.resolve("ADMIN/ADMIN_Moulin.yml")));
        // right in custom-blocks, or elsewhere: no folder
        assertEquals("", DecorationRules.folderOf(REPOSITORY, REPOSITORY.resolve("barrel.yml")));
        assertEquals("", DecorationRules.folderOf(REPOSITORY, Path.of("plugins", "Other", "x", "y.yml")));
    }

    @Test
    void foldersAreReadLooselyFromTheConfiguration() {
        assertEquals(Set.of("admin", "import", "noel2026"), DecorationRules.folders(List.of(" Admin ", "/import/", "noel2026\\")));
        assertEquals(Set.of("admin", "jake"), DecorationRules.folders(List.of("admin, jake")));
        assertEquals(Set.of("blocs"), DecorationRules.folders(Arrays.asList(null, "", "blocs")));
        assertTrue(DecorationRules.folders(null).isEmpty());
    }

    @Test
    void excludedFoldersDoNotCount() {
        Set<String> excluded = DecorationRules.folders(DecorationRules.DEFAULT_EXCLUDED);
        assertFalse(DecorationRules.counts("admin", excluded));
        assertFalse(DecorationRules.counts("ARENE", excluded));
        assertFalse(DecorationRules.counts("blocs", excluded));
        assertTrue(DecorationRules.counts("deco", excluded));
        assertTrue(DecorationRules.counts("noel2026", excluded));
        // a block right in custom-blocks counts
        assertTrue(DecorationRules.counts("", excluded));
        // a block whose file is unknown does not
        assertFalse(DecorationRules.counts(null, excluded));
    }

    @Test
    void limitText() {
        assertEquals(12, DecorationRules.readLimit("12"));
        assertEquals(12, DecorationRules.readLimit("  12 "));
        assertEquals(7, DecorationRules.readLimit("007"));
        assertEquals(0, DecorationRules.readLimit("0"));
        assertEquals(0, DecorationRules.readLimit("000"));
        assertEquals(Integer.MAX_VALUE, DecorationRules.readLimit("12345678901"));
        assertEquals(DecorationRules.UNREADABLE, DecorationRules.readLimit("-1"));
        assertEquals(DecorationRules.UNREADABLE, DecorationRules.readLimit("12.0"));
        assertEquals(DecorationRules.UNREADABLE, DecorationRules.readLimit("douze"));
        assertEquals(DecorationRules.UNREADABLE, DecorationRules.readLimit("%shameliorations_valeur_decorations%"));
        assertEquals(DecorationRules.UNREADABLE, DecorationRules.readLimit(""));
        assertEquals(DecorationRules.UNREADABLE, DecorationRules.readLimit(null));
        assertTrue(DecorationRules.noLimit(""));
        assertTrue(DecorationRules.noLimit("  "));
        assertTrue(DecorationRules.noLimit(null));
        assertFalse(DecorationRules.noLimit("0"));
    }
}
