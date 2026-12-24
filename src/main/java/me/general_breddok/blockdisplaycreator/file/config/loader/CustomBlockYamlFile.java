package me.general_breddok.blockdisplaycreator.file.config.loader;

import com.google.common.reflect.TypeToken;
import lombok.Getter;
import lombok.experimental.UtilityClass;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.commandparser.CommandLine;
import me.general_breddok.blockdisplaycreator.commandparser.FunctionCommandLine;
import me.general_breddok.blockdisplaycreator.commandparser.SummonDisplayCommandLine;
import me.general_breddok.blockdisplaycreator.commandparser.argument.NbtCommandArgument;
import me.general_breddok.blockdisplaycreator.commandparser.exception.CommandParseException;
import me.general_breddok.blockdisplaycreator.commandparser.exception.InvalidCommandNameException;
import me.general_breddok.blockdisplaycreator.common.ColorConverter;
import me.general_breddok.blockdisplaycreator.custom.*;
import me.general_breddok.blockdisplaycreator.custom.block.*;
import me.general_breddok.blockdisplaycreator.data.exception.ConfigurationDataTypeMismatchException;
import me.general_breddok.blockdisplaycreator.data.exception.IllegalEnumNameException;
import me.general_breddok.blockdisplaycreator.data.locator.ConfigLocator;
import me.general_breddok.blockdisplaycreator.data.manager.TypeTokens;
import me.general_breddok.blockdisplaycreator.data.yaml.Booleans;
import me.general_breddok.blockdisplaycreator.data.yaml.YamlConfigFile;
import me.general_breddok.blockdisplaycreator.data.yaml.YamlData;
import me.general_breddok.blockdisplaycreator.entity.GroupSummoner;
import me.general_breddok.blockdisplaycreator.entity.interaction.InteractionSummoner;
import me.general_breddok.blockdisplaycreator.entity.living.ShulkerSummoner;
import me.general_breddok.blockdisplaycreator.file.config.FileProblems;
import me.general_breddok.blockdisplaycreator.file.exception.CustomBlockLoadException;
import me.general_breddok.blockdisplaycreator.nbt.entity.NbtEntity;
import me.general_breddok.blockdisplaycreator.nbt.entity.display.NbtDisplay;
import me.general_breddok.blockdisplaycreator.nbt.entity.display.NbtDisplayObject;
import me.general_breddok.blockdisplaycreator.rotation.DirectedVector;
import me.general_breddok.blockdisplaycreator.sound.PlayableSound;
import me.general_breddok.blockdisplaycreator.util.ChatUtil;
import me.general_breddok.blockdisplaycreator.util.OperationUtil;
import me.general_breddok.blockdisplaycreator.version.MinecraftVersion;
import me.general_breddok.blockdisplaycreator.version.VersionManager;
import me.general_breddok.blockdisplaycreator.web.bdengine.BDEModel;
import me.general_breddok.blockdisplaycreator.web.bdengine.NetworkBDEModel;
import me.general_breddok.blockdisplaycreator.web.exception.InvalidResponseException;
import me.general_breddok.blockdisplaycreator.web.player.PlayerProfiles;
import me.general_breddok.blockdisplaycreator.world.WorldSelection;
import org.bukkit.Color;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Display;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.*;

@Getter
public class CustomBlockYamlFile implements CustomBlockConfigurationFile {
    /**
     * The keys a file may have, at its root and under display. Another one does nothing, which is told when the file is
     * read.
     */
    private static final Set<String> KEYS = Set.of("display", "central-material", "sides-count", "save-system", "scale", "item", "interactions",
            "collisions", "sound", "permission", "stage-settings", "breakable", "hit-clicks", "hover-name", "break-hits", "hit-sound", "break-particle",
            "animations", "look-at", "root-motion", "spin");
    private static final Set<String> DISPLAY_KEYS = Set.of("spawn-command", "spawn-command-1_19_4", "spawn-command-1_20-1_20_4", "use-placeholder",
            "glowing", "glow-color-override", "view-range", "view-distance", "view-above", "view-below", "visible-if", "translation", "billboard",
            "brightness", "shadow-radius", "shadow-strength");

    private final YamlConfigFile file;
    /**
     * What does nothing in the file, or was left aside for being of another kind, one line each.
     */
    private final List<String> warnings = new ArrayList<>();

    public CustomBlockYamlFile(@NotNull YamlConfigFile file) {
        this.file = file;
    }

