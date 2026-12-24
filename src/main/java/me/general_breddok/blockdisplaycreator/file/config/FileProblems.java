package me.general_breddok.blockdisplaycreator.file.config;

import lombok.experimental.UtilityClass;
import me.general_breddok.blockdisplaycreator.data.exception.ConfigurationDataTypeMismatchException;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/**
 * What is wrong in a file, in words for the person who wrote it.
 */
@UtilityClass
public class FileProblems {

    /**
     * "display.glowing: "perhaps" is not true or false"
     */
    @NotNull
    public String of(@NotNull ConfigurationDataTypeMismatchException error) {
        return wrongKind(error.getDataKey(), error.getReceivedValue(), kind(error.getExpectedType()));
    }

    @NotNull
    public String wrongKind(@NotNull String key, @NotNull Object value, @NotNull String expected) {
        return key + ": " + written(value) + " is not " + expected;
    }

    /**
     * What a value has to be, for the class it is read as.
     */
    @NotNull
    public String kind(@NotNull Class<?> type) {
        if (type == Boolean.class) {
            return "true or false";
        }
        if (Number.class.isAssignableFrom(type)) {
            return "a number";
        }
        if (type == String.class) {
            return "a text";
        }
        if (List.class.isAssignableFrom(type)) {
            return "a list";
        }
        if (ConfigurationSection.class.isAssignableFrom(type) || Map.class.isAssignableFrom(type)) {
            return "a section, with its own keys under it";
        }
        return "a " + type.getSimpleName();
    }

    private String written(Object value) {
        if (value instanceof ConfigurationSection) {
            return "a section";
        }
        if (value instanceof List<?>) {
            return "a list";
        }
        String text = String.valueOf(value);
        return '"' + (text.length() > 40 ? text.substring(0, 40) + "..." : text) + '"';
    }
}
