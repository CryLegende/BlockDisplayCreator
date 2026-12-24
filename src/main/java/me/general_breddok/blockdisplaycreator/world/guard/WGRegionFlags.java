package me.general_breddok.blockdisplaycreator.world.guard;

import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import org.jetbrains.annotations.Nullable;

public class WGRegionFlags {
    @Nullable
    public static StateFlag PLACE_CB;
    @Nullable
    public static StateFlag BREAK_CB;
    @Nullable
    public static StateFlag INTERACT_CB;

    public void registerFlags() {
        FlagRegistry registry = WorldGuard.getInstance().getFlagRegistry();

        PLACE_CB = flag(registry, "place-cb", false);
        BREAK_CB = flag(registry, "break-cb", false);
        INTERACT_CB = flag(registry, "interact-cb", true);
    }

    /**
     * A flag of this plugin: the one WorldGuard already has when the plugin is loaded again while the server runs, since
     * the regions keep their values with it.
     */
    private static StateFlag flag(FlagRegistry registry, String name, boolean allowed) {
        if (registry.get(name) instanceof StateFlag known) {
            return known;
        }
        StateFlag flag = new StateFlag(name, allowed);
        try {
            registry.register(flag);
        } catch (FlagConflictException | IllegalStateException e) {
            // too late for WorldGuard to know it, regions cannot set it: its default still applies
            org.bukkit.Bukkit.getLogger().warning("[BlockDisplayCreator] WorldGuard does not take the flag " + name + " (" + e.getMessage() + "): its default applies everywhere until the server restarts");
        }
        return flag;
    }
}
