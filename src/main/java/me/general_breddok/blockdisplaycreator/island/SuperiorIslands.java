package me.general_breddok.blockdisplaycreator.island;

import com.bgsoftware.superiorskyblock.api.SuperiorSkyblockAPI;
import com.bgsoftware.superiorskyblock.api.island.Island;
import com.bgsoftware.superiorskyblock.api.wrappers.BlockPosition;
import com.bgsoftware.superiorskyblock.api.wrappers.SuperiorPlayer;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * What the decoration limit asks SuperiorSkyblock2. The only class of it that names SuperiorSkyblock2's own types:
 * it is loaded only once the plugin is known to be there, and its answers are plain values.
 */
final class SuperiorIslands {

    private SuperiorIslands() {
    }

    /**
     * The island a location is on, the spawn island included; null outside any island.
     */
    @Nullable
    static IslandArea at(Location location) {
        return area(SuperiorSkyblockAPI.getIslandAt(location));
    }

    /**
     * The island of a player, online or not; null when he has none.
     */
    @Nullable
    static IslandArea of(UUID player) {
        SuperiorPlayer superiorPlayer = SuperiorSkyblockAPI.getPlayer(player);
        return superiorPlayer == null ? null : area(superiorPlayer.getIsland());
    }

    /**
     * Whether islands are made in this world.
     */
    static boolean islandsWorld(World world) {
        return SuperiorSkyblockAPI.getGrid().isIslandsWorld(world);
    }

    /**
     * Whether a world is one of the worlds of an island (its overworld, nether or end), asked at a chunk of the island.
     */
    static boolean inWorld(Object handle, World world, int chunkX, int chunkZ) {
        return ((Island) handle).isInside(world, chunkX, chunkZ);
    }

    @Nullable
    private static IslandArea area(@Nullable Island island) {
        if (island == null) {
            return null;
        }
        // the whole area of the island, as getIslandAt finds it: in chunks
        BlockPosition min = island.getMinimumPosition();
        BlockPosition max = island.getMaximumPosition();
        SuperiorPlayer owner = island.getOwner();
        OfflinePlayer offlineOwner = owner == null ? null : owner.asOfflinePlayer();
        return new IslandArea(island.getUniqueId(), island.isSpawn(), offlineOwner,
                min.getX() >> 4, min.getZ() >> 4, max.getX() >> 4, max.getZ() >> 4, island);
    }
}