    public AbstractCustomBlock getAbstractCustomBlock() {
        this.warnings.clear();
        checkKeys();
        if (this.getName().contains(" ")) {
            throw new CustomBlockLoadException("&cUnable to load block &6%s&r&c, file name must not contain spaces!", getName());
        }

        GroupSummoner<Display> displaySummoner = this.getDisplaySummoner();
        List<ConfiguredInteraction> configuredInteractions = this.getConfiguredInteractions();
        List<ConfiguredCollision> configuredCollisions = this.getConfiguredCollisions();
        ItemStack item = this.getItem();
        Material centralMaterial = this.getCentralMaterial();
        short sidesCount = this.getSidesCount();
        CustomBlockPermissions permissions = this.getCustomBlockPermissions();
        CustomBlockSoundGroup customBlockSoundGroup = this.getCustomBlockSoundGroup();
        CustomBlockStageSettings customBlockStageSettings = this.getCustomBlockStageSettings();


        if (WorldSelection.isEmptyBlock(centralMaterial) && configuredInteractions.isEmpty() && configuredCollisions.isEmpty()) {
            configuredInteractions.add(new ConfiguredInteractionDta(
                    new InteractionSummoner(0.1f, 0.1f),
                    "interaction"
            ));
        }

        return new BDCAbstractCustomBlock(this.getName(), BDCCustomBlockService.class.getName(), displaySummoner, configuredInteractions, configuredCollisions, item, centralMaterial, sidesCount, permissions, customBlockSoundGroup, customBlockStageSettings, getSaveSystem());
    }

    private void checkKeys() {
        for (String key : this.file.getKeys(false)) {
            if (!KEYS.contains(key)) {
                this.warnings.add(key + ": this key does nothing here" + (DISPLAY_KEYS.contains(key) ? ", it goes under display" : ""));
            }
        }
        ConfigurationSection display = this.file.getConfigurationSection(ParameterLocators.Display.DISPLAY_PATH);
        if (display != null) {
            for (String key : display.getKeys(false)) {
                if (!DISPLAY_KEYS.contains(key)) {
                    this.warnings.add("display." + key + ": this key does nothing here" + (KEYS.contains(key) ? ", it goes at the root of the file" : ""));
                }
            }
        }
        for (String key : List.of("breakable", "hit-clicks")) {
            Object value = this.file.get(key);
            if (value != null && Booleans.of(value) == null) {
                this.warnings.add(FileProblems.wrongKind(key, value, FileProblems.kind(Boolean.class)) + ", left aside");
            }
        }
        for (String key : List.of(ParameterLocators.INTERACTION_PATH, ParameterLocators.COLLISION_PATH, "animations")) {
            Object value = this.file.get(key);
            if (value != null && !(value instanceof ConfigurationSection)) {
                this.warnings.add(FileProblems.wrongKind(key, value, FileProblems.kind(ConfigurationSection.class)) + ", left aside");
            }
        }
    }

    /**
     * A value of the file, or another one when it is missing, or of another kind: that is then told.
     */
    private <C> C value(TypeToken<C> type, String path, C otherwise) {
        try {
            return new YamlData<>(this.file, type).get(path, otherwise);
        } catch (ConfigurationDataTypeMismatchException e) {
            this.warnings.add(FileProblems.of(e) + ", left aside");
        } catch (IllegalEnumNameException e) {
            this.warnings.add(path + ": \"" + e.getInvalidName() + "\" is not a known value, left aside");
        }
        return otherwise;
    }

    @Override
    public void set(String key, Object value) {
        this.file.set(key, value);
        this.file.save();
    }

    @Override
    public Object get(String key) {
        return file.get(key);
    }

    /**
     * The size of a model relative to its file: everything in the file (the summon command, the click boxes, the
     * collisions, the moves and pivots of its animations) is written for size 1 and multiplied by it, around the centre
     * of the block at floor level.
     *
     * @param value the {@code scale} of the file, null when it has none
     * @throws IllegalArgumentException when it is not a number above 0
     */
    public static float modelScale(Object value) {
        if (value == null) {
            return 1;
        }
        if (!(value instanceof Number number) || !(number.floatValue() > 0) || Float.isInfinite(number.floatValue())) {
            throw new IllegalArgumentException("scale must be a number above 0, not " + value);
        }
        return number.floatValue();
    }

    /**
     * How far a model is seen, in blocks: players are sent it up to there (within the chunks the server sends them),
     * and its display entities are drawn up to there unless {@code display.view-range} says otherwise (a client draws
     * a display entity up to 64 blocks times its view range).
     *
     * @param value the {@code display.view-distance} of the file, null when it has none
     * @return 0 when it has none
     * @throws IllegalArgumentException when it is not a number above 0
     */
    public static float viewDistance(Object value) {
        if (value == null) {
            return 0;
        }
        if (!(value instanceof Number number) || !(number.floatValue() > 0) || Float.isInfinite(number.floatValue())) {
            throw new IllegalArgumentException("view-distance must be a number of blocks above 0, not " + value);
        }
        return number.floatValue();
    }

    /**
     * How many blocks above, or below, a custom block players are still sent its model.
     *
     * @param value the {@code display.view-above} or {@code display.view-below} of the file, null when it has none
     * @return -1 when it has none: its {@code display.view-distance} then counts in height as well
     * @throws IllegalArgumentException when it is not a number of blocks, 0 or more
     */
    public static int viewHeight(Object value) {
        if (value == null) {
            return -1;
        }
        if (!(value instanceof Number number) || !(number.floatValue() >= 0) || Float.isInfinite(number.floatValue())) {
            throw new IllegalArgumentException("must be a number of blocks, 0 or more, not " + value);
        }
        return Math.round(number.floatValue());
    }

