package me.general_breddok.blockdisplaycreator.data.yaml;

import com.google.common.reflect.TypeToken;
import me.general_breddok.blockdisplaycreator.data.exception.ConfigurationDataTypeMismatchException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * The options of a settings file that are of one kind. One written as something else (see {@link SettingsCheck}, which
 * tells it) keeps the value it had, or its default when it never had a good one.
 */
public class SettingsData<C> extends YamlData<C> {
    private final Map<String, Object> lastGood;

    /**
     * @param lastGood the good values met so far by path, kept from one reading of the file to the next
     */
    public SettingsData(@NotNull YamlConfigFile configuration, @NotNull TypeToken<C> type, @NotNull Map<String, Object> lastGood) {
        super(configuration, type);
        this.lastGood = lastGood;
    }

    @Override
    @Nullable
    @SuppressWarnings("unchecked")
    public C get(@NotNull String path, @Nullable C def) {
        C value;
        try {
            value = get(path);
        } catch (ConfigurationDataTypeMismatchException e) {
            return (C) this.lastGood.getOrDefault(path, def);
        }
        if (value == null) {
            return def;
        }
        this.lastGood.put(path, value);
        return value;
    }
}
