package me.general_breddok.blockdisplaycreator.custom.block;

import me.general_breddok.blockdisplaycreator.data.manager.PersistentDataTypes;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * What a chunk keeps of one custom block placed in it (see {@link CustomBlockKey}), as it was when it was read.
 *
 * @param name         the name its file has now, null for data that is not a custom block's
 * @param displays     its real display entities: none for one shown through packets, null when it tells nothing of them
 * @param ownCommands  whether its display entities are those of the item it was placed with
 * @param render       where it was placed, when it is not the middle of its block
 * @param shift        how an operator moved it
 * @param settings     what an administrator set on it
 * @param hitbox       the interactions and collisions it was given, as its file described them
 * @param layout       how the click boxes of a moved block were laid out
 * @param interactions its click boxes
 * @param collisions   its collisions
 * @param hidden       whether its click boxes and collisions are hidden from the players who are not sent it
 */
public record StoredBlock(int x, int y, int z, @Nullable String name, UUID @Nullable [] displays, @Nullable CustomBlockRotation rotation, boolean ownCommands,
                          @Nullable String render, @Nullable String shift, @Nullable String settings, @Nullable String hitbox, @Nullable String layout,
                          UUID @NotNull [] interactions, UUID @NotNull [] collisions, boolean hidden) {

    private static final UUID[] NONE = {};

    @NotNull
    static StoredBlock of(int x, int y, int z, @NotNull PersistentDataContainer data) {
        return new StoredBlock(x, y, z, FormerNames.now(text(data, CustomBlockKey.NAME)), data.get(CustomBlockKey.DISPLAY_UUID, PersistentDataTypes.UUID_ARRAY),
                data.get(CustomBlockKey.BLOCK_ROTATION, PersistentDataTypes.CUSTOM_BLOCK_ROTATION), data.getKeys().contains(CustomBlockKey.DISPLAY_SPAWN_COMMAND),
                text(data, CustomBlockKey.RENDER), text(data, CustomBlockKey.SHIFT), text(data, CustomBlockKey.SETTINGS), text(data, CustomBlockKey.HITBOX),
                text(data, CustomBlockKey.HITBOX_LAYOUT), entities(data, CustomBlockKey.INTERACTION_UUID), entities(data, CustomBlockKey.COLLISION_UUID),
                data.has(CustomBlockKey.HIDDEN_HITBOX, PersistentDataType.BYTE));
    }

    /**
     * Where a block stands in its chunk by the key of its data (x4y65z12), null for another key.
     */
    static int @Nullable [] position(@NotNull String key) {
        int y = key.indexOf('y');
        int z = key.indexOf('z');
        if (key.isEmpty() || key.charAt(0) != 'x' || y < 2 || z < y + 2 || z == key.length() - 1) {
            return null;
        }
        try {
            int[] at = {Integer.parseInt(key, 1, y, 10), Integer.parseInt(key, y + 1, z, 10), Integer.parseInt(key, z + 1, key.length(), 10)};
            return at[0] < 0 || at[0] > 15 || at[2] < 0 || at[2] > 15 ? null : at;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static String text(PersistentDataContainer data, NamespacedKey key) {
        return data.get(key, PersistentDataType.STRING);
    }

    private static UUID[] entities(PersistentDataContainer data, NamespacedKey key) {
        UUID[] stored = data.get(key, PersistentDataTypes.UUID_ARRAY);
        return stored == null ? NONE : stored;
    }
}