    private float modelScale() {
        try {
            return modelScale(file.get(ParameterLocators.SCALE_PATH));
        } catch (IllegalArgumentException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter %s: %s", getName(), ParameterLocators.SCALE_PATH, e.getMessage());
        }
    }

    public List<ConfiguredInteraction> getConfiguredInteractions() {
        List<ConfiguredInteraction> configuredInteractions = new ArrayList<>();
        float scale = modelScale();

        ConfigurationSection interactionSection = file.getConfigurationSection(ParameterLocators.INTERACTION_PATH);

        if (interactionSection == null) {
            return new ArrayList<>();
        }

        Set<String> interactionNames = interactionSection.getValues(false).keySet();

        for (String interactionIdentifier : interactionNames) {
            String interactionPath = ParameterLocators.INTERACTION_PATH + "." + interactionIdentifier;

            if (!file.isConfigurationSection(interactionPath))
                continue;

            removeRightSection(interactionPath);

            float height = value(TypeTokens.FLOAT, interactionPath + ".height", 1.001f);
            float width = value(TypeTokens.FLOAT, interactionPath + ".width", 1.001f);
            Vector offset = value(TypeTokens.VECTOR, interactionPath + ".offset", null);

            if (scale != 1) {
                width *= scale;
                height *= scale;
                offset = offset == null ? null : offset.clone().multiply(scale);
            }

            InteractionSummoner interactionSummoner = new InteractionSummoner(width, height);
            InteractionHandlerDta interactionHandlerDta = null;
            CommandBundle commandBundle = getCommandBundle(interactionPath);
            long cooldown = getCooldown(interactionPath);

            if (commandBundle != null) {
                interactionHandlerDta = new InteractionHandlerDta(commandBundle, cooldown, getName() + "/" + interactionIdentifier);
            }

            configuredInteractions.add(
                    new ConfiguredInteractionDta(
                            interactionSummoner,
                            interactionIdentifier,
                            offset,
                            interactionHandlerDta
                    )
            );
        }

        return configuredInteractions;
    }

    public List<ConfiguredCollision> getConfiguredCollisions() {
        List<ConfiguredCollision> configuredCollisions = new ArrayList<>();
        float scale = modelScale();

        ConfigurationSection collisionSection = file.getConfigurationSection(ParameterLocators.COLLISION_PATH);

        if (collisionSection == null) {
            return new ArrayList<>();
        }

        Set<String> collisionNames = collisionSection.getValues(false).keySet();

        for (String collisionIdentifier : collisionNames) {
            String collisionPath = ParameterLocators.COLLISION_PATH + "." + collisionIdentifier;

            if (!file.isConfigurationSection(collisionPath))
                continue;

            double size = value(TypeTokens.DOUBLE, collisionPath + ".size", 0d);
            Vector offset = value(TypeTokens.VECTOR, collisionPath + ".offset", null);
            boolean invisible = value(TypeTokens.BOOLEAN, collisionPath + ".invisible", true);
            DyeColor color = value(TypeTokens.DYE_COLOR, collisionPath + ".color", null);
            boolean disableBelow1_20_5 = value(TypeTokens.BOOLEAN, collisionPath + ".disable-below-1_20_5", false);

            if (scale != 1) {
                size *= scale;
                offset = offset == null ? null : offset.clone().multiply(scale);
            }

            ShulkerSummoner summoner = new ShulkerSummoner();
            summoner.setInvisible(invisible);
            summoner.setColor(color);
            configuredCollisions.add(new ConfiguredCollisionDta(summoner, collisionIdentifier, offset, size, disableBelow1_20_5));
        }

        return configuredCollisions;
    }


    private CommandBundle getCommandBundle(String path) {
        YamlData<CommandBundle> commandBundleYD = new YamlData<>(file, TypeTokens.COMMAND_BUNDLE);

        CommandBundle commandBundle;

        try {
            commandBundle = commandBundleYD.get(path);
        } catch (CommandParseException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter %s.command: &4%s&r&c is not a &7command!", getName(), path, e.getCommandLine());
        } catch (IllegalEnumNameException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter %s.command-source: &4%s&r&c is not a &7CommandSource", getName(), path, e.getInvalidName());
        }

        return commandBundle;
    }

    /**
     * Cooldown of a click box in milliseconds: a plain number is milliseconds (as before), a text is a
     * duration such as {@code 24h}, {@code 1d}, {@code 2h30m}, {@code 90s} or {@code 500ms} (d/j, h, m/min, s, ms).
     */
    private long getCooldown(String path) {
        Object raw = file.get(path + ".cooldown");

        if (raw == null) {
            return 0;
        }
        if (raw instanceof Number number) {
            return Math.max(0, number.longValue());
        }

        long millis = parseDuration(raw.toString());
        if (millis < 0) {
            this.warnings.add(path + ".cooldown: \"" + raw + "\" is not a duration (examples: 24h, 30m, 90s, 500ms), no cooldown applied");
            return 0;
        }
        return millis;
    }

