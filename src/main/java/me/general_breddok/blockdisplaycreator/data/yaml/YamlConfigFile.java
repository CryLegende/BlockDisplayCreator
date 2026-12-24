package me.general_breddok.blockdisplaycreator.data.yaml;

import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.data.locator.ConfigLocator;
import me.general_breddok.blockdisplaycreator.file.CachedFile;
import me.general_breddok.blockdisplaycreator.file.exception.InvalidFileFormatException;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Represents a YAML configuration file that extends the functionality of a cached file
 * and implements the {@link ConfigurationSection} interface.
 * <p>
 * This class provides methods to load, save, and manipulate YAML configuration data.
 * </p>
 */
@FieldDefaults(level = AccessLevel.PRIVATE)
public class YamlConfigFile extends CachedFile implements ConfigurationSection {
    FileConfiguration config;
    File configFile;
    /**
     * What the file held when it was last read, null once it was changed from the code.
     */
    String fingerprint;

    /**
     * A file standing in for the one of a path that could not be read: the file itself is left as it is.
     */
    private YamlConfigFile(@NotNull Path path, @NotNull FileConfiguration standIn) {
        super(path);
        this.configFile = path.toFile();
        this.config = standIn;
    }

    /**
     * The settings file of a path, created or completed with what the defaults have and it lacks: the missing keys, and
     * the comments of the keys. It is written again only when something of it changes.
     * <p>
     * A file that is not valid YAML is left as it is on the disk, and the defaults alone are used until it is corrected
     * and read again.
     *
     * @param path     the path of the file
     * @param defaults the content it is completed with
     * @param problem  told why the file could not be read
     */
    @NotNull
    public static YamlConfigFile withDefaults(@NotNull Path path, @NotNull InputStream defaults, @NotNull Consumer<String> problem) {
        FileConfiguration provided;
        try (InputStreamReader reader = new InputStreamReader(defaults, StandardCharsets.UTF_8)) {
            provided = YamlConfiguration.loadConfiguration(reader);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the default content of " + path, e);
        }
        YamlConfigFile file;
        try {
            file = new YamlConfigFile(path, true);
        } catch (InvalidFileFormatException | UncheckedIOException e) {
            problem.accept(e.getMessage());
            return new YamlConfigFile(path, provided);
        }
        if (updateConfig(file.config, provided)) {
            file.save();
        }
        return file;
    }

    /**
     * Constructs a YamlConfigFile object and loads the configuration from the specified path.
     * <p>
     * If the file does not exist, it will be created if createNewFile is true.
     *
     * @param path
     * @param createNewFile whether to create a new file if it does not exist
     * @throws InvalidFileFormatException
     */
    public YamlConfigFile(@NotNull Path path, boolean createNewFile) throws InvalidFileFormatException {
        super(path, createNewFile);
    }


    /**
     * Constructs a YamlConfigFile object and loads the configuration from the specified path.
     * <p>
     * If the file does not exist, it will be created.
     *
     * @param path
     * @throws InvalidFileFormatException
     */
    public YamlConfigFile(@NotNull Path path) throws InvalidFileFormatException {
        this(path, true);
    }

    /**
     * Check if the file is in YAML format based on its extension.
     *
     * @param file the file to check
     * @return true if the file has a .yml or .yaml extension, false otherwise
     */
    private static boolean isYamlFormat(@NotNull File file) {
        return file.getName().endsWith(".yml") || file.getName().endsWith(".yaml");
    }

