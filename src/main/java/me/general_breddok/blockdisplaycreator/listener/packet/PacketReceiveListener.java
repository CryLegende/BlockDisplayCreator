package me.general_breddok.blockdisplaycreator.listener.packet;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.packettype.PacketTypeCommon;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPickItemFromBlock;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPickItemFromEntity;
import com.jeff_media.customblockdata.CustomBlockData;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockKey;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockService;
import me.general_breddok.blockdisplaycreator.permission.DefaultPermissions;
import me.general_breddok.blockdisplaycreator.render.DisplayRenderer;
import me.general_breddok.blockdisplaycreator.util.EntityUtil;
import me.general_breddok.blockdisplaycreator.util.ItemUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.jetbrains.annotations.Nullable;

import java.util.function.DoubleSupplier;
import java.util.function.Function;

/**
 * The middle click on a custom block, or on one of its entities: it takes the item of the custom block.
 * <p>
 * PacketEvents is loaded, started and stopped by its own plugin: this one only adds its listener to it, and takes it
 * away when it stops.
 */
public final class PacketReceiveListener implements PacketListener {

    /**
     * Blocks from a player beyond which what he picks is left to the server: more than the longest reach a player can
     * be given.
     */
    private static final double MAX_REACH = 72;

    @Nullable
    private static PacketListenerCommon registered;

    /**
     * Starts listening to the middle clicks.
     *
     * @return false when PacketEvents is there but not running
     */
    public static boolean register() {
        if (PacketEvents.getAPI() == null || !PacketEvents.getAPI().isInitialized() || PacketEvents.getAPI().isTerminated()) {
            return false;
        }
        registered = PacketEvents.getAPI().getEventManager().registerListener(new PacketReceiveListener(), PacketListenerPriority.NORMAL);
        return true;
    }

    public static void unregister() {
        if (registered != null && PacketEvents.getAPI() != null) {
            PacketEvents.getAPI().getEventManager().unregisterListener(registered);
        }
        registered = null;
    }

    /**
     * Runs on a network thread, with whatever a client sent: only loaded chunks close to the player are looked at.
     */
    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        PacketTypeCommon packetType = event.getPacketType();

        if (packetType == PacketType.Play.Client.PICK_ITEM_FROM_ENTITY) {

            WrapperPlayClientPickItemFromEntity pickItem = new WrapperPlayClientPickItemFromEntity(event);
            Player player = event.getPlayer();

            Entity entity = EntityUtil.getNearEntity(player.getLocation(), pickItem.getEntityId());

            if (entity == null) {
                return;
            }

            handleSync(event, player, service -> service.getCustomBlock(entity), entity.getPersistentDataContainer(),
                    () -> distance(player, entity.getBoundingBox()));

        } else if (packetType == PacketType.Play.Client.PICK_ITEM_FROM_BLOCK) {

            Vector3i at = new WrapperPlayClientPickItemFromBlock(event).getBlockPos();
            Player player = event.getPlayer();
            Location location = player.getLocation();

            if (location.distanceSquared(new Location(location.getWorld(), at.getX(), at.getY(), at.getZ())) > MAX_REACH * MAX_REACH
                    || !location.getWorld().isChunkLoaded(at.getX() >> 4, at.getZ() >> 4)) {
                return;
            }

            Block block = location.getWorld().getBlockAt(at.getX(), at.getY(), at.getZ());

            handleSync(event, player, service -> service.getCustomBlock(block.getLocation()), new CustomBlockData(block, BlockDisplayCreator.getInstance()),
                    () -> distance(player, block.getBoundingBox()));
        }
    }

    /**
     * @param distance how far from the player's eyes what he picked is: an administrator aiming at a model in
     *                 front of it takes that model's item instead
     */
    private static void handleSync(PacketReceiveEvent event, Player player, Function<CustomBlockService, CustomBlock> picked,
                                   PersistentDataContainer blockContainer, DoubleSupplier distance) {
        if (blockContainer.has(CustomBlockKey.NAME, PersistentDataType.STRING)) {

            event.setCancelled(true);
            Bukkit.getScheduler().runTask(BlockDisplayCreator.getInstance(), () -> {
                DisplayRenderer renderer = BlockDisplayCreator.getInstance().getDisplayRenderer();
                if (renderer != null && renderer.gizmos() != null && renderer.gizmos().pickAimed(player, distance.getAsDouble())) {
                    return;
                }
                CustomBlock block = picked.apply(BlockDisplayCreator.getInstance().getCustomBlockService());
                if (block != null) {
                    selectCustomBlockItem(player, block);
                }
            });
        }
    }

    /**
     * How far from a player's eyes his line of sight enters a box, or how far its middle is when it misses it.
     */
    private static double distance(Player player, BoundingBox box) {
        Location eye = player.getEyeLocation();
        RayTraceResult hit = box.rayTrace(eye.toVector(), eye.getDirection(), 64);
        return hit != null ? hit.getHitPosition().distance(eye.toVector()) : box.getCenter().distance(eye.toVector());
    }

    private static void selectCustomBlockItem(Player player, CustomBlock block) {
        ItemStack blockItem = block.getItem();

        ItemUtil.selectItem(player, ItemUtil.customBlockItem(blockItem.getType(), block.getName()), blockItem, DefaultPermissions.BDC.QUICKSELECT_CREATIVE);
    }
}