    private static final java.util.regex.Pattern DURATION_PART =
            java.util.regex.Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(ms|min|d|j|h|m|s)?", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** Milliseconds of a duration text, or -1 when it is not one. */
    public static long parseDuration(String text) {
        String s = text.trim();
        if (s.isEmpty()) {
            return -1;
        }
        java.util.regex.Matcher matcher = DURATION_PART.matcher(s);
        int at = 0;
        double total = 0;
        while (at < s.length()) {
            if (Character.isWhitespace(s.charAt(at))) {
                at++;
                continue;
            }
            if (!matcher.find(at) || matcher.start() != at) {
                return -1;
            }
            double value = Double.parseDouble(matcher.group(1).replace(',', '.'));
            String unit = matcher.group(2) == null ? "ms" : matcher.group(2).toLowerCase(Locale.ROOT);
            total += value * switch (unit) {
                case "d", "j" -> 86_400_000L;
                case "h" -> 3_600_000L;
                case "m", "min" -> 60_000L;
                case "s" -> 1_000L;
                default -> 1L;
            };
            at = matcher.end();
        }
        return Math.round(total);
    }


    private String getVersionSpecificSpawnCommandPath() {
        VersionManager versionManager = BlockDisplayCreator.getInstance().getVersionManager();

        if (versionManager.isVersion1_19_4()) {
            return ParameterLocators.Display.SPAWN_COMMAND_1_19_4_PATH;
        } else if (versionManager.getCurrentVersion().isInRange(MinecraftVersion.V1_20, MinecraftVersion.V1_20_4)) {
            return ParameterLocators.Display.SPAWN_COMMAND_1_20_1_20_4_PATH;
        }
        return null;
    }


    public GroupSummoner<Display> getDisplaySummoner() {
        List<CommandLine> displaySummonCommands = new ArrayList<>();
        String valueName = ParameterLocators.Display.SPAWN_COMMAND_PATH;

        Object displayCommandsLink = file.get(ParameterLocators.Display.SPAWN_COMMAND_PATH);

        if (displayCommandsLink == null) {
            throw new CustomBlockLoadException(String.format("&cUnable to load block &6%s&r&c, parameter %s is not set", getName(), valueName));
        }

        String versionSpecificSpawnCommandPath = getVersionSpecificSpawnCommandPath();
        if (versionSpecificSpawnCommandPath != null) {
            Object versionSpecificDisplayCommandsLink = file.get(versionSpecificSpawnCommandPath);
            if (versionSpecificDisplayCommandsLink != null) {
                displayCommandsLink = versionSpecificDisplayCommandsLink;
                valueName = versionSpecificSpawnCommandPath;
            }
        }

        SpawnCommandFormat spawnCommandFormat = null;

        if (displayCommandsLink instanceof List<?> list) {
            for (Object o : list) {
                SpawnCommandFormat nextSpawnCommandFormat = processCommand(o, displaySummonCommands, valueName);
                if (spawnCommandFormat != null && spawnCommandFormat != nextSpawnCommandFormat) {
                    break;
                }
                spawnCommandFormat = nextSpawnCommandFormat;
            }
        } else {
            spawnCommandFormat = processCommand(displayCommandsLink, displaySummonCommands, valueName);
        }

        if (spawnCommandFormat == SpawnCommandFormat.UNKNOWN) {
            throw new CustomBlockLoadException(String.format("&cUnable to load block &6%s&r&c, parameter %s has an unknown format", getName(), valueName));
        }


        if (spawnCommandFormat == SpawnCommandFormat.SUMMON_COMMAND || spawnCommandFormat == SpawnCommandFormat.MODEL_ID) {
            List<SummonDisplayCommandLine> summonDisplayCommandLines = this.setDisplayParameters(
                    displaySummonCommands
                            .stream()
                            .map(SummonDisplayCommandLine.class::cast)
                            .collect(OperationUtil.toArrayList())
            );
            displaySummonCommands.clear();
            displaySummonCommands.addAll(summonDisplayCommandLines);
        }

        DirectedVector translation = file.get(ParameterLocators.Display.TRANSLATION, null);

        AutomaticCommandDisplaySummoner displaySummoner = new AutomaticCommandDisplaySummoner(displaySummonCommands, translation);

        displaySummoner.setUsePlaceholder(file.get(ParameterLocators.Display.USE_PLACEHOLDER, false));

        return displaySummoner;
    }


