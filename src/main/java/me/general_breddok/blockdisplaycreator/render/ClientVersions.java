package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * What the game of a player is known to do, from the version ViaVersion says it has. Without ViaVersion everyone plays on that of
 * the server.
 */
final class ClientVersions {

    /**
     * Minecraft 1.21.5: a rotation without a glide is taken at once. Before, a client kept it for its next tick, and forgot it when
     * another came in the meantime; before 1.20.2 it glided none.
     */
    private static final int TURNS_AT_ONCE = 770;

    private static Object api;
    private static Method version;

    private ClientVersions() {
    }

    /**
     * Whether the game of a player takes a part of a wheel back to its start and on its way again in the same tick (see
     * {@link Spin}). The others are sent the wheel turned pose by pose, as an animation would.
     */
    static boolean glides(Player player) {
        int protocol = protocol(player.getUniqueId());
        return protocol <= 0 || protocol >= TURNS_AT_ONCE;
    }

    /**
     * The protocol number of the game of a player, 0 when it is not known.
     */
    private static synchronized int protocol(UUID player) {
        try {
            if (version == null) {
                Class<?> via = Class.forName("com.viaversion.viaversion.api.Via");
                api = via.getMethod("getAPI").invoke(null);
                version = Class.forName("com.viaversion.viaversion.api.ViaAPI", true, via.getClassLoader()).getMethod("getPlayerVersion", UUID.class);
            }
            return (Integer) version.invoke(api, player);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            // no ViaVersion, or none that says it
            return 0;
        }
    }
}
