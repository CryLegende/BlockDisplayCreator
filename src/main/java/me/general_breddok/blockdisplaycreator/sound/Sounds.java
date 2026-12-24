package me.general_breddok.blockdisplaycreator.sound;

import lombok.experimental.UtilityClass;
import org.bukkit.Sound;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The sounds of the server by the name of their constant ({@code BLOCK_WOOD_BREAK}), as the files write them. Read from
 * the constants themselves: Sound is an enum up to 1.21.2 and no longer one since, and what it kept of it (valueOf,
 * values, name) is announced as removed.
 */
@UtilityClass
public class Sounds {

    private final Map<String, Sound> BY_NAME = constants();

    private Map<String, Sound> constants() {
        Map<String, Sound> sounds = new LinkedHashMap<>();
        for (Field field : Sound.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == Sound.class) {
                try {
                    sounds.put(field.getName(), (Sound) field.get(null));
                } catch (IllegalAccessException ignored) {
                    // the fields of a public class are readable
                }
            }
        }
        return sounds;
    }

    /**
     * The sound of a name, written in capitals or not, or null when this server has none of it.
     */
    @Nullable
    public Sound byName(@NotNull String name) {
        return BY_NAME.get(name.trim().toUpperCase(Locale.ROOT));
    }

    /**
     * The name of the constant of a sound, or its key for a sound without one.
     */
    @NotNull
    public String name(@NotNull Sound sound) {
        for (Map.Entry<String, Sound> entry : BY_NAME.entrySet()) {
            if (entry.getValue().equals(sound)) {
                return entry.getKey();
            }
        }
        return sound.toString();
    }

    @NotNull
    public List<String> names() {
        return new ArrayList<>(BY_NAME.keySet());
    }
}