    private SpawnCommandFormat processCommand(Object command, List<CommandLine> displaySummonCommands, String valueName) {
        if (command instanceof String s) {
            if (s.trim().contains("function")) {
                FunctionCommandLine functionCommandLine = new FunctionCommandLine(s);

                try {
                    displaySummonCommands.add(functionCommandLine);
                } catch (CommandParseException e) {
                    throw new CustomBlockLoadException(e,
                            "&cUnable to load block &6%s&r&c, parameter %s: &4%s&r&c is not a &7command!",
                            getName(),
                            valueName,
                            e.getCommandLine());
                }

                return SpawnCommandFormat.CREATE_FUNCTION_COMMAND;

            } else if (s.trim().contains("summon")) {
                try {
                    displaySummonCommands.add(new SummonDisplayCommandLine(s));

                } catch (CommandParseException e) {
                    throw new CustomBlockLoadException(e,
                            "&cUnable to load block &6%s&r&c, parameter %s: &4%s&r&c is not a &7command!",
                            getName(),
                            valueName,
                            e.getCommandLine());
                }
                return SpawnCommandFormat.SUMMON_COMMAND;
            }
        } else if (command instanceof Integer modelId) {
            try {
                BDEModel model = new NetworkBDEModel(String.valueOf(modelId));

                List<String> commandsPassengers = model.decodePassengers();

                for (String commandPassengers : commandsPassengers) {
                    displaySummonCommands.add(
                            new SummonDisplayCommandLine(
                                    "/summon block_display ~-0.5 ~-0.5 ~-0.5 {Passengers:[" + commandPassengers + "]}"
                            )
                    );
                }
                return SpawnCommandFormat.MODEL_ID;
            } catch (InvalidResponseException | NullPointerException e) {
                throw new CustomBlockLoadException(e,
                        "&cUnable to load block &6%s&r&c, " + e.getMessage(),
                        getName()
                );
            } catch (InvalidCommandNameException e) {
                throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter %s: " + e.getMessage(), getName(), valueName);
            }
        }
        return SpawnCommandFormat.UNKNOWN;
    }

    public List<SummonDisplayCommandLine> setDisplayParameters(List<SummonDisplayCommandLine> displaySummonCommands) {
        Color glowColorOverride = this.getDisplayColor();
        float scale = modelScale();

        boolean glowing = file.get(ParameterLocators.Display.GLOWING, false);
        Float configuredViewRange = file.get(ParameterLocators.Display.VIEW_RANGE);
        float viewDistance;
        try {
            viewDistance = viewDistance(file.get(ParameterLocators.Display.VIEW_DISTANCE_PATH));
        } catch (IllegalArgumentException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter %s: %s", getName(), ParameterLocators.Display.VIEW_DISTANCE_PATH, e.getMessage());
        }
        for (String path : List.of(ParameterLocators.Display.VIEW_ABOVE_PATH, ParameterLocators.Display.VIEW_BELOW_PATH)) {
            try {
                viewHeight(file.get(path));
            } catch (IllegalArgumentException e) {
                throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter %s: %s", getName(), path, e.getMessage());
            }
        }
        // a client draws a display entity up to 64 blocks times its view range
        Float viewRange = configuredViewRange == null && viewDistance > 0 ? Float.valueOf(viewDistance / 64f) : configuredViewRange;
        Float shadowRadius = file.get(ParameterLocators.Display.SHADOW_RADIUS);
        Float shadowStrength = file.get(ParameterLocators.Display.SHADOW_STRENGTH);
        Display.Brightness brightness = file.get(ParameterLocators.Display.BRIGHTNESS);
        Display.Billboard billboard;
        try {
            billboard = file.get(ParameterLocators.Display.BILLBOARD);
        } catch (IllegalEnumNameException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter display.billboard: is not a &3Billboard!", getName());
        }


        for (SummonDisplayCommandLine displaySummonCommand : displaySummonCommands) {
            NbtCommandArgument nbtArg = displaySummonCommand.getNbtArg();
            NbtDisplay nbtDisplay = new NbtDisplayObject(nbtArg.getContainer().asCompound());
            List<NbtDisplayObject> nbtPassengers = nbtDisplay.getNbtPassengers().stream().map(passenger -> new NbtDisplayObject(passenger.asCompound())).collect(OperationUtil.toArrayList());
            boolean changed = false;

            if (glowing) {
                nbtDisplay.setGlowing(true);
                nbtPassengers.forEach(passenger -> passenger.setGlowing(true));
                changed = true;
            }

            if (viewRange != null) {
                nbtDisplay.setViewRange(viewRange);
                nbtPassengers.forEach(passenger -> passenger.setViewRange(viewRange));
                changed = true;
            }

            if (shadowRadius != null) {
                nbtDisplay.setShadowRadius(shadowRadius);
                nbtPassengers.forEach(passenger -> passenger.setShadowRadius(shadowRadius));
                changed = true;
            }

            if (shadowStrength != null) {
                nbtDisplay.setShadowStrength(shadowStrength);
                nbtPassengers.forEach(passenger -> passenger.setShadowStrength(shadowStrength));
                changed = true;
            }

            if (brightness != null) {
                nbtDisplay.setBrightness(brightness);
                nbtPassengers.forEach(passenger -> passenger.setBrightness(brightness));
                changed = true;
            }

            if (billboard != null) {
                nbtDisplay.setBillboard(billboard);
                Display.Billboard finalBillboard = billboard;
                nbtPassengers.forEach(passenger -> passenger.setBillboard(finalBillboard));
                changed = true;
            }

            if (glowColorOverride != null) {
                nbtDisplay.setGlowColorOverride(glowColorOverride);
                nbtPassengers.forEach(passenger -> passenger.setGlowColorOverride(glowColorOverride));
                changed = true;
            }

            if (scale != 1) {
                if (nbtDisplay instanceof NbtDisplayObject root) {
                    root.scaleModel(scale);
                }
                nbtPassengers.forEach(passenger -> passenger.scaleModel(scale));
                changed = true;
            }

            if (changed) {
                nbtDisplay.setNbtPassengers(nbtPassengers);
                nbtArg.setContainer(nbtDisplay);
            }
        }

        return displaySummonCommands;
    }