    /**
     * Update the current configuration with values and comments from the default configuration.
     * This method adds any missing keys from the defaults to the current configuration
     * and updates comments and inline comments for existing keys.
     *
     * @param current  the current configuration to be updated
     * @param defaults the default configuration to copy values and comments from
     * @return whether anything of the current configuration changed
     */
    public static boolean updateConfig(FileConfiguration current, FileConfiguration defaults) {
        boolean changed = false;
        for (String key : defaults.getKeys(true)) {
            if (!current.contains(key)) {
                if (defaults.isConfigurationSection(key)) {
                    current.createSection(key);
                } else {
                    current.set(key, defaults.get(key));
                }
                changed = true;
            }
            List<String> comments = defaults.getComments(key);
            if (!comments.isEmpty() && !comments.equals(current.getComments(key))) {
                current.setComments(key, comments);
                changed = true;
            }
            List<String> inlineComments = defaults.getInlineComments(key);
            if (!inlineComments.isEmpty() && !inlineComments.equals(current.getInlineComments(key))) {
                current.setInlineComments(key, inlineComments);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void set(@NotNull String path, @Nullable Object value) {
        this.fingerprint = null;
        if (value == null) {
            config.set(path, null);
        } else if (value instanceof Map<?, ?> map) {
            map.forEach((key, val) -> config.set(path + key, val));
        } else {
            config.set(path, value);
        }
    }

    /**
     * Reads the content of a YAML file.
     *
     * @throws InvalidFileFormatException when it is not valid YAML, its message telling the line
     */
    @NotNull
    private static FileConfiguration read(byte @NotNull [] content) {
        YamlConfiguration read = new YamlConfiguration();
        try {
            read.load(new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            throw new InvalidFileFormatException(problem(String.valueOf(e.getMessage())), e);
        }
        return withoutNodes(read);
    }

    @NotNull
    private static String fingerprint(byte @NotNull [] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(content));
        } catch (NoSuchAlgorithmException e) {
            // every Java has it
            throw new IllegalStateException(e);
        }
    }

    /**
     * The same text for the same content of the file, null when it was changed from the code since it was read.
     */
    @Nullable
    public String getFingerprint() {
        return this.fingerprint;
    }

    /**
     * What a YAML error says, on one line: "line 12: expected ',' or ']', but got :". The parser writes what it did not
     * expect just before the last place it names.
     */
    @NotNull
    static String problem(@NotNull String error) {
        Matcher place = PLACE.matcher(error);
        String line = null;
        int before = -1;
        while (place.find()) {
            line = place.group(1);
            before = place.start();
        }
        if (line == null) {
            return error.strip().replaceAll("\\s*\\R\\s*", " ");
        }
        String said = error.substring(0, before).strip();
        return "line " + line + ": " + said.substring(said.lastIndexOf('\n') + 1).strip();
    }

    private static final Pattern PLACE = Pattern.compile("(?m)^\\s*in '[^']*', line (\\d+), column \\d+:?");

    /**
     * A copy of a configuration just read. What reads a file keeps every node of its text for as long as it lives:
     * for the hundreds of files of the custom blocks, several times the size of what they hold.
     */
    @NotNull
    private static YamlConfiguration withoutNodes(@NotNull YamlConfiguration read) {
        YamlConfiguration copy = new YamlConfiguration();
        copy.options().setHeader(read.options().getHeader());
        copy.options().setFooter(read.options().getFooter());
        // a text stays on one line of the file when it is written, however long
        copy.options().width(Integer.MAX_VALUE);
        copy(read, copy);
        return copy;
    }

    private static void copy(@NotNull ConfigurationSection from, @NotNull ConfigurationSection to) {
        for (String key : from.getKeys(false)) {
            if (from.get(key) instanceof ConfigurationSection section) {
                copy(section, to.createSection(key));
            } else {
                to.set(key, from.get(key));
            }
            to.setComments(key, from.getComments(key));
            to.setInlineComments(key, from.getInlineComments(key));
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void save() {
        Path written = this.configFile.toPath();
        Path temporary = written.resolveSibling(this.configFile.getName() + ".tmp");
        try {
            // written aside first: the server stopping in the middle leaves the file whole
            Files.writeString(temporary, this.config.saveToString(), StandardCharsets.UTF_8);
            Files.move(temporary, written, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save " + this.configFile, e);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected void load(@NotNull Path path, boolean createNewFile) {
        File file = path.toFile();

        if (!isYamlFormat(file)) {
            throw new InvalidFileFormatException("File is not a YAML configuration file.");
        }

        if (!file.exists()) {
            if (createNewFile) {
                try {
                    Files.createDirectories(path.getParent());
                    Files.createFile(path);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            } else {
                throw new IllegalArgumentException("Configuration file does not exist: " + file.getAbsolutePath());
            }
        }

        byte[] content;
        try {
            content = Files.readAllBytes(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        }
        FileConfiguration read = read(content);
        this.configFile = file;
        this.config = read;
        this.fingerprint = fingerprint(content);
    }

    /**
     * Reads the file again. When it is not valid YAML, what was read before is kept.
     *
     * @throws InvalidFileFormatException when it is not valid YAML, its message telling the line
     */
    @Override
    public void reload() {
        reload(false);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void reload(boolean loadNew) {
        this.load(this.path, loadNew);
    }

    /**
     * Check if the configuration file exists.
     *
     * @return true if the file exists, false otherwise
     */
    public boolean exists() {
        return configFile.exists();
    }

    /**
     * Get a file name without extension.
     *
     * @return file name without extension
     */
    @NotNull
    @Override
    public String getName() {
        String fileName = configFile.getName();

        int dotIndex = fileName.lastIndexOf('.');

        return fileName.substring(0, dotIndex);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Configuration getRoot() {
        return config.getRoot();
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public ConfigurationSection getParent() {
        return config.getParent();
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Object get(@NotNull String path) {
        return config.get(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Object get(@NotNull String path, @Nullable Object def) {
        return config.get(path, def);
    }

    /**
     * Retrieves a configuration value using the specified locator.
     * If the value is not found, it returns the provided default value.
     *
     * @param locator the configuration locator
     * @param def     the default value to return if the configuration value is not found
     * @param <C>     the type of the configuration value
     * @return the configuration value, or the default value if not found
     */
    @Nullable
    public <C> C get(@NotNull ConfigLocator<C> locator, @Nullable C def) {
        YamlData<C> yamlData = new YamlData<>(this, locator.getValueTypeToken());
        return yamlData.get(locator.getPath(), def);
    }

    /**
     * Retrieves a configuration value using the specified locator.
     * If the value is not found, it returns null.
     *
     * @param locator the configuration locator
     * @param <C>     the type of the configuration value
     * @return the configuration value, or null if not found
     */
    @Nullable
    public <C> C get(@NotNull ConfigLocator<C> locator) {
        return this.get(locator, null);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public Set<String> getKeys(boolean deep) {
        return config.getKeys(deep);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public Map<String, Object> getValues(boolean deep) {
        return config.getValues(deep);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean contains(@NotNull String path) {
        return config.contains(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean contains(@NotNull String path, boolean ignoreDefault) {
        return config.contains(path, ignoreDefault);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isSet(@NotNull String path) {
        return config.isSet(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public String getCurrentPath() {
        return config.getCurrentPath();
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public ConfigurationSection createSection(@NotNull String path) {
        return config.createSection(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public ConfigurationSection createSection(@NotNull String path, @NotNull Map<?, ?> map) {
        return config.createSection(path, map);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public String getString(@NotNull String path) {
        return config.getString(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public String getString(@NotNull String path, @Nullable String def) {
        return config.getString(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isString(@NotNull String path) {
        return config.isString(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getInt(@NotNull String path) {
        return config.getInt(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int getInt(@NotNull String path, int def) {
        return config.getInt(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isInt(@NotNull String path) {
        return config.isInt(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean getBoolean(@NotNull String path) {
        return config.getBoolean(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean getBoolean(@NotNull String path, boolean def) {
        return config.getBoolean(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isBoolean(@NotNull String path) {
        return config.isBoolean(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public double getDouble(@NotNull String path) {
        return config.getDouble(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public double getDouble(@NotNull String path, double def) {
        return config.getDouble(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isDouble(@NotNull String path) {
        return config.isDouble(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long getLong(@NotNull String path) {
        return config.getLong(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public long getLong(@NotNull String path, long def) {
        return config.getLong(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isLong(@NotNull String path) {
        return config.isLong(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public List<?> getList(@NotNull String path) {
        return config.getList(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public List<?> getList(@NotNull String path, @Nullable List<?> def) {
        return config.getList(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isList(@NotNull String path) {
        return config.isList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<String> getStringList(@NotNull String path) {
        return config.getStringList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Integer> getIntegerList(@NotNull String path) {
        return config.getIntegerList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Boolean> getBooleanList(@NotNull String path) {
        return config.getBooleanList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Double> getDoubleList(@NotNull String path) {
        return config.getDoubleList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Long> getLongList(@NotNull String path) {
        return config.getLongList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Byte> getByteList(@NotNull String path) {
        return config.getByteList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Character> getCharacterList(@NotNull String path) {
        return config.getCharacterList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Short> getShortList(@NotNull String path) {
        return config.getShortList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Float> getFloatList(@NotNull String path) {
        return config.getFloatList(path);
    }

    /**
     * {@inheritDoc}
     */
    @NotNull
    @Override
    public List<Map<?, ?>> getMapList(@NotNull String path) {
        return config.getMapList(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isConfigurationSection(@NotNull String path) {
        return config.isConfigurationSection(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public ConfigurationSection getDefaultSection() {
        return config.getDefaultSection();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void addDefault(@NotNull String path, @Nullable Object value) {
        config.addDefault(path, value);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public ConfigurationSection getConfigurationSection(@NotNull String path) {
        return config.getConfigurationSection(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public <T> T getObject(@NotNull String path, @NotNull Class<T> clazz) {
        return config.getObject(path, clazz);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public <T> T getObject(@NotNull String path, @NotNull Class<T> clazz, @Nullable T def) {
        return config.getObject(path, clazz, def);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public <T extends ConfigurationSerializable> T getSerializable(@NotNull String path, @NotNull Class<T> clazz) {
        return config.getSerializable(path, clazz);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public <T extends ConfigurationSerializable> T getSerializable(@NotNull String path, @NotNull Class<T> clazz, @Nullable T def) {
        return config.getSerializable(path, clazz, def);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Vector getVector(@NotNull String path) {
        return config.getVector(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Vector getVector(@NotNull String path, @Nullable Vector def) {
        return config.getVector(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isVector(@NotNull String path) {
        return config.isVector(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public OfflinePlayer getOfflinePlayer(@NotNull String path) {
        return config.getOfflinePlayer(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public OfflinePlayer getOfflinePlayer(@NotNull String path, @Nullable OfflinePlayer def) {
        return config.getOfflinePlayer(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isOfflinePlayer(@NotNull String path) {
        return config.isOfflinePlayer(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public ItemStack getItemStack(@NotNull String path) {
        return config.getItemStack(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public ItemStack getItemStack(@NotNull String path, @Nullable ItemStack def) {
        return config.getItemStack(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isItemStack(@NotNull String path) {
        return config.isItemStack(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Color getColor(@NotNull String path) {
        return config.getColor(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Color getColor(@NotNull String path, @Nullable Color def) {
        return config.getColor(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isColor(@NotNull String path) {
        return config.isColor(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Location getLocation(@NotNull String path) {
        return config.getLocation(path);
    }

    /**
     * {@inheritDoc}
     */
    @Nullable
    @Override
    public Location getLocation(@NotNull String path, @Nullable Location def) {
        return config.getLocation(path, def);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isLocation(@NotNull String path) {
        return config.isLocation(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @NotNull
    public List<String> getComments(@NotNull String path) {
        return config.getComments(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @NotNull
    public List<String> getInlineComments(@NotNull String path) {
        return config.getInlineComments(path);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setComments(@NotNull String path, @Nullable List<String> comments) {
        config.setComments(path, comments);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void setInlineComments(@NotNull String path, @Nullable List<String> inlineComments) {
        config.setInlineComments(path, inlineComments);
    }
}
