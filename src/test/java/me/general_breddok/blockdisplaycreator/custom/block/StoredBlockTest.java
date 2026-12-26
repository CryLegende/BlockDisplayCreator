package me.general_breddok.blockdisplaycreator.custom.block;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class StoredBlockTest {

    @Test
    void whereABlockStandsInItsChunk() {
        assertArrayEquals(new int[]{4, 65, 12}, StoredBlock.position("x4y65z12"));
        assertArrayEquals(new int[]{0, -64, 15}, StoredBlock.position("x0y-64z15"));
    }

    @Test
    void theOtherKeysAreNoBlock() {
        for (String key : new String[]{"", "x", "xyz", "x4y65z", "x4yz12", "xy65z12", "x16y65z0", "x0y65z-1", "x4y65z12a", "a4y65z12", "x4z12y65", "chunk-owner"}) {
            assertNull(StoredBlock.position(key), key);
        }
    }
}
