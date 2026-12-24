package me.general_breddok.blockdisplaycreator.sound;

import org.bukkit.Sound;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SoundsTest {

    @Test
    void everySoundIsFoundByTheNameOfItsConstant() {
        for (Sound sound : Sound.values()) {
            assertSame(sound, Sounds.byName(sound.name()));
            assertEquals(sound.name(), Sounds.name(sound));
        }
        assertEquals(Sound.values().length, Sounds.names().size());
    }

    @Test
    void theNameIsReadLoosely() {
        assertSame(Sound.BLOCK_WOOD_BREAK, Sounds.byName(" block_wood_break "));
        assertNull(Sounds.byName("BLOCK_WOOD_BREAKS"));
        assertNull(Sounds.byName(""));
    }
}
