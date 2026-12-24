package me.general_breddok.blockdisplaycreator.data.yaml;

import lombok.experimental.UtilityClass;
import me.general_breddok.blockdisplaycreator.file.config.FileProblems;
import org.bukkit.configuration.ConfigurationSection;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

@UtilityClass
public class SettingsCheck {

    /**
     * What in a settings file is not of the kind its default is, one line each: a text where a number goes, one value
     * where keys go. Such an option keeps its default; without a word it would only seem to do nothing.
     *
     * @param written  the file
     * @param defaults the same file as the jar has it
     */
    @NotNull
    public List<String> problems(@NotNull ConfigurationSection written, @NotNull ConfigurationSection defaults) {
        List<String> problems = new ArrayList<>();
        for (String key : defaults.getKeys(true)) {
            Object expected = defaults.get(key);
            Object value = written.get(key);
            if (value == null || expected == null) {
                continue;
            }
            boolean section = value instanceof ConfigurationSection;
            if (expected instanceof ConfigurationSection) {
                if (!section) {
                    problems.add(FileProblems.wrongKind(key, value, FileProblems.kind(ConfigurationSection.class)));
                }
            } else if (section) {
                problems.add(FileProblems.wrongKind(key, value, FileProblems.kind(expected.getClass())));
            } else if (expected instanceof Boolean && Booleans.of(value) == null) {
                problems.add(FileProblems.wrongKind(key, value, FileProblems.kind(Boolean.class)));
            } else if (expected instanceof Number && !isNumber(value)) {
                problems.add(FileProblems.wrongKind(key, value, FileProblems.kind(Number.class)));
            }
        }
        return problems;
    }

    /**
     * The keys of a settings file its default does not have, one line each: an option misspelt, or written at the wrong
     * place, does nothing.
     *
     * @param open the sections whose keys are named by the one who writes the file
     */
    @NotNull
    public List<String> unknownKeys(@NotNull ConfigurationSection written, @NotNull ConfigurationSection defaults, @NotNull String... open) {
        List<String> unknown = new ArrayList<>();
        for (String key : written.getKeys(true)) {
            if (defaults.contains(key) || isUnder(key, unknown) || isUnder(key, List.of(open))) {
                continue;
            }
            unknown.add(key);
        }
        return unknown.stream().map(key -> key + ": this option does not exist").toList();
    }

    private boolean isUnder(String key, List<String> sections) {
        return sections.stream().anyMatch(section -> key.startsWith(section + "."));
    }

    private boolean isNumber(Object value) {
        if (value instanceof Number) {
            return true;
        }
        try {
            return Double.isFinite(Double.parseDouble(String.valueOf(value).trim()));
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
