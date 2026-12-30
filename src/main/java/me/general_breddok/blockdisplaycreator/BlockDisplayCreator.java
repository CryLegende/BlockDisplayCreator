package me.general_breddok.blockdisplaycreator;

import dev.jorel.commandapi.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.experimental.FieldDefaults;
import me.general_breddok.blockdisplaycreator.command.BlockDisplayCreatorSpigotCommand;
import me.general_breddok.blockdisplaycreator.command.CustomBlockGiveSpigotCommand;
import me.general_breddok.blockdisplaycreator.command.capi.BlockDisplayCreatorCAPICommand;
import me.general_breddok.blockdisplaycreator.command.capi.CustomBlockGiveCAPICommand;
import me.general_breddok.blockdisplaycreator.common.BDCDependentPluginsManager;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockConfigStorage;
import me.general_breddok.blockdisplaycreator.custom.block.BDCCustomBlockService;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockService;
import me.general_breddok.blockdisplaycreator.data.manager.PersistentDataTypeManager;
import me.general_breddok.blockdisplaycreator.data.manager.PersistentDataTypes;
import me.general_breddok.blockdisplaycreator.data.manager.TypeTokens;
import me.general_breddok.blockdisplaycreator.data.persistent.PersistentData;
import me.general_breddok.blockdisplaycreator.data.yaml.SettingsCheck;
import me.general_breddok.blockdisplaycreator.data.yaml.SettingsData;
import me.general_breddok.blockdisplaycreator.data.yaml.YamlConfigFile;
import me.general_breddok.blockdisplaycreator.data.yaml.YamlData;
import me.general_breddok.blockdisplaycreator.file.config.value.BooleanConfigValue;
import me.general_breddok.blockdisplaycreator.file.config.value.LongConfigValue;
import me.general_breddok.blockdisplaycreator.file.config.value.StringMessagesValue;
import me.general_breddok.blockdisplaycreator.file.exception.InvalidFileFormatException;
import me.general_breddok.blockdisplaycreator.listener.block.BlockBreakListener;
import me.general_breddok.blockdisplaycreator.listener.block.BlockDamageListener;
import me.general_breddok.blockdisplaycreator.listener.block.BlockExplodeListener;
import me.general_breddok.blockdisplaycreator.listener.block.BlockPlaceListener;
import me.general_breddok.blockdisplaycreator.listener.block.piston.BlockPistonExtendListener;
import me.general_breddok.blockdisplaycreator.listener.block.piston.BlockPistonRetractListener;
import me.general_breddok.blockdisplaycreator.listener.entity.EntityDamageByEntityListener;
import me.general_breddok.blockdisplaycreator.listener.entity.EntityExplodeListener;
import me.general_breddok.blockdisplaycreator.listener.player.ItemRefreshListener;
import me.general_breddok.blockdisplaycreator.listener.player.PlayerInteractEntityListener;
import me.general_breddok.blockdisplaycreator.listener.player.PlayerInteractListener;
import me.general_breddok.blockdisplaycreator.listener.skyblock.superior.SuperiorSkyblockChunkResetListener;
import me.general_breddok.blockdisplaycreator.listener.skyblock.superior.SuperiorSkyblockPluginInitializeListener;
import me.general_breddok.blockdisplaycreator.metrics.BlockDisplayCreatorMetrics;
import me.general_breddok.blockdisplaycreator.metrics.PluginMetrics;
import me.general_breddok.blockdisplaycreator.render.DisplayRenderer;
import me.general_breddok.blockdisplaycreator.render.ReducedEffects;
import me.general_breddok.blockdisplaycreator.service.CustomBlockServiceManager;
import me.general_breddok.blockdisplaycreator.service.ServiceManager;
import me.general_breddok.blockdisplaycreator.sound.SimplePlayableSound;
import me.general_breddok.blockdisplaycreator.util.ChatUtil;
import me.general_breddok.blockdisplaycreator.util.Costs;
import me.general_breddok.blockdisplaycreator.util.Rehearsal;
import me.general_breddok.blockdisplaycreator.version.VersionManager;
import me.general_breddok.blockdisplaycreator.listener.world.DisplayRepairListener;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.configuration.serialization.ConfigurationSerialization;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Main entry point of the BlockDisplayCreator plugin.
 */
