package me.general_breddok.blockdisplaycreator.listener.block;

import com.jeff_media.customblockdata.CustomBlockData;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.common.BDCDependentPluginsManager;
import me.general_breddok.blockdisplaycreator.common.DeprecatedFeatureAdapter;
import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockService;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockKey;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockPermissions;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockService;
import me.general_breddok.blockdisplaycreator.custom.block.option.CustomBlockBreakOption;
import me.general_breddok.blockdisplaycreator.custom.block.option.CustomBlockOption;
import me.general_breddok.blockdisplaycreator.file.config.value.BooleanConfigValue;
import me.general_breddok.blockdisplaycreator.file.config.value.StringMessagesValue;
import me.general_breddok.blockdisplaycreator.permission.DefaultPermissions;
import me.general_breddok.blockdisplaycreator.service.ServiceManager;
import me.general_breddok.blockdisplaycreator.util.ChatUtil;
import me.general_breddok.blockdisplaycreator.world.guard.WGRegionAccessChecker;
import me.general_breddok.blockdisplaycreator.world.guard.WGRegionFlags;
import me.general_breddok.blockdisplaycreator.world.skyblock.superior.SSBIslandAccessChecker;
import me.general_breddok.blockdisplaycreator.world.skyblock.superior.SSBIslandPrivileges;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.persistence.PersistentDataType;

public class BlockBreakListener implements Listener {

    private final ServiceManager<String, CustomBlockService> serviceManager;

    public BlockBreakListener(ServiceManager<String, CustomBlockService> serviceManager) {
        this.serviceManager = serviceManager;
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlock();
        String blockName = me.general_breddok.blockdisplaycreator.custom.block.FormerNames.now(
                new CustomBlockData(block, BlockDisplayCreator.getInstance()).get(CustomBlockKey.NAME, PersistentDataType.STRING));

        if (blockName == null)
            return;

        AbstractCustomBlock definition = serviceOf(block, this.serviceManager).getStorage().getAbstractCustomBlock(blockName);
        if (!BDCCustomBlockService.isCentralBlock(block.getType(), definition == null ? null : definition.getCentralMaterial())) {
            // a block of his own, put where the custom block leaves the place free: it alone is broken, as any block
            return;
        }

        CustomBlock customBlock = allowed(player, block, blockName, this.serviceManager);
        if (customBlock == null) {
            // the central block stays: without it the custom block could no longer be broken
            event.setCancelled(true);
            return;
        }

        event.setDropItems(false);

        CustomBlockOption[] options = new CustomBlockOption[5];

        if (!(player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR)) {
            options[0] = CustomBlockBreakOption.DROP_ITEM;
        }

        try {
            serviceOf(block, this.serviceManager).breakBlock(customBlock, player, options);
        } catch (IllegalArgumentException ignore) {
        }
    }

    /**
     * The custom block a player may break whose central block this is, or null after telling him why not: its file
     * says {@code breakable: false} or an administrator made it unbreakable, the blocks-destruction option, regions,
     * islands, the file's permissions.
     */
    @org.jetbrains.annotations.Nullable
    public static CustomBlock allowed(Player player, Block block, String blockName, ServiceManager<String, CustomBlockService> serviceManager) {
        Location blockLocation = block.getLocation();

        // the central block of a block its file says "breakable: false" of, or that an administrator made unbreakable
        // from its gizmo: not broken by hand either (/bdc custom-block break removes it)
        me.general_breddok.blockdisplaycreator.render.DisplayRenderer renderer = BlockDisplayCreator.getInstance().getDisplayRenderer();
        if (!me.general_breddok.blockdisplaycreator.listener.entity.EntityDamageByEntityListener.breakable(blockName)
                || (renderer != null && renderer.protects(blockLocation))) {
            if (BooleanConfigValue.BLOCKS_DESTRUCTION || player.hasPermission(DefaultPermissions.BDC.CustomBlock.BLOCKS_DESTRUCTION)) {
                ChatUtil.sendMessage(player, StringMessagesValue.PROTECTED_BREAK
                        .replace("%x%", String.valueOf(block.getX())).replace("%y%", String.valueOf(block.getY()))
                        .replace("%z%", String.valueOf(block.getZ())).replace("%world%", block.getWorld().getName()));
            }
            return null;
        }

        if (!BooleanConfigValue.BLOCKS_DESTRUCTION) {
            if (!player.hasPermission(DefaultPermissions.BDC.CustomBlock.BLOCKS_DESTRUCTION)) {
                ChatUtil.sendMessage(player, StringMessagesValue.PERMISSION_DENIED_BREAK);
                return null;
            }
        }

        CustomBlock customBlock = serviceOf(block, serviceManager).getCustomBlock(blockLocation);

        if (customBlock == null) {
            ChatUtil.sendMessage(player, StringMessagesValue.CUSTOM_BLOCK_NOT_FOUND.replace("%customblock_name%", blockName));
            return null;
        }

        if (!checkAccess(player, customBlock)) {
            return null;
        }

        return customBlock;
    }

    /**
     * The service of the custom block whose central block this is.
     */
    static CustomBlockService serviceOf(Block block, ServiceManager<String, CustomBlockService> serviceManager) {
        String serviceClassName = new CustomBlockData(block, BlockDisplayCreator.getInstance()).get(CustomBlockKey.SERVICE_CLASS, PersistentDataType.STRING);
        return serviceManager.getService(DeprecatedFeatureAdapter.checkMissingServiceClass(serviceClassName));
    }

    private static boolean checkAccess(Player player, CustomBlock customBlock) {
        BDCDependentPluginsManager dependentPluginManager = BlockDisplayCreator.getInstance().getDependentPluginsManager();
        Location customBlockLocation = customBlock.getLocation();

        if (dependentPluginManager.isWorldGuardAvailable()) {
            if (!WGRegionAccessChecker.checkRegionAccess(customBlockLocation, WGRegionFlags.BREAK_CB, player)) {
                ChatUtil.sendPlaceholderMessage(player, StringMessagesValue.REGION_DENIED_BREAK);
                return false;
            }
        }

        if (dependentPluginManager.isSuperiorSkyblockAvailable()) {
            if (!SSBIslandAccessChecker.checkIslandAccess(customBlockLocation, SSBIslandPrivileges.BREAK_CB, player)) {
                ChatUtil.sendPlaceholderMessage(player, StringMessagesValue.ISLAND_DENIED_BREAK);
                return false;
            }
        }

        CustomBlockPermissions permissions = customBlock.getPermissions();

        if (permissions != null) {
            if (!permissions.hasPermissions(player, CustomBlockPermissions.Type.BREAK)) {
                ChatUtil.sendPlaceholderMessage(player, StringMessagesValue.PERMISSION_DENIED_BREAK);
                return false;
            }
        }
        return true;
    }
}
