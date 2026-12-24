package me.general_breddok.blockdisplaycreator.version;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MinecraftVersionTest {

    @Test
    void aListedVersionIsItself() {
        for (MinecraftVersion version : MinecraftVersion.values()) {
            assertSame(version, MinecraftVersion.closest(version.getLine()));
        }
    }

    @Test
    void theListIsInOrder() {
        // the comparisons between versions go by their place in the list
        MinecraftVersion previous = null;
        for (MinecraftVersion version : MinecraftVersion.values()) {
            if (previous != null) {
                assertSame(previous, version.getPrevious());
                assertTrue(MinecraftVersion.closest(previous.getLine() + ".0").ordinal() < version.ordinal());
            }
            previous = version;
        }
    }

    @Test
    void aNewerVersionCountsAsTheNewestKnown() {
        MinecraftVersion newest = MinecraftVersion.values()[MinecraftVersion.values().length - 1];
        assertSame(newest, MinecraftVersion.closest("26.4.2"));
        assertSame(newest, MinecraftVersion.closest("26.5"));
        assertSame(newest, MinecraftVersion.closest("27.1"));
        assertSame(newest, MinecraftVersion.closest("27"));
    }

    @Test
    void aVersionBetweenTwoOthersCountsAsTheOlderOne() {
        assertSame(MinecraftVersion.V26_2, MinecraftVersion.closest("26.2.1"));
        assertSame(MinecraftVersion.V1_21_11, MinecraftVersion.closest("1.21.12"));
    }

    @Test
    void anOlderVersionOrATextIsNone() {
        assertNull(MinecraftVersion.closest("1.19.3"));
        assertNull(MinecraftVersion.closest("1.8.8"));
        assertNull(MinecraftVersion.closest(""));
        assertNull(MinecraftVersion.closest("26.x"));
    }

    @Test
    void theVersionIsReadFromWhatTheServerTells() {
        assertEquals("26.4", VersionManager.extractVersion("26.4.build.205-stable"));
        assertEquals("26.4.1", VersionManager.extractVersion("26.4.1.build.3-alpha"));
        assertEquals("1.21.11", VersionManager.extractVersion("1.21.11-R0.1-SNAPSHOT"));
        assertEquals("27", VersionManager.extractVersion("27-R0.1-SNAPSHOT"));
        assertThrows(IllegalArgumentException.class, () -> VersionManager.extractVersion("git-Paper"));
    }
}
