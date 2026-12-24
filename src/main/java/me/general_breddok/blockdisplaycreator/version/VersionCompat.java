package me.general_breddok.blockdisplaycreator.version;

import lombok.experimental.UtilityClass;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;


@UtilityClass
public class VersionCompat {
    public Attribute getScaleAttribute() {
        VersionManager versionManager = BlockDisplayCreator.getInstance().getVersionManager();

        if (versionManager.isVersionBelow1_20_5()) {
            return null;
        } else if (versionManager.isVersionBelow1_21_3()) {
            return Attribute.valueOf("GENERIC_SCALE");
        } else {
            return Registry.ATTRIBUTE.get(NamespacedKey.minecraft("scale"));
        }
    }
}
