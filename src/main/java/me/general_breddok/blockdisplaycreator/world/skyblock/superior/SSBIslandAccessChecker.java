package me.general_breddok.blockdisplaycreator.world.skyblock.superior;

import com.bgsoftware.superiorskyblock.api.SuperiorSkyblockAPI;
import com.bgsoftware.superiorskyblock.api.island.Island;
import com.bgsoftware.superiorskyblock.api.island.IslandPrivilege;
import com.bgsoftware.superiorskyblock.api.wrappers.SuperiorPlayer;
import lombok.experimental.UtilityClass;
import me.general_breddok.blockdisplaycreator.permission.DefaultPermissions;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

@UtilityClass
public class SSBIslandAccessChecker {
    /**
     * Whether a player may act on a custom block at a location, as far as islands are concerned: what the island allows
     * him, or, while SuperiorSkyblock2 does not know the privilege asked for, only the members of the island.
     */
    public boolean checkIslandAccess(Location location, @Nullable IslandPrivilege privilege, Player player) {
        Island island = SuperiorSkyblockAPI.getIslandAt(location);

        if (island == null)
            return true;

        SuperiorPlayer superiorPlayer = SuperiorSkyblockAPI.getPlayer(player);

        if (player.hasPermission(DefaultPermissions.BDC.SKYBLOCK_BYPASS) || player.hasPermission(DefaultPermissions.SuperiorSkyBlock.BYPASS))
            return true;

        return privilege == null ? island.isMember(superiorPlayer) : island.hasPermission(superiorPlayer, privilege);
    }
}
