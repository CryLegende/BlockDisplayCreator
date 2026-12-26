package me.general_breddok.blockdisplaycreator.custom.block;

import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockConfigurationFile;
import me.general_breddok.blockdisplaycreator.util.ChatUtil;
import org.bukkit.ChatColor;
import org.bukkit.entity.Interaction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The name a custom block shows while a player aims at it: {@code hover-name} at the root of its file, legacy colour
 * codes ({@code &6}, {@code &x&A&B&C&D&E&F}, {@code #ABCDEF}) allowed. It is the custom name, never shown for good, of the
 * click boxes of the block: the game draws the custom name of the entity under the crosshair above it, as it does for
 * a named mob, and nothing is sent or computed by the server for it. A file without the key (or with an empty one)
 * has no hover name, and a block without a click box (no width nor height) has nothing to aim at.
 * <p>
 * The names are read with the files (see {@link BDCCustomBlockConfigStorage#getHoverName}).
 */
public final class HoverNames {

    /**
     * The key of a block file.
     */
    public static final String KEY = "hover-name";

    private HoverNames() {
    }

    /**
     * The hover name of a block with its colours applied, null when its file has none.
     */
    @Nullable
    public static String of(@Nullable String blockName) {
        BlockDisplayCreator plugin = BlockDisplayCreator.getInstance();
        return blockName == null || plugin == null ? null : plugin.getCustomBlockStorage().getHoverName(blockName);
    }

    /**
     * The hover name a file gives its blocks, its colours applied, null for none.
     */
    @Nullable
    static String read(@NotNull CustomBlockConfigurationFile file) {
        if (!(file.get(KEY) instanceof String text) || text.isBlank()) {
            return null;
        }
        String colored = ChatUtil.color(text.strip());
        return ChatColor.stripColor(colored).isBlank() ? null : colored;
    }

    /**
     * Gives a click box of a block the hover name of its file, takes the one it has when the file no longer has any.
     *
     * @return true if the name of the entity changed
     */
    public static boolean apply(@NotNull Interaction box, @Nullable String blockName) {
        String wanted = of(blockName);
        String current = box.getCustomName();
        if (wanted == null ? current == null : wanted.equals(current)) {
            return false;
        }
        box.setCustomName(wanted);
        return true;
    }

    /**
     * Same for an interaction found in the world: it counts only when it is a click box of a custom block.
     */
    public static boolean applyToClickBox(@NotNull Interaction box) {
        String blockName = CustomBlockKey.holder(box).getName();
        return blockName != null && box.getPersistentDataContainer().has(CustomBlockKey.INTERACTION_IDENTIFIER, org.bukkit.persistence.PersistentDataType.STRING)
                && apply(box, blockName);
    }
}
