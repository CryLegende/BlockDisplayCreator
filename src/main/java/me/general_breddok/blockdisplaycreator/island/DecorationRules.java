package me.general_breddok.blockdisplaycreator.island;

import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The rules of the island decoration limit that need nothing of the server: which folder a block file is in, which
 * folders are left out, and how the text of the limit is read.
 */
public final class DecorationRules {

    /**
     * What {@link #readLimit(String)} gives for a text that is not a whole number of 0 or more.
     */
    public static final int UNREADABLE = -1;
    /**
     * The folders of {@code custom-blocks/} that are not decorations, by default: the server's own decor and events.
     */
    public static final List<String> DEFAULT_EXCLUDED = List.of("admin", "import", "arene", "evenements", "jake", "blocs");

    private DecorationRules() {
    }

    /**
     * The sub-folder of {@code custom-blocks/} a block file is in, in lower case: the first folder under it, whatever
     * the folders below. Empty for a file right in {@code custom-blocks/}, or one outside it.
     */
    public static String folderOf(Path repository, Path file) {
        Path relative;
        try {
            relative = repository.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize());
        } catch (IllegalArgumentException e) {
            return "";
        }
        if (relative.getNameCount() < 2 || relative.getName(0).toString().equals("..")) {
            return "";
        }
        return relative.getName(0).toString().toLowerCase(Locale.ROOT);
    }

    /**
     * The folders written in the configuration, in lower case, without slashes around them or empty ones.
     */
    public static Set<String> folders(Collection<?> written) {
        Set<String> folders = new LinkedHashSet<>();
        if (written == null) {
            return folders;
        }
        for (Object entry : written) {
            if (entry == null) {
                continue;
            }
            for (String part : String.valueOf(entry).split(",")) {
                String folder = part.trim().replace('\\', '/');
                while (folder.startsWith("/")) {
                    folder = folder.substring(1);
                }
                while (folder.endsWith("/")) {
                    folder = folder.substring(0, folder.length() - 1);
                }
                if (!folder.isEmpty()) {
                    folders.add(folder.toLowerCase(Locale.ROOT));
                }
            }
        }
        return folders;
    }

    /**
     * Whether a block of that folder is a decoration that counts.
     */
    public static boolean counts(String folder, Set<String> excluded) {
        return folder != null && !excluded.contains(folder.toLowerCase(Locale.ROOT));
    }

    /**
     * A whole number of 0 or more (spaces around allowed), or {@link #UNREADABLE}. A number of more than nine digits is
     * {@link Integer#MAX_VALUE}.
     */
    public static int readLimit(String text) {
        if (text == null) {
            return UNREADABLE;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return UNREADABLE;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < '0' || c > '9') {
                return UNREADABLE;
            }
        }
        int start = 0;
        while (start < trimmed.length() - 1 && trimmed.charAt(start) == '0') {
            start++;
        }
        return trimmed.length() - start > 9 ? Integer.MAX_VALUE : Integer.parseInt(trimmed.substring(start));
    }

    /**
     * Whether the option leaves islands without a limit (empty).
     */
    public static boolean noLimit(String text) {
        return text == null || text.isBlank();
    }
}