    public Color getDisplayColor() {
        Object abstractGco = this.file.get("display.glow-color-override");

        if (abstractGco != null) {
            if (abstractGco instanceof Integer intGco) {
                return ColorConverter.fromDecimalABGR(intGco);
            } else if (abstractGco instanceof String strGco) {
                if (ColorConverter.isNamedColor(strGco)) {
                    return ColorConverter.fromName(strGco);
                } else if (ColorConverter.isHex(strGco)) {
                    return ColorConverter.fromHex(strGco);
                }
            }
        }
        return null;
    }

    @Deprecated
    private void removeRightSection(String interactionPath) {
        String rightCommandSectionPath = interactionPath + ".right";
        ConfigurationSection rightCommandSection = file.getConfigurationSection(rightCommandSectionPath);


        if (rightCommandSection == null)
            return;

        Map<String, Object> values = rightCommandSection.getValues(true);
        for (Map.Entry<String, Object> value : values.entrySet()) {
            file.set(interactionPath + "." + value.getKey(), value.getValue());
        }
        file.set(rightCommandSectionPath, null);
        file.save();
    }

    public CustomBlockStageSettings getCustomBlockStageSettings() {
        CommandBundle placeCommandBundle;
        CustomBlockPlaceSettings.PlacementMode placementMode;

        CommandBundle breakCommandBundle;
        CustomBlockBreakSettings.DropMode dropMode;


        placeCommandBundle = getCommandBundle(ParameterLocators.StageSettings.PLACE_COMMAND_BUNDLE.getPath());
        breakCommandBundle = getCommandBundle(ParameterLocators.StageSettings.BREAK_COMMAND_BUNDLE.getPath());

        try {
            placementMode = file.get(ParameterLocators.StageSettings.PLACEMENT_MODE, CustomBlockPlaceSettings.PlacementMode.DEFAULT);
        } catch (IllegalEnumNameException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&c, parameter stage-settings.placement-mode: &4%s&r&c is not a &3PlacementMode!", getName(), e.getInvalidName());
        }

        try {
            dropMode = file.get(ParameterLocators.StageSettings.DROP_MODE, CustomBlockBreakSettings.DropMode.ON_GROUND);
        } catch (IllegalEnumNameException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&c, parameter stage-settings.drop-mode: &4%s&r&c is not a &3DropMode!", getName(), e.getInvalidName());
        }


        return new BDCCustomBlockStageSettings(
                new BDCCustomBlockPlaceSettings(placementMode, placeCommandBundle),
                new BDCCustomBlockBreakSettings(dropMode, breakCommandBundle)
        );
    }

    public CustomBlockPermissions getCustomBlockPermissions() {
        Set<String> placePermissions = this.file.get(ParameterLocators.Permission.PLACE);
        Set<String> breakPermissions = this.file.get(ParameterLocators.Permission.BREAK);
        Set<String> interactPermissions = this.file.get(ParameterLocators.Permission.INTERACT);

        if (placePermissions == null) {
            placePermissions = new HashSet<>();
        }
        if (breakPermissions == null) {
            breakPermissions = new HashSet<>();
        }
        if (interactPermissions == null) {
            interactPermissions = new HashSet<>();
        }

        return new BDCCustomBlockPermissions(placePermissions, breakPermissions, interactPermissions);
    }


    public ItemStack getItem() {
        ItemStack itemStack = new ItemStack(getItemMaterial());

        if (itemStack.getItemMeta() == null) {
            throw new CustomBlockLoadException("&cUnable to load block &6%s&r&c, parameter item.material: item &4%s&r&c cannot be set to meta", getName(), itemStack.getType());
        }

        itemStack.setItemMeta(this.getItemMeta(itemStack));

        if (itemStack.getType() == Material.PLAYER_HEAD) {
            SkullMeta skullMeta = (SkullMeta) itemStack.getItemMeta();

            PlayerProfile headOwnerProfile = this.getHeadOwnerProfile();

            if (headOwnerProfile != null) {
                skullMeta.setOwnerProfile(headOwnerProfile);

                itemStack.setItemMeta(skullMeta);
            }
        }

        return itemStack;
    }

    public PlayerProfile getHeadOwnerProfile() {
        String url = this.file.get(ParameterLocators.Item.HEAD_URL);
        String playerName = this.file.get(ParameterLocators.Item.HEAD_NAME);
        if (url != null) {
            if (PlayerProfiles.isBase64(url)) {
                return PlayerProfiles.getProfileByBase64(url);
            } else {
                return PlayerProfiles.getProfileByUrl(url);
            }
        } else if (playerName != null) {
            return PlayerProfiles.getProfileByName(playerName);
        }

        return null;
    }

