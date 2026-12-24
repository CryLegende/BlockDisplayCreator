package me.general_breddok.blockdisplaycreator.file.config.loader;

import lombok.Getter;
import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;
import me.general_breddok.blockdisplaycreator.data.yaml.YamlConfigFile;
import me.general_breddok.blockdisplaycreator.file.exception.InvalidFileFormatException;
import me.general_breddok.blockdisplaycreator.util.OperationUtil;
import org.bukkit.Material;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The files of the custom blocks, one per block, in custom-blocks/ and its folders. A block has the name of its file.
 */
public class CustomBlockFileRepository implements CustomBlockRepository {
    private static final String REPOSITORY_NAME = "custom-blocks";
    private final JavaPlugin plugin;
    /**
     * The files by name of their block. Replaced as a whole, never changed: any thread reads it as it stands.
     */
    private volatile Map<String, CustomBlockConfigurationFile> files;
    /**
     * The files left out, by name of the block they would have been, and why: not valid YAML.
     */
    @Getter
    private final Map<String, String> unreadable = new LinkedHashMap<>();
    /**
     * What else is wrong among the files, one line each: two of them with the same name.
     */
    @Getter
    private final List<String> problems = new ArrayList<>();

    /**
     * Reads every file. One that cannot be read is left out, and told in {@link #getUnreadable()}.
     *
     * @throws UncheckedIOException when the folder itself cannot be read
     */
    public CustomBlockFileRepository(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
        Path repository = getPath();

        List<Path> paths;
        try {
            Files.createDirectories(repository);
            try (Stream<Path> stream = Files.walk(repository)) {
                paths = stream.filter(Files::isRegularFile).filter(CustomBlockFileRepository::isYaml).sorted().toList();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        Map<String, CustomBlockConfigurationFile> read = new LinkedHashMap<>();
        for (Path path : paths) {
            String name = name(path);
            CustomBlockConfigurationFile first = read.get(name);
            if (first != null) {
                this.problems.add(relative(path) + " is not used: " + relative(Path.of(first.getPath())) + " already has this name");
                continue;
            }
            try {
                read.put(name, new CustomBlockYamlFile(new YamlConfigFile(path)));
            } catch (InvalidFileFormatException | UncheckedIOException e) {
                this.unreadable.put(name, relative(path) + ", " + e.getMessage());
            }
        }
        this.files = read;
    }

    private static boolean isYaml(Path path) {
        String file = path.getFileName().toString();
        return file.endsWith(".yml") || file.endsWith(".yaml");
    }

    private static String name(Path path) {
        String file = path.getFileName().toString();
        return file.substring(0, file.lastIndexOf('.'));
    }

    /**
     * The path of a file as the one who edits it knows it: custom-blocks/deco/Frog.yml.
     */
    @NotNull
    public String relative(@NotNull Path path) {
        Path folder = this.plugin.getDataFolder().toPath();
        return (path.startsWith(folder) ? folder.relativize(path) : path).toString().replace('\\', '/');
    }

    @Override
    public List<CustomBlockConfigurationFile> getFiles() {
        return List.copyOf(this.files.values());
    }

    @Override
    public List<AbstractCustomBlock> getAbstractCustomBlocks() {
        return this.files.values().stream().map(CustomBlockConfigurationFile::getAbstractCustomBlock).collect(OperationUtil.toArrayList());
    }

    @Override
    @Nullable
    public CustomBlockConfigurationFile getFile(String name) {
        return this.files.get(name);
    }

    @Override
    public synchronized void addFile(CustomBlockConfigurationFile configurationFile) {
        Map<String, CustomBlockConfigurationFile> added = new LinkedHashMap<>(this.files);
        added.put(configurationFile.getName(), configurationFile);
        this.files = Collections.unmodifiableMap(added);
    }

    @Override
    public boolean hasFile(String name) {
        return this.files.containsKey(name);
    }

    @Override
    public Path getPath() {
        return this.plugin.getDataFolder().toPath().resolve(REPOSITORY_NAME);
    }

    public static CustomBlockConfigurationFile saveAbstractCustomBlock(Path folder, String name, List<String> summonCommands, Material itemMaterial, float interactionWidth, float interactionHeight) {
        if (Files.notExists(folder)) {
            try {
                Files.createDirectories(folder);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        if (Files.exists(folder.resolve(name + ".yml"))) {
            throw new IllegalArgumentException("A file with the name " + name + ".yml already exists in the folder " + folder);
        }

        YamlConfigFile file = new YamlConfigFile(folder.resolve(name + ".yml"), true);

        file.set("spawn-command", summonCommands);
        file.set("item.material", itemMaterial.toString());
        file.set("interactions.interaction1.width", interactionWidth);
        file.set("interactions.interaction1.height", interactionHeight);

        file.save();

        return new CustomBlockYamlFile(file);
    }
}
