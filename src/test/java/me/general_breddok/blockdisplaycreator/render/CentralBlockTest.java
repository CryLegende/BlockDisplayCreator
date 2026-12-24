package me.general_breddok.blockdisplaycreator.render;

import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockService;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CentralBlockTest {

    @Test
    void theCentralBlockOfItsFileIsItsOwn() {
        assertTrue(BDCCustomBlockService.isCentralBlock(Material.AIR, Material.AIR));
        assertTrue(BDCCustomBlockService.isCentralBlock(Material.OAK_PLANKS, Material.OAK_PLANKS));
        assertTrue(BDCCustomBlockService.isCentralBlock(Material.BARRIER, Material.BARRIER));
    }

    @Test
    void whatNoPlayerPlacesIsToo() {
        // the file said barrier or light when the block was placed, and says air now, or is gone
        assertTrue(BDCCustomBlockService.isCentralBlock(Material.BARRIER, Material.AIR));
        assertTrue(BDCCustomBlockService.isCentralBlock(Material.LIGHT, Material.AIR));
        assertTrue(BDCCustomBlockService.isCentralBlock(Material.LIGHT, null));
    }

    @Test
    void aBlockPutInItsPlaceIsThePlayers() {
        for (Material put : new Material[]{Material.CHEST, Material.SHULKER_BOX, Material.SPAWNER, Material.STONE, Material.WATER}) {
            assertFalse(BDCCustomBlockService.isCentralBlock(put, Material.AIR), put.name());
            assertFalse(BDCCustomBlockService.isCentralBlock(put, Material.LIGHT), put.name());
            assertFalse(BDCCustomBlockService.isCentralBlock(put, null), put.name());
        }
    }
}
