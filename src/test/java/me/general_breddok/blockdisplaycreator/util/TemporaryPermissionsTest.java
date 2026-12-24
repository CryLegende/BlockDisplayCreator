package me.general_breddok.blockdisplaycreator.util;

import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TemporaryPermissionsTest {

    private final List<PermissionAttachment> attachments = new ArrayList<>();
    private final Plugin plugin = (Plugin) Proxy.newProxyInstance(Plugin.class.getClassLoader(), new Class<?>[]{Plugin.class},
            (proxy, method, args) -> method.getName().equals("isEnabled") ? true : null);

    /**
     * Someone who holds the given permissions for good, and those of the attachments put on him.
     */
    private Permissible holder(Set<String> own) {
        return (Permissible) Proxy.newProxyInstance(Permissible.class.getClassLoader(), new Class<?>[]{Permissible.class}, (proxy, method, args) -> switch (method.getName()) {
            case "hasPermission" -> {
                Boolean last = null;
                for (PermissionAttachment attachment : this.attachments) {
                    last = attachment.getPermissions().getOrDefault((String) args[0], last);
                }
                yield last != null ? last : own.contains((String) args[0]);
            }
            case "addAttachment" -> {
                PermissionAttachment attachment = new PermissionAttachment((Plugin) args[0], (Permissible) proxy);
                this.attachments.add(attachment);
                yield attachment;
            }
            case "removeAttachment" -> {
                this.attachments.remove((PermissionAttachment) args[0]);
                yield null;
            }
            default -> null;
        });
    }

    @Test
    void whatIsMissingIsGivenForTheTaskOnly() {
        Permissible player = holder(Set.of("has.it"));
        boolean[] during = new boolean[2];
        TemporaryPermissions.with(this.plugin, player, List.of("has.it", "lacks.it"), () -> {
            during[0] = player.hasPermission("has.it");
            during[1] = player.hasPermission("lacks.it");
            assertEquals(1, this.attachments.size());
        });
        assertArrayEquals(new boolean[]{true, true}, during);
        assertTrue(this.attachments.isEmpty());
        assertTrue(player.hasPermission("has.it"));
        assertFalse(player.hasPermission("lacks.it"));
    }

    @Test
    void nothingIsAddedWhenNothingIsMissing() {
        Permissible player = holder(Set.of("has.it"));
        TemporaryPermissions.with(this.plugin, player, List.of("has.it"), () -> assertTrue(this.attachments.isEmpty()));
        TemporaryPermissions.with(this.plugin, player, List.of(), () -> assertTrue(this.attachments.isEmpty()));
    }

    @Test
    void anErrorDoesNotLeaveThePermission() {
        Permissible player = holder(Set.of());
        assertThrows(IllegalStateException.class, () -> TemporaryPermissions.with(this.plugin, player, List.of("lacks.it"), () -> {
            throw new IllegalStateException("a command failed");
        }));
        assertTrue(this.attachments.isEmpty());
        assertFalse(player.hasPermission("lacks.it"));
    }

    @Test
    void aHundredClicksLeaveNothingBehind() {
        Permissible player = holder(Set.of());
        for (int i = 0; i < 100; i++) {
            TemporaryPermissions.with(this.plugin, player, List.of("lacks.it"), () -> assertTrue(player.hasPermission("lacks.it")));
        }
        assertTrue(this.attachments.isEmpty());
    }
}
