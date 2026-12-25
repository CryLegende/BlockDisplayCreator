package me.general_breddok.blockdisplaycreator.render;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/**
 * The common base of head textures, kept by SHSkins for every plugin of the server: a picture is in memory once, however many
 * parts of however many models wear it, and clients are sent the address of the picture alone. The heads exported by model
 * sites also carry a date, a player and an account: up to three times the bytes, for the same picture.
 * <p>
 * Without SHSkins a head is shown as its file gives it.
 */
final class SharedHeads {

    /**
     * @param share {@code SHSkinsAPI.shareTexture(ItemStack)}, null when this version of SHSkins has none
     */
    private record Base(Plugin skins, Method share) {
    }

    private static volatile Base base;

    private SharedHeads() {
    }

    /**
     * Gives the head an entity shows the shared profile of its picture; anything else it shows is left as it is.
     */
    static void share(ItemDisplay display) {
        ItemStack stack = display.getItemStack();
        if (stack == null || stack.getType() != Material.PLAYER_HEAD) {
            return;
        }
        Method share = method();
        if (share == null) {
            return;
        }
        try {
            if (Boolean.TRUE.equals(share.invoke(null, stack))) {
                display.setItemStack(stack);
            }
        } catch (ReflectiveOperationException e) {
            // the head is shown as its file gives it
        }
    }

    private static Method method() {
        Plugin skins = Bukkit.getPluginManager().getPlugin("SHSkins");
        if (skins == null || !skins.isEnabled()) {
            return null;
        }
        Base known = base;
        if (known == null || known.skins() != skins) {
            Method share = null;
            try {
                share = Class.forName("org.Cry_Legende.sHSkins.api.SHSkinsAPI", true, skins.getClass().getClassLoader())
                        .getMethod("shareTexture", ItemStack.class);
            } catch (ReflectiveOperationException | LinkageError e) {
                // a version of SHSkins without the common base
            }
            known = new Base(skins, share);
            base = known;
        }
        return known.share();
    }
}