@Getter
@FieldDefaults(level = AccessLevel.PRIVATE)
public final class BlockDisplayCreator extends JavaPlugin {
    /**
     * Singleton instance of the plugin.
     */
    @Getter
    private static BlockDisplayCreator instance;

    /**
     * Handles integration with external plugins and libraries.
     */
    BDCDependentPluginsManager dependentPluginsManager;

    /**
     * Manages registered custom block services.
     */
    ServiceManager<String, CustomBlockService> servicesManager;
    /**
     * Provides operations with custom blocks.
     */
    CustomBlockService customBlockService;
    /**
     * The custom blocks read from the files of custom-blocks/.
     */
    BDCCustomBlockConfigStorage customBlockStorage;

    /**
     * Main configuration file (config.yml).
     */
    YamlConfigFile yamlConfiguration;
    /**
     * Messages configuration file (messages.yml).
     */
    YamlConfigFile messagesFile;
    /**
     * The options of config.yml and the messages that were read well, by path: one written as something else keeps its
     * last good value.
     */
    final Map<String, Object> lastGoodOptions = new ConcurrentHashMap<>();
    final Map<String, Object> lastGoodMessages = new ConcurrentHashMap<>();

    /**
     * Root command (/bdc or /blockdisplaycreator).
     */
    BlockDisplayCreatorCAPICommand bdcCommand;
    /**
     * Simplified specialized command for giving custom blocks (/cb or /custom-block).
     */
    CustomBlockGiveCAPICommand cbGiveCommand;

    /**
     * Detects and validates the running Minecraft server version.
     */
    VersionManager versionManager;
    DisplayRepairListener displayRepairListener;
    /**
     * Shows the display entities of custom blocks through packets. Null on a server it does not support.
     */
    DisplayRenderer displayRenderer;
    /**
     * The players who asked for fewer effects (/bdc effects).
     */
    ReducedEffects reducedEffects;
    /**
     * The decorations of each island and their limit (island-decoration-limit in config.yml).
     */
    me.general_breddok.blockdisplaycreator.island.IslandDecorations islandDecorations;
    /**
     * Indicates if CommandAPI is supported on the current server version.
     */
    boolean capi = false;

    /**
     * Collects anonymous plugin usage statistics.
     */
    PluginMetrics pluginMetrics;


    /**
     * Invoked during the plugin load phase, before the server has fully started.
     * <p>
     * Responsibilities:
     * <ul>
     *   <li>Initializes the {@link BDCDependentPluginsManager} for handling
     *       integrations with external plugins and libraries.</li>
     *   <li>Sets up {@link VersionManager} and determines whether CommandAPI
     *       can be used based on the server version.</li>
     *   <li>Prepares CommandAPI if supported, otherwise logs a fallback
     *       to legacy command handling.</li>
     *   <li>Registers WorldGuard flags.</li>
     * </ul>
     * </p>
     */
    @Override
    public void onLoad() {
        this.dependentPluginsManager = new BDCDependentPluginsManager(this);

        this.versionManager = new VersionManager(this.getServer());

        if (this.versionManager.isVersion1_19_4() || this.versionManager.isVersionLater1_21_8()) {
            ChatUtil.log("&6[BlockDisplayCreator] &eCommandAPI is not supported on Minecraft 1.19.4 and 1.21.8+, using legacy commands.");
        } else {
            this.capi = true;
            CommandAPI.onLoad(new CommandAPISpigotConfig(this).setNamespace("bdc"));
        }

        this.dependentPluginsManager.registerWorldGuardFlags();
    }

