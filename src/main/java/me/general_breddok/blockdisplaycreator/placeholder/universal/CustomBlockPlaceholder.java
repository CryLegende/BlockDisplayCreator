package me.general_breddok.blockdisplaycreator.placeholder.universal;

import me.general_breddok.blockdisplaycreator.custom.block.CustomBlock;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockRotation;
import me.general_breddok.blockdisplaycreator.entity.display.TranslationVectorAdjustable;
import me.general_breddok.blockdisplaycreator.rotation.snapper.YawSnapper;
import org.bukkit.Location;
import org.bukkit.block.BlockFace;

public record CustomBlockPlaceholder(CustomBlock context) implements UniversalPlaceholder<CustomBlock> {
    @Override
    public String apply(String template) {
        if (this.context == null) {
            return template;
        }

        if (template.isEmpty()) {
            return template;
        }

        Location location = context.getLocation();

        // {x} {y} {z} {world}: the block the custom block was placed in (whole numbers), not where a gizmo moved its model
        String result = template
                .replace("{x}", String.valueOf(location.getBlockX()))
                .replace("{y}", String.valueOf(location.getBlockY()))
                .replace("{z}", String.valueOf(location.getBlockZ()));
        if (location.getWorld() != null) {
            result = result.replace("{world}", location.getWorld().getName());
        }

        // %customblock_x% %customblock_y% %customblock_z%: where the block stands (the middle of its floor);
        // %customblock_yaw%: the way it faces, in degrees, as its model is drawn
        if (result.contains("%customblock_yaw%")) {
            result = result.replace("%customblock_yaw%", String.valueOf(yaw(this.context)));
        }
        return result
                .replace("%customblock_x%", String.valueOf(location.getX()))
                .replace("%customblock_y%", String.valueOf(location.getY()))
                .replace("%customblock_z%", String.valueOf(location.getZ()))
                .replace("%customblock_name%", context.getName());
    }

    /**
     * The yaw the model of a placed block is drawn with (not counting a gizmo turn), as the display entities get it: its
     * direction snapped to the sides of its file on a floor or a ceiling, the face it hangs on against a wall, plus the
     * rotation of the summon command of its file.
     */
    public static float yaw(CustomBlock block) {
        CustomBlockRotation rotation = block.getRotation();
        if (rotation == null) {
            return 0;
        }
        BlockFace face = rotation.getAttachedFace();
        float yaw = switch (face == null ? BlockFace.UP : face) {
            case WEST -> 90;
            case NORTH -> 180;
            case EAST -> 270;
            case SOUTH -> 0;
            default -> new YawSnapper(Math.max(1, block.getSidesCount())).getClosestAngle(rotation.getDirection());
        };
        if (block.getDisplaySummoner() instanceof TranslationVectorAdjustable adjustable && adjustable.getTranslation() != null) {
            yaw += adjustable.getTranslation().getYaw();
        }
        return Location.normalizeYaw(yaw);
    }
}