    private ItemMeta getItemMeta(ItemStack itemStack) {
        ItemMeta itemMeta = itemStack.getItemMeta();
        CustomBlockKey.holder(itemMeta)
                .setName(getName())
                .setServiceClass(BDCCustomBlockService.class.getName());

        String name = this.file.get(ParameterLocators.Item.NAME, getName());
        Map<Enchantment, Integer> enchantments = value(TypeTokens.ENCHANT_MAP, ParameterLocators.Item.ENCHANTMENTS.getPath(), null);
        List<String> lore = this.file.get(ParameterLocators.Item.LORE);
        List<ItemFlag> itemFlags = this.file.get(ParameterLocators.Item.ITEM_FLAGS);

        OperationUtil.doIfNotNull(name, displayName -> itemMeta.setDisplayName(ChatUtil.color(displayName)));
        OperationUtil.doIfNotNull(lore, itemLore -> itemMeta.setLore(itemLore.stream().map(ChatUtil::color).toList()));
        OperationUtil.doIfNotNull(itemFlags, flags -> flags.forEach(itemMeta::addItemFlags));
        OperationUtil.doIfNotNull(enchantments, enchants -> enchants.forEach((enchant, level) -> itemMeta.addEnchant(enchant, level, false)));

        itemStack.setItemMeta(itemMeta);
        return itemMeta;
    }

    public Material getItemMaterial() {
        Material itemMaterial;

        try {
            itemMaterial = file.get(ParameterLocators.Item.MATERIAL);
        } catch (IllegalEnumNameException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter item.material: &4%s&r&c is not a &7Material", getName(), e.getInvalidName());
        }

        if (itemMaterial == null) {
            throw new CustomBlockLoadException("&cUnable to load block &6%s&r&c, parameter item.material is not set", getName());
        }

        return itemMaterial;
    }

    public CustomBlockSoundGroup getCustomBlockSoundGroup() {
        PlayableSound placeSound;
        PlayableSound breakSound;

        try {
            placeSound = file.get(ParameterLocators.Sound.PLACE_SOUND);
        } catch (IllegalEnumNameException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter sound.place.sound-type: &4%s&r&c is not a &3Sound", getName(), e.getInvalidName());
        }

        try {
            breakSound = file.get(ParameterLocators.Sound.BREAK_SOUND);
        } catch (IllegalEnumNameException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, parameter sound.break.sound-type: &4%s&r&c is not a &3Sound", getName(), e.getInvalidName());
        }

        return new BDCCustomBlockSoundGroup(placeSound, breakSound);
    }

    public short getSidesCount() {
        short sidesCount = value(TypeTokens.SHORT, ParameterLocators.SIDES_COUNT.getPath(), (short) 360);

        if (sidesCount < 1 || sidesCount > 360) {
            sidesCount = 360;
        }

        return sidesCount;
    }

    public Material getCentralMaterial() {
        Material centralMaterial;

        try {
            centralMaterial = file.get(ParameterLocators.CENTRAL_MATERIAL, Material.BARRIER);
        } catch (IllegalEnumNameException e) {
            throw new CustomBlockLoadException(e, "&cUnable to load block &6%s&r&c, central-material: &4%s&r&c is not a &7Material", getName(), e.getInvalidName());
        }

        if (!centralMaterial.isBlock()) {
            throw new CustomBlockLoadException("&cUnable to load block &6%s&r&c, central-material: &4%s&r&c is not a &8Block", getName(), centralMaterial);
        }

        return centralMaterial;
    }

    public String getSaveSystem() {
        return file.get(ParameterLocators.SAVE_SYSTEM, "yaml-file");
    }

    public boolean exists() {
        return file.exists();
    }

    public void saveConfiguration() {
        this.file.save();
    }

    @Override
    public void reload() {
        this.file.reload();
    }

    @Override
    public String getFingerprint() {
        return this.file.getFingerprint();
    }

    public String getPath() {
        return file.getPath().toString();
    }

    @Override
    public String getName() {
        return file.getName();
    }

    private enum SpawnCommandFormat {
        SUMMON_COMMAND,
        MODEL_ID,
        CREATE_FUNCTION_COMMAND,
        UNKNOWN
    }

    @UtilityClass
    private class ParameterLocators {
        ConfigLocator<Material> CENTRAL_MATERIAL = new ConfigLocator<>(("central-material"), TypeTokens.MATERIAL);
        ConfigLocator<Short> SIDES_COUNT = new ConfigLocator<>("sides-count", TypeTokens.SHORT);
        ConfigLocator<String> SAVE_SYSTEM = new ConfigLocator<>("save-system", TypeTokens.STRING);

        String SCALE_PATH = "scale";
        String INTERACTION_PATH = "interactions";
        String COLLISION_PATH = "collisions";

        @UtilityClass
        class Sound {
            String SOUND_PATH = "sound";
            ConfigLocator<PlayableSound> BREAK_SOUND = new ConfigLocator<>(SOUND_PATH + ".break", TypeTokens.PLAYABLE_SOUND);
            ConfigLocator<PlayableSound> PLACE_SOUND = new ConfigLocator<>(SOUND_PATH + ".place", TypeTokens.PLAYABLE_SOUND);
        }