    /**
     * Invoked when the plugin is enabled and ready to operate.
     * <p>
     * Responsibilities:
     * <ul>
     *   <li>Sets the static plugin instance reference.</li>
     *   <li>Initializes and registers the {@link CustomBlockService} via
     *       {@link ServiceManager}.</li>
     *   <li>Registers commands either via CommandAPI (modern versions)
     *       or via Bukkit's legacy executor (older versions).</li>
     *   <li>Registers all data adapters and event listeners.</li>
     *   <li>Loads and reloads configuration files (config.yml, messages.yml,
     *       and default custom block - barrel.yml).</li>
     *   <li>Initializes plugin metrics.</li>
     * </ul>
     * </p>
     */
    @Override
    public void onEnable() {
        instance = this;

        // before anything reads the name of a block or of an item
        me.general_breddok.blockdisplaycreator.custom.block.FormerNames.start(getDataFolder().toPath());
        this.customBlockStorage = new BDCCustomBlockConfigStorage(this);
        this.customBlockService = new BDCCustomBlockService(this.customBlockStorage);
        this.servicesManager = new CustomBlockServiceManager();
        this.servicesManager.registerService(this.customBlockService);

        if (this.capi) {
            CommandAPI.onEnable();

            CommandAPISpigot.unregister("blockdisplaycreator", true, true);
            CommandAPISpigot.unregister("bdc", true, true);
            CommandAPISpigot.unregister("cb", true, true);

            this.bdcCommand = new BlockDisplayCreatorCAPICommand(this);
            this.bdcCommand.register();

            this.cbGiveCommand = new CustomBlockGiveCAPICommand(this);
            this.cbGiveCommand.register();
        } else {
            getCommand("blockdisplaycreator").setExecutor(new BlockDisplayCreatorSpigotCommand(this, this.customBlockService));
            getCommand("cb").setExecutor(new CustomBlockGiveSpigotCommand(this.customBlockService));
        }

        registerDataAdapters();

        this.yamlConfiguration = settingsFile("config.yml");
        this.messagesFile = settingsFile("messages.yml");
        // the example of a block's file; one that cannot be read is told with the files of the blocks
        YamlConfigFile.withDefaults(getDataFolder().toPath().resolve("custom-blocks").resolve("barrel.yml"), getResource("custom-blocks/barrel.yml"), problem -> {
        });

        // before the renderer: they share the file of the chunks holding custom blocks
        this.islandDecorations = new me.general_breddok.blockdisplaycreator.island.IslandDecorations(this);
        this.reducedEffects = new ReducedEffects(this);
        this.displayRenderer = DisplayRenderer.create(this);
        Rehearsal.start(this, getFile());

        List<String> problems = new ArrayList<>();
        check(this.yamlConfiguration, this.messagesFile, problems);
        applyFiles(problems, read -> {
        });
        registerEvents();
        this.reducedEffects.start();
        getServer().getPluginManager().registerEvents(this.islandDecorations, this);
        this.islandDecorations.start();
        this.islandDecorations.registerPlaceholders();

        pluginMetrics = new BlockDisplayCreatorMetrics(this, 26735);
    }

