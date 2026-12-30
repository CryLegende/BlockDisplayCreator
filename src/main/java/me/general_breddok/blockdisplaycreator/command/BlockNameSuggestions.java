package me.general_breddok.blockdisplaycreator.command;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * The names of custom blocks suggested for what is typed: those that start with it, then those that hold it anywhere, so that one who
 * knows "mill" finds "spawn_mill".
 */
public final class BlockNameSuggestions {

    private BlockNameSuggestions() {
    }

    public static void of(@Nullable String typed, @NotNull Collection<String> names, @NotNull Collection<String> result) {
        String wanted = typed == null ? "" : typed.toLowerCase(Locale.ROOT);
        List<String> within = new ArrayList<>();
        for (String name : names) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.startsWith(wanted)) {
                result.add(name);
            } else if (lower.contains(wanted)) {
                within.add(name);
            }
        }
        result.addAll(within);
    }
}
