package me.general_breddok.blockdisplaycreator.custom.block;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The names custom blocks had before their files were renamed, kept in {@code former-names.yml}, one line each:
 * <pre>
 * 1_Capybara: creature_capybara
 * </pre>
 * A custom block is known by the name of its file: it is written on the blocks placed, on the items players keep, in the commands and the
 * settings of other plugins. Whatever still says a former name is read as the name the file has now, so a file can be renamed at any time
 * and nothing is lost.
 * <p>
 * An item keeps for good the first name its file had ({@link #given}), those given today too: they stack with the ones players have had for
 * months, and the shops, the auctions and the menus that recognise an item by what is written on it see no difference.
 * <p>
 * Read at start before anything else is, then at each reload. Any thread may ask.
 */
public final class FormerNames {

    public static final String FILE = "former-names.yml";

    private static final String HEADER = """
            # The names the custom blocks had before their files were renamed: "former name: name of the file now".
            # Blocks already placed, items kept in chests, commands and settings of other plugins that still say a former name go on
            # working. The first line of a file is also the name written on its items, those given today too: they stack with the
            # ones players have had for months. So leave the lines and their order as they are.
            # /bdc custom-block rename <name> <new name> renames a file and adds its line. Read again at /bdc reload.
            """;

    /**
     * What the file says, once read. Replaced as a whole.
     *
     * @param now   each former name with the name of today, never through a third one
     * @param given for the name of today of each file that was renamed, the name its items keep
     */
    record Names(Map<String, String> now, Map<String, String> given) {

        static final Names NONE = new Names(Map.of(), Map.of());
    }

    private static volatile Names names = Names.NONE;

    private FormerNames() {
    }

    /**
     * The name a custom block has now, by any name it had; another name is given back as it is.
     */
    @Nullable
    public static String now(@Nullable String name) {
        return name == null ? null : names.now().getOrDefault(name, name);
    }

    /**
     * Whether a name is one a custom block no longer has.
     */
    public static boolean isFormer(@Nullable String name) {
        return name != null && names.now().containsKey(name);
    }

    /**
     * The name written on the items of a custom block: the first one its file had.
     */
    @NotNull
    public static String given(@NotNull String name) {
        String now = now(name);
        return names.given().getOrDefault(now, now);
    }

    /**
     * Every former name, with the name of today.
     */
    @NotNull
    public static Map<String, String> all() {
        return names.now();
    }

    // ---------- The file ----------

    /**
     * The lines of the file of a folder, in their order: each former name with what its line says. No file is no former name.
     *
     * @return null when it could not be read, which is told: the former names in use stay
     */
    @Nullable
    static Map<String, String> read(@NotNull Path folder, @NotNull List<String> problems) {
        Path file = folder.resolve(FILE);
        if (Files.notExists(file)) {
            return Map.of();
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().pathSeparator('\0');
        try {
            yaml.loadFromString(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            problems.add(FILE + " cannot be read, the former names stay as they were: " + e.getMessage());
            return null;
        }
        Map<String, String> lines = new LinkedHashMap<>();
        for (String former : yaml.getKeys(false)) {
            Object now = yaml.get(former);
            if (now == null || yaml.isConfigurationSection(former) || String.valueOf(now).isBlank()) {
                problems.add(FILE + ", " + former + ": the name its file has now is missing");
                continue;
            }
            lines.put(former, String.valueOf(now).trim());
        }
        return lines;
    }

    /**
     * Puts the former names of a folder in use before the files of the custom blocks are read: chunks may load meanwhile. What is wrong in
     * the file is told with those files.
     */
    public static void start(@NotNull Path folder) {
        Map<String, String> lines = read(folder, new ArrayList<>());
        use(lines == null ? Names.NONE : resolved(lines, null, new ArrayList<>()));
    }

    /**
     * Puts in use former names already {@link #resolved}.
     */
    static void use(@NotNull Names resolved) {
        names = resolved;
    }

    /**
     * What is in use.
     */
    @NotNull
    static Names inUse() {
        return names;
    }

    /**
     * Follows each former name to the last name of its chain (a file renamed twice), without those that cannot be used.
     *
     * @param files the names of the custom blocks there are, null when they are not read yet: a former name that is one of them again is
     *              that one's, and a line whose block is gone is told
     */
    @NotNull
    static Names resolved(@NotNull Map<String, String> lines, @Nullable Collection<String> files, @NotNull List<String> problems) {
        Set<String> known = files == null ? null : new HashSet<>(files);
        Map<String, String> resolved = new LinkedHashMap<>();
        Map<String, String> given = new LinkedHashMap<>();
        lines.forEach((former, line) -> {
            if (former.equals(line)) {
                // a file that took back the name its items keep
                given.putIfAbsent(former, former);
                return;
            }
            if (known != null && known.contains(former)) {
                problems.add(FILE + ", " + former + " is again the name of a file: its line is not used");
                return;
            }
            Set<String> seen = new HashSet<>();
            seen.add(former);
            String now = line;
            while (lines.containsKey(now) && (known == null || !known.contains(now)) && seen.add(now)) {
                now = lines.get(now);
            }
            if (now.equals(former) || !now.equals(line) && lines.containsKey(now) && !lines.get(now).equals(now) && (known == null || !known.contains(now))) {
                problems.add(FILE + ", " + former + " leads back to itself: its line is not used");
                return;
            }
            if (known != null && !known.contains(now)) {
                problems.add(FILE + ", " + former + ": no file is named " + now);
            }
            resolved.put(former, now);
            given.putIfAbsent(now, former);
        });
        return new Names(Map.copyOf(resolved), Map.copyOf(given));
    }

    /**
     * Writes one more former name in the file, whose other lines are kept.
     */
    static void add(@NotNull Path folder, @NotNull String former, @NotNull String now) throws IOException {
        Path file = folder.resolve(FILE);
        List<String> written = Files.exists(file) ? new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8)) : new ArrayList<>(HEADER.strip().lines().toList());
        Map<String, String> before = read(folder, new ArrayList<>());
        String items = before == null ? former : resolved(before, null, new ArrayList<>()).given().getOrDefault(former, former);
        // the name it takes is that of a file again
        written.removeIf(line -> isLineOf(line, now));
        if (items.equals(now)) {
            // before the others: the first line of a file says what its items keep
            int first = 0;
            while (first < written.size() && (written.get(first).isBlank() || written.get(first).startsWith("#"))) {
                first++;
            }
            written.add(first, now + ": " + now);
        }
        String line = former + ": " + now;
        int own = 0;
        while (own < written.size() && !isLineOf(written.get(own), former)) {
            own++;
        }
        if (own < written.size()) {
            // a file that had taken back the name its items keep: its line stays where it is, one name never has two
            written.set(own, line);
        } else {
            written.add(line);
        }
        Path next = folder.resolve(FILE + ".tmp");
        Files.write(next, written, StandardCharsets.UTF_8);
        Files.move(next, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * Whether a line of the file is the one of a name, quoted or not.
     */
    private static boolean isLineOf(String line, String name) {
        String start = line.startsWith("'") || line.startsWith("\"") ? line.substring(1) : line;
        return start.startsWith(name) && start.substring(name.length()).matches("['\"]?\\s*:.*");
    }
}
