package me.general_breddok.blockdisplaycreator.data.yaml;

import lombok.experimental.UtilityClass;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

@UtilityClass
public class Booleans {

    /**
     * Yes or no as a file may write it: true and false, yes and no, on and off, between quotes or not, and the French
     * oui and non, which YAML takes for texts.
     *
     * @return null when it is neither
     */
    @Nullable
    public Boolean of(@Nullable Object value) {
        if (value instanceof Boolean written) {
            return written;
        }
        if (!(value instanceof String text)) {
            return null;
        }
        return switch (text.trim().toLowerCase(Locale.ROOT)) {
            case "true", "yes", "on", "oui" -> true;
            case "false", "no", "off", "non" -> false;
            default -> null;
        };
    }

    /**
     * The same, or a default when nothing is written or it is neither.
     */
    public boolean of(@Nullable Object value, boolean fallback) {
        Boolean read = of(value);
        return read == null ? fallback : read;
    }
}