    /**
     * Registers all plugin listeners to the Bukkit {@link PluginManager}.
     * <p>
     * Listeners cover player interactions, block placement and destruction,
     * entity damage, piston mechanics, and compatibility hooks with
     * other plugins (e.g. SuperiorSkyblock).
     * </p>
     */
    private void registerEvents() {
        PluginManager pluginManager = getServer().getPluginManager();
        pluginManager.registerEvents(new PlayerInteractListener(this.servicesManager), this);
        pluginManager.registerEvents(new EntityDamageByEntityListener(this.servicesManager), this);
        pluginManager.registerEvents(new BlockPlaceListener(), this);
        pluginManager.registerEvents(new PlayerInteractEntityListener(this.servicesManager), this);
        pluginManager.registerEvents(new BlockBreakListener(this.servicesManager), this);
        pluginManager.registerEvents(new BlockDamageListener(this.servicesManager), this);
        pluginManager.registerEvents(me.general_breddok.blockdisplaycreator.custom.block.BreakHits.listener(), this);
        pluginManager.registerEvents(new BlockExplodeListener(), this);
        pluginManager.registerEvents(new EntityExplodeListener(), this);
        pluginManager.registerEvents(new BlockPistonExtendListener(), this);
        pluginManager.registerEvents(new BlockPistonRetractListener(), this);
        pluginManager.registerEvents(new ItemRefreshListener(), this);
        if (this.dependentPluginsManager.isSuperiorSkyblockAvailable()) {
            pluginManager.registerEvents(new SuperiorSkyblockPluginInitializeListener(), this);
            if (this.dependentPluginsManager.getSuperiorSkyblock().isEnabled()) {
                this.dependentPluginsManager.registerSkyblockFlags();
            }
            if (this.displayRenderer != null) {
                pluginManager.registerEvents(new SuperiorSkyblockChunkResetListener(this.displayRenderer), this);
            }
        }
        this.dependentPluginsManager.registerPacketListener();
        this.displayRepairListener = new DisplayRepairListener(this);
        pluginManager.registerEvents(this.displayRepairListener, this);
        this.displayRepairListener.start();
        // custom blocks are read from their files off the main thread: entities loaded meanwhile are checked afterwards
        getServer().getScheduler().runTaskLater(this, this.displayRepairListener::repairLoaded, 200L);
    }

    /**
     * Registers data adapters for both Persistent Data Container (PDC)
     * and YAML-based storage.
     */
    private void registerDataAdapters() {
        ConfigurationSerialization.registerClass(SimplePlayableSound.class);

        PersistentDataTypeManager persistentStore = PersistentData.getPersistentDataTypeStore();
        persistentStore.register(TypeTokens.UUID, PersistentDataTypes.UUID);
        persistentStore.register(TypeTokens.CLASS, PersistentDataTypes.CLASS);
        persistentStore.register(TypeTokens.UUID_ARRAY, PersistentDataTypes.UUID_ARRAY);
        persistentStore.register(TypeTokens.LOCATION, PersistentDataTypes.LOCATION);
        persistentStore.register(TypeTokens.CUSTOM_BLOCK_ROTATION, PersistentDataTypes.CUSTOM_BLOCK_ROTATION);
        persistentStore.register(TypeTokens.COMMAND_ARRAY, PersistentDataTypes.COMMAND_ARRAY);


        PersistentDataTypeManager yamlStore = YamlData.getPersistentDataTypeStore();
        yamlStore.register(TypeTokens.ITEM_FLAG, PersistentDataTypes.ITEM_FLAG);
        yamlStore.register(TypeTokens.ITEM_FLAG_LIST, PersistentDataTypes.ITEM_FLAG_LIST);
        yamlStore.register(TypeTokens.PLAYABLE_SOUND, PersistentDataTypes.PLAYABLE_SOUND);
        yamlStore.register(TypeTokens.COMMAND_LIST, PersistentDataTypes.COMMAND_LIST);
        yamlStore.register(TypeTokens.ENCHANT_MAP, PersistentDataTypes.ENCHANT);
        yamlStore.register(TypeTokens.BILLBOARD, PersistentDataTypes.BILLBOARD);
        yamlStore.register(TypeTokens.BRIGHTNESS, PersistentDataTypes.BRIGHTNESS);
        yamlStore.register(TypeTokens.MATERIAL, PersistentDataTypes.MATERIAL);
        yamlStore.register(TypeTokens.SOUND, PersistentDataTypes.SOUND);
        yamlStore.register(TypeTokens.COMMAND_SOURCE, PersistentDataTypes.COMMAND_SOURCE);
        yamlStore.register(TypeTokens.COMMAND_BUNDLE, PersistentDataTypes.COMMAND_BUNDLE);
        yamlStore.register(TypeTokens.DYE_COLOR, PersistentDataTypes.DYE_COLOR);
        yamlStore.register(TypeTokens.DIRECTED_VECTOR, PersistentDataTypes.DIRECTED_VECTOR);
        yamlStore.register(TypeTokens.CUSTOM_BLOCK_PLACEMENT_MODE, PersistentDataTypes.CUSTOM_BLOCK_PLACEMENT_MODE);
        yamlStore.register(TypeTokens.CUSTOM_BLOCK_DROP_MODE, PersistentDataTypes.CUSTOM_BLOCK_DROP_MODE);
    }

