package me.general_breddok.blockdisplaycreator.file.config.value;

import me.general_breddok.blockdisplaycreator.data.yaml.YamlData;


public final class BooleanConfigValue implements ConstantConfigValue<Boolean> {
    public static boolean BLOCKS_DESTRUCTION;
    public static boolean BLOCKS_PLACEMENT;
    public static boolean BLOCKS_INTERACTION;
    public static boolean PACKET_DISPLAY = true;
    public static boolean ANIMATION_OPTIMISATION = true;
    public static boolean ANIMATION_EASING = true;
    public static boolean ANIMATION_FRAME_DELTAS = true;
    public static boolean LOOP_DISTANCE_FREEZE = true;
    public static boolean HIDE_BEHIND_WALLS = true;
    public static boolean ITEMS_FOLLOW_FILES = true;


    @Override
    public void initialize(YamlData<Boolean> configuration) {
        BLOCKS_DESTRUCTION = configuration.get("blocks-destruction", true);
        BLOCKS_PLACEMENT = configuration.get("blocks-placement", true);
        BLOCKS_INTERACTION = configuration.get("blocks-interaction", true);
        PACKET_DISPLAY = configuration.get("packet-display", true);
        ANIMATION_OPTIMISATION = configuration.get("animation-optimisation", true);
        ANIMATION_EASING = configuration.get("animation-easing", true);
        ANIMATION_FRAME_DELTAS = configuration.get("animation-frame-deltas", true);
        LOOP_DISTANCE_FREEZE = configuration.get("loop-distance-freeze", true);
        HIDE_BEHIND_WALLS = configuration.get("hide-behind-walls", true);
        ITEMS_FOLLOW_FILES = configuration.get("items-follow-files", true);
    }
}
