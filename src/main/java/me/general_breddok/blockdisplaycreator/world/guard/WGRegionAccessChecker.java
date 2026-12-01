package me.general_breddok.blockdisplaycreator.world.guard;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.LocalPlayer;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.bukkit.WorldGuardPlugin;
import com.sk89q.worldguard.internal.platform.WorldGuardPlatform;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import lombok.experimental.UtilityClass;
import me.general_breddok.blockdisplaycreator.permission.DefaultPermissions;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;


@UtilityClass
public class WGRegionAccessChecker {

    /**
     * Whether a player may act on a custom block at a location, as far as WorldGuard regions are concerned.
     * <p>
     * Outside any region there is no restriction. Members of every region there and players with a bypass
     * permission may always act. Anyone else gets the value of the flag in those regions, the way WorldGuard
     * reads it (priorities, parents, region groups, the global region), and the default of the flag when no
     * region sets it: interact-cb is allowed by default, place-cb and break-cb are not.
     */
    public boolean checkRegionAccess(@NotNull Location location, StateFlag flag, Player player) {
        if (location.getWorld() == null || player == null)
            return true;

        if (flag == null)
            return true;

        ApplicableRegionSet regions = WorldGuard.getInstance().getPlatform().getRegionContainer()
                .createQuery()
                .getApplicableRegions(BukkitAdapter.adapt(location));

        if (regions.size() == 0)
            return true;

        LocalPlayer localPlayer = WorldGuardPlugin.inst().wrapPlayer(player);

        if (regions.isMemberOfAll(localPlayer))
            return true;

        if (player.hasPermission(DefaultPermissions.BDC.WG_BYPASS) || player.hasPermission(DefaultPermissions.WorldGuard.WORLD_REGION_BYPASS + location.getWorld().getName()))
            return true;

        StateFlag.State state = regions.queryState(localPlayer, flag);

        if (state == null)
            state = flag.getDefault();

        return state == StateFlag.State.ALLOW;
    }

    /**
     * Whether WorldGuard itself lets a player build at a location: whether it would let him place a block there and
     * break one. It reads the build, block-place and block-break flags of the regions there and of the global region
     * (a world whose global region denies build denies it, even where no other region applies), honours the members of
     * those regions, and WorldGuard's own bypass: the worldguard.region.bypass.&lt;world&gt; permission, operators while
     * op-permissions is on, unless /rg bypass turned it off.
     */
    public boolean mayBuild(@NotNull Location location, Player player) {
        if (location.getWorld() == null || player == null)
            return true;

        LocalPlayer localPlayer = WorldGuardPlugin.inst().wrapPlayer(player);
        WorldGuardPlatform platform = WorldGuard.getInstance().getPlatform();

        if (platform.getSessionManager().hasBypass(localPlayer, BukkitAdapter.adapt(location.getWorld())))
            return true;

        RegionQuery query = platform.getRegionContainer().createQuery();
        com.sk89q.worldedit.util.Location at = BukkitAdapter.adapt(location);

        return query.testBuild(at, localPlayer, Flags.BLOCK_PLACE) && query.testBuild(at, localPlayer, Flags.BLOCK_BREAK);
    }
}