    /**
     * A settings file of the plugin's folder, created or completed from the one in the jar. One that is not valid YAML
     * is left as it is: the options of the jar serve until it is corrected.
     */
    private YamlConfigFile settingsFile(String name) {
        return YamlConfigFile.withDefaults(getDataFolder().toPath().resolve(name), getResource(name), problem -> getLogger().severe(name + ", " + problem
                + ". The file is left as it is and the default options are used: correct it, then run /bdc reload"));
    }

    /**
     * Reloads all configuration files used by the plugin.
     * <p>
     * This includes the primary {@code config.yml}, the
     * {@code messages.yml}, and all custom block configurations.
     * It also re-initializes configuration-dependent values in memory.
     * </p>
     *
     * @see #reload(Consumer)
     */
    @Override
    public void reloadConfig() {
        reload(problems -> {
        });
    }

    /**
     * Reads {@code config.yml}, {@code messages.yml} and every file of a custom block again, off the server thread. A file that is not
     * valid YAML changes nothing: what was read of it before is kept.
     *
     * @param onComplete run on the main thread once everything read is in use, with what is wrong in the files, one line
     *                   each (already written in the console)
     */
    public void reload(@NotNull Consumer<List<String>> onComplete) {
        YamlConfigFile options = this.yamlConfiguration;
        YamlConfigFile messages = this.messagesFile;
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            List<String> problems = new ArrayList<>();
            YamlConfigFile newOptions = readAgain(options, "config.yml", problems);
            YamlConfigFile newMessages = readAgain(messages, "messages.yml", problems);
            check(newOptions, newMessages, problems);
            if (!isEnabled()) {
                return;
            }
            getServer().getScheduler().runTask(this, () -> {
                this.yamlConfiguration = newOptions;
                this.messagesFile = newMessages;
                applyFiles(problems, onComplete);
            });
        });
    }

    /**
     * What a settings file now holds, apart from what is in use of it; what is in use when it cannot be read.
     */
    private YamlConfigFile readAgain(YamlConfigFile file, String name, List<String> problems) {
        if (!file.exists()) {
            return settingsFile(name);
        }
        try {
            return new YamlConfigFile(file.getPath(), false);
        } catch (InvalidFileFormatException | UncheckedIOException e) {
            problems.add(name + ", " + e.getMessage() + ". What was read before is kept");
        }
        return file;
    }

    /**
     * Tells what is wrong in the settings files.
     */
    private void check(YamlConfigFile written, YamlConfigFile messages, List<String> problems) {
        FileConfiguration options = provided("config.yml");
        for (String problem : SettingsCheck.problems(written, options)) {
            problems.add("config.yml, " + problem + ": its last good value, or its default, is used");
        }
        for (String problem : SettingsCheck.unknownKeys(written, options, "break-hits.kinds")) {
            problems.add("config.yml, " + problem);
        }
        for (String problem : SettingsCheck.problems(messages, provided("messages.yml"))) {
            problems.add("messages.yml, " + problem + ": its last good text, or its default, is used");
        }
        problems.forEach(getLogger()::warning);
    }

    /**
     * Puts to use what was read of config.yml and messages.yml, then reads the files of the custom blocks.
     */
    private void applyFiles(List<String> problems, Consumer<List<String>> onComplete) {
        long costs = Costs.begin();
        try {
            this.initializeConfigValues();
            this.islandDecorations.reloadSettings();
            this.reducedEffects.reloadSettings();
        } finally {
            Costs.end(Costs.Part.RELOAD, costs);
        }
        this.customBlockStorage.readAll(found -> {
            problems.addAll(found);
            filesRead(() -> onComplete.accept(problems));
        });
    }

    /**
     * The files of the custom blocks have been read: what follows from them follows.
     *
     * @param done run once every block shown is as its file says
     */
    public void filesRead(@NotNull Runnable done) {
        long costs = Costs.begin();
        try {
            this.islandDecorations.filesRead();
            if (this.displayRepairListener != null) {
                this.displayRepairListener.invalidate();
                this.displayRepairListener.nameLoadedClickBoxes(this.customBlockStorage.takeRenamed());
            }
        } finally {
            Costs.end(Costs.Part.RELOAD, costs);
        }
        if (this.displayRenderer != null) {
            this.displayRenderer.reload(done);
        } else {
            done.run();
        }
    }

    /**
     * The file of one custom block has been read again, or is gone.
     *
     * @param done run once the blocks shown from it are as it says
     */
    public void fileRead(@NotNull String asked, @NotNull Runnable done) {
        String name = me.general_breddok.blockdisplaycreator.custom.block.FormerNames.now(asked);
        long costs = Costs.begin();
        try {
            this.islandDecorations.filesRead();
            this.displayRepairListener.invalidate();
            this.displayRepairListener.nameLoadedClickBoxes(this.customBlockStorage.takeRenamed());
        } finally {
            Costs.end(Costs.Part.RELOAD, costs);
        }
        if (this.displayRenderer != null) {
            this.displayRenderer.reload(name, done);
        } else {
            done.run();
        }
    }

    /**
     * A settings file as the jar has it.
     */
    private FileConfiguration provided(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(getResource(name), StandardCharsets.UTF_8));
    }

    /**
     * Initializes static, strongly typed configuration values.
     * <p>
     * These values (boolean, long, and message strings) are exposed
     * via static fields, allowing global access to immutable
     * configuration data throughout the plugin. An option written as
     * something else than its kind keeps the value it had.
     * </p>
     */
    public void initializeConfigValues() {
        new BooleanConfigValue().initialize(new SettingsData<>(this.getYamlConfiguration(), TypeTokens.BOOLEAN, this.lastGoodOptions));
        new LongConfigValue().initialize(new SettingsData<>(this.getYamlConfiguration(), TypeTokens.LONG, this.lastGoodOptions));
        new StringMessagesValue().initialize(new SettingsData<>(this.getMessagesFile(), TypeTokens.STRING, this.lastGoodMessages));
    }

    /**
     * Called when the plugin is disabled.
     * <p>
     * Performs clean shutdown operations, such as disabling
     * CommandAPI (if active) and removing the packet listener.
     * </p>
     */
    @Override
    public void onDisable() {
        // each one on its own: what fails does not keep the next ones from being saved or taken away
        stop("CommandAPI", () -> {
            if (this.capi) {
                CommandAPI.onDisable();
            }
        });
        stop("the packet display", () -> {
            if (this.displayRenderer != null) {
                this.displayRenderer.shutdown();
            } else if (this.islandDecorations != null && this.islandDecorations.isDirty()) {
                this.islandDecorations.saveNow(Map.of());
            }
        });
        stop("the placeholders", () -> {
            if (this.islandDecorations != null) {
                this.islandDecorations.unregisterPlaceholders();
            }
        });
        stop("the packet listener", () -> {
            if (this.dependentPluginsManager != null) {
                this.dependentPluginsManager.unregisterPacketListener();
            }
        });
        stop("the metrics", () -> {
            if (this.pluginMetrics != null) {
                this.pluginMetrics.getMetrics().shutdown();
            }
        });
    }

    private void stop(String what, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | LinkageError e) {
            getLogger().log(Level.WARNING, "Could not stop " + what, e);
        }
    }
}
