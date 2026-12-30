package me.general_breddok.blockdisplaycreator.listener.block;

import com.jeff_media.customblockdata.CustomBlockData;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockKey;
import me.general_breddok.blockdisplaycreator.custom.block.BreakHits;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockService;
import me.general_breddok.blockdisplaycreator.service.ServiceManager;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageEvent;

/**
 * Lets a custom block whose central block cannot be mined, a barrier for a full block, be broken by a left click
 * on that block.
 * <p>
 * Such a custom block needs no interaction around it to be broken: the faces of its central block stay free, and
 * other blocks can be placed against them. The break goes through a regular block break, so that protection
 * plugins have their say. In survival it takes several hits (see {@link BreakHits}).
 */
public class BlockDamageListener implements Listener {

    private final ServiceManager<String, CustomBlockService> serviceManager;

    public BlockDamageListener(ServiceManager<String, CustomBlockService> serviceManager) {
        this.serviceManager = serviceManager;
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockDamage(BlockDamageEvent event) {
        Block block = event.getBlock();
        if (block.getType().getHardness() >= 0) {
            return;
        }
        String blockName = me.general_breddok.blockdisplaycreator.custom.block.FormerNames.now(
                new CustomBlockData(block, BlockDisplayCreator.getInstance()).get(CustomBlockKey.NAME, PersistentDataType.STRING));
        if (blockName == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        // in survival a block takes several hits: each click on its central block is one, and only the last one breaks
        // it. A player who may not break it is told so at once and never sees it rock.
        CustomBlock customBlock = BlockBreakListener.allowed(player, block, blockName, this.serviceManager);
        if (customBlock == null || !BreakHits.breaks(player, customBlock, blockName, block.getLocation())) {
            return;
        }
        player.breakBlock(block);
    }
}
