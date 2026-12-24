package me.general_breddok.blockdisplaycreator.world.skyblock.superior;

import com.bgsoftware.superiorskyblock.api.island.IslandPrivilege;
import org.jetbrains.annotations.Nullable;

public class SSBIslandPrivileges {
    @Nullable
    public static IslandPrivilege PLACE_CB;
    @Nullable
    public static IslandPrivilege BREAK_CB;
    @Nullable
    public static IslandPrivilege INTERACT_CB;

    public void registerFlags() {
        PLACE_CB = privilege("PLACE_CB");
        BREAK_CB = privilege("BREAK_CB");
        INTERACT_CB = privilege("INTERACT_CB");
    }

    /**
     * A privilege of this plugin: the one SuperiorSkyblock2 already has when the plugin is loaded again while the server
     * runs, since the islands keep their choices with it.
     */
    private static IslandPrivilege privilege(String name) {
        for (IslandPrivilege known : IslandPrivilege.values()) {
            if (name.equalsIgnoreCase(known.getName())) {
                return known;
            }
        }
        IslandPrivilege.register(name);
        return IslandPrivilege.getByName(name);
    }
}
