package me.general_breddok.blockdisplaycreator.util;

import lombok.experimental.UtilityClass;
import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;

@UtilityClass
public class TemporaryPermissions {

    /**
     * Runs a task while a player, or an entity, holds permissions he may lack. What was added is taken back when the
     * task ends, even on an error: he is left with the permissions he had, neither granted nor denied any of them.
     */
    public void with(@NotNull Plugin plugin, @NotNull Permissible holder, @NotNull Collection<String> permissions, @NotNull Runnable task) {
        PermissionAttachment added = null;
        try {
            for (String permission : permissions) {
                if (!holder.hasPermission(permission)) {
                    if (added == null) {
                        added = holder.addAttachment(plugin);
                    }
                    added.setPermission(permission, true);
                }
            }
            task.run();
        } finally {
            if (added != null) {
                added.remove();
            }
        }
    }
}