        @UtilityClass
        class Permission {
            String PERMISSION_PATH = "permission";

            ConfigLocator<Set<String>> PLACE = new ConfigLocator<>(PERMISSION_PATH + ".place", TypeTokens.STRING_SET);
            ConfigLocator<Set<String>> BREAK = new ConfigLocator<>(PERMISSION_PATH + ".break", TypeTokens.STRING_SET);
            ConfigLocator<Set<String>> INTERACT = new ConfigLocator<>(PERMISSION_PATH + ".interact", TypeTokens.STRING_SET);
        }


        @UtilityClass
        class Display {
            String DISPLAY_PATH = "display";
            String SPAWN_COMMAND_PATH = DISPLAY_PATH + ".spawn-command";
            String SPAWN_COMMAND_1_19_4_PATH = DISPLAY_PATH + ".spawn-command-1_19_4";
            String SPAWN_COMMAND_1_20_1_20_4_PATH = DISPLAY_PATH + ".spawn-command-1_20-1_20_4";
            ConfigLocator<Boolean> USE_PLACEHOLDER = new ConfigLocator<>(DISPLAY_PATH + ".use-placeholder", TypeTokens.BOOLEAN);
            ConfigLocator<Boolean> GLOWING = new ConfigLocator<>(DISPLAY_PATH + ".glowing", TypeTokens.BOOLEAN);
            ConfigLocator<Float> VIEW_RANGE = new ConfigLocator<>(DISPLAY_PATH + ".view-range", TypeTokens.FLOAT);
            String VIEW_DISTANCE_PATH = DISPLAY_PATH + ".view-distance";
            String VIEW_ABOVE_PATH = DISPLAY_PATH + ".view-above";
            String VIEW_BELOW_PATH = DISPLAY_PATH + ".view-below";
            ConfigLocator<DirectedVector> TRANSLATION = new ConfigLocator<>(DISPLAY_PATH + ".translation", TypeTokens.DIRECTED_VECTOR);
            ConfigLocator<org.bukkit.entity.Display.Billboard> BILLBOARD = new ConfigLocator<>(DISPLAY_PATH + ".billboard", TypeTokens.BILLBOARD);
            ConfigLocator<org.bukkit.entity.Display.Brightness> BRIGHTNESS = new ConfigLocator<>(DISPLAY_PATH + ".brightness", TypeTokens.BRIGHTNESS);
            ConfigLocator<Float> SHADOW_RADIUS = new ConfigLocator<>(DISPLAY_PATH + ".shadow-radius", TypeTokens.FLOAT);
            ConfigLocator<Float> SHADOW_STRENGTH = new ConfigLocator<>(DISPLAY_PATH + ".shadow-strength", TypeTokens.FLOAT);
        }

        @UtilityClass
        class Item {
            String ITEM_PATH = "item";
            ConfigLocator<Material> MATERIAL = new ConfigLocator<>(ITEM_PATH + ".material", TypeTokens.MATERIAL);
            ConfigLocator<String> NAME = new ConfigLocator<>(ITEM_PATH + ".name", TypeTokens.STRING);
            ConfigLocator<Map<Enchantment, Integer>> ENCHANTMENTS = new ConfigLocator<>(ITEM_PATH + ".enchantments", TypeTokens.ENCHANT_MAP);
            ConfigLocator<List<ItemFlag>> ITEM_FLAGS = new ConfigLocator<>(ITEM_PATH + ".item-flags", TypeTokens.ITEM_FLAG_LIST);
            ConfigLocator<List<String>> LORE = new ConfigLocator<>(ITEM_PATH + ".lore", TypeTokens.STRING_LIST);
            ConfigLocator<String> HEAD_URL = new ConfigLocator<>(ITEM_PATH + ".skullmeta.url", TypeTokens.STRING);
            ConfigLocator<String> HEAD_NAME = new ConfigLocator<>(ITEM_PATH + ".skullmeta.name", TypeTokens.STRING);
        }

        @UtilityClass
        class StageSettings {

            String STAGE_SETTINGS_PATH = "stage-settings";

            ConfigLocator<CommandBundle> PLACE_COMMAND_BUNDLE = new ConfigLocator<>(STAGE_SETTINGS_PATH + ".place", TypeTokens.COMMAND_BUNDLE);
            ConfigLocator<CustomBlockPlaceSettings.PlacementMode> PLACEMENT_MODE = new ConfigLocator<>(STAGE_SETTINGS_PATH + ".place.placement-mode", TypeTokens.CUSTOM_BLOCK_PLACEMENT_MODE);

            ConfigLocator<CommandBundle> BREAK_COMMAND_BUNDLE = new ConfigLocator<>(STAGE_SETTINGS_PATH + ".break", TypeTokens.COMMAND_BUNDLE);
            ConfigLocator<CustomBlockBreakSettings.DropMode> DROP_MODE = new ConfigLocator<>(STAGE_SETTINGS_PATH + ".break.drop-mode", TypeTokens.CUSTOM_BLOCK_DROP_MODE);
        }
    }
}
