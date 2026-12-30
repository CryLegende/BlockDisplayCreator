package me.general_breddok.blockdisplaycreator.custom.block;

import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.command.capi.BlockDisplayCreatorCAPICommand;
import me.general_breddok.blockdisplaycreator.commandparser.CommandLine;
import me.general_breddok.blockdisplaycreator.commandparser.SummonCommandLine;
import me.general_breddok.blockdisplaycreator.custom.AutomaticCommandDisplaySummoner;
import me.general_breddok.blockdisplaycreator.data.exception.ConfigurationDataTypeMismatchException;
import me.general_breddok.blockdisplaycreator.data.yaml.YamlConfigFile;
import me.general_breddok.blockdisplaycreator.file.config.FileProblems;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockConfigurationFile;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockFileRepository;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockRepository;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockYamlFile;
import me.general_breddok.blockdisplaycreator.file.exception.CustomBlockLoadException;
import me.general_breddok.blockdisplaycreator.file.exception.InvalidFileFormatException;
import me.general_breddok.blockdisplaycreator.util.ChatUtil;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * The custom blocks read from the files of custom-blocks/.
 * <p>
 * A mistake in a file never stops the others: at a reload its block keeps what it had, at start it is left out, and
 * the file is named with what is wrong in it.
 */
public class BDCCustomBlockConfigStorage implements CustomBlockStorage {

    /**
     * What is in use, replaced as a whole and never changed: any thread reads it as it stands.
     *
     * @param blocks      the custom blocks by name, in the order of their files
     * @param summonTexts for each custom block, its summon commands as text, each cut in two around its coordinates.
     *                    Writing the data of a large model as text takes time: it is done here, when the files are read
     *                    off the main thread, rather than each time the model is summoned
     * @param repository  the files they come from, null until they are read
     * @param conditional the custom blocks only some players are sent ({@code display.visible-if})
     * @param hoverNames  the name each shows while a player aims at it, for those that have one
     * @param formerNames the names they had before their files were renamed, see {@link FormerNames}
     */
    private record Loaded(Map<String, AbstractCustomBlock> blocks, Map<String, List<String[]>> summonTexts, @Nullable CustomBlockRepository repository,
                          Set<String> conditional, Map<String, String> hoverNames, FormerNames.Names formerNames) {

        static Loaded of(Map<String, AbstractCustomBlock> blocks, Map<String, List<String[]>> summonTexts, @Nullable CustomBlockRepository repository,
                         FormerNames.Names formerNames) {
            Loaded loaded = new Loaded(blocks, summonTexts, repository, new HashSet<>(), new HashMap<>(), formerNames);
            if (repository != null) {
                repository.getFiles().forEach(file -> loaded.tell(file.getName(), file));
            }
            return loaded;
        }

        /**
         * What the file of a custom block says of it apart from the block itself. Only while this is made.
         */
        private void tell(String name, @Nullable CustomBlockConfigurationFile file) {
            this.conditional.remove(name);
            this.hoverNames.remove(name);
            if (file == null) {
                return;
            }
            if (file.get("display.visible-if") != null) {
                this.conditional.add(name);
            }
            String hoverName = HoverNames.read(file);
            if (hoverName != null) {
                this.hoverNames.put(name, hoverName);
            }
        }

        Loaded with(String name, @Nullable AbstractCustomBlock block, @Nullable List<String[]> texts) {
            Map<String, AbstractCustomBlock> blocks = new LinkedHashMap<>(this.blocks);
            Map<String, List<String[]>> summonTexts = new LinkedHashMap<>(this.summonTexts);
            if (block == null) {
                blocks.remove(name);
            } else {
                blocks.put(name, block);
            }
            if (texts == null) {
                summonTexts.remove(name);
            } else {
                summonTexts.put(name, texts);
            }
            Loaded next = new Loaded(blocks, summonTexts, this.repository, new HashSet<>(this.conditional), new HashMap<>(this.hoverNames), this.formerNames);
            next.tell(name, block == null || this.repository == null ? null : this.repository.getFile(name));
            return next;
        }
    }

    private volatile Loaded loaded = Loaded.of(Map.of(), Map.of(), null, FormerNames.inUse());
    private final Set<String> renamed = new HashSet<>();
    private final JavaPlugin plugin;

    public BDCCustomBlockConfigStorage(@NotNull JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * The files of the custom blocks, null until they are read.
     */
    @Nullable
    public CustomBlockRepository getCustomBlockRepository() {
        return this.loaded.repository();
    }

    /**
     * For each custom block, its summon commands as text, each cut in two around its coordinates.
     */
    @NotNull
    public Map<String, List<String[]>> getSummonTexts() {
        return this.loaded.summonTexts();
    }

    /**
     * Whether only some players are sent the custom block of a name: its file has a {@code display.visible-if}.
     */
    public boolean isConditional(@NotNull String name) {
        return this.loaded.conditional().contains(FormerNames.now(name));
    }

    public boolean hasConditional() {
        return !this.loaded.conditional().isEmpty();
    }

    /**
     * The name the custom blocks of a name show while a player aims at them, its colours applied; null for none.
     */
    @Nullable
    public String getHoverName(@NotNull String name) {
        return this.loaded.hoverNames().get(FormerNames.now(name));
    }

    // ---------- Reading ----------

    @Override
    public void reloadAll(@Nullable Runnable onComplete) {
        readAll(problems -> {
            if (onComplete != null) {
                onComplete.run();
            }
        });
    }

    /**
     * Reads every file, off the main thread.
     *
     * @param onComplete run on the main thread once what was read is in use, with what is wrong in the files, one line
     *                   each (already written in the console)
     */
    public void readAll(@NotNull Consumer<List<String>> onComplete) {
        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            ChatUtil.log("&6[BlockDisplayCreator] &eInitializing blocks...");

            List<String> problems = new ArrayList<>();
            Loaded read;
            try {
                read = read(problems);
            } catch (RuntimeException e) {
                this.plugin.getLogger().log(Level.SEVERE, "Could not read the files of the custom blocks", e);
                problems.add("custom-blocks: " + e.getMessage());
                read = null;
            }
            problems.forEach(problem -> this.plugin.getLogger().warning(problem));

            Loaded next = read;
            onMainThread(() -> {
                if (next != null) {
                    use(next);
                    ChatUtil.log("&6[BlockDisplayCreator] &eInitialization complete, %d blocks initialized", next.blocks().size());
                }
                onComplete.accept(problems);
            });
        });
    }

    private Loaded read(List<String> problems) {
        Loaded before = this.loaded;
        // before the files: the items they make are written the name their file had first
        Map<String, String> lines = FormerNames.read(this.plugin.getDataFolder().toPath(), problems);
        if (lines != null) {
            FormerNames.use(FormerNames.resolved(lines, null, new ArrayList<>()));
        }
        CustomBlockFileRepository repository = new CustomBlockFileRepository(this.plugin);
        Map<String, AbstractCustomBlock> blocks = new LinkedHashMap<>();
        Map<String, List<String[]>> summonTexts = new LinkedHashMap<>();
        Map<String, String> failed = new LinkedHashMap<>(repository.getUnreadable());

        for (CustomBlockConfigurationFile file : repository.getFiles()) {
            String name = file.getName();
            String path = repository.relative(Path.of(file.getPath()));
            try {
                AbstractCustomBlock block = file.getAbstractCustomBlock();
                List<String[]> texts = summonTexts(block);
                blocks.put(name, block);
                if (texts != null) {
                    summonTexts.put(name, texts);
                }
            } catch (RuntimeException e) {
                failed.put(name, path + ", " + reason(name, e));
            }
            // also of a file that does not load: a key misspelt is often why
            for (String warning : file.getWarnings()) {
                problems.add(path + ", " + warning);
            }
        }

        failed.forEach((name, problem) -> {
            CustomBlockConfigurationFile file = before.repository() == null ? null : before.repository().getFile(name);
            AbstractCustomBlock block = before.blocks().get(name);
            if (file == null || block == null) {
                problems.add(problem + ". The block " + name + " is not loaded");
                return;
            }
            repository.addFile(file);
            blocks.put(name, block);
            if (before.summonTexts().containsKey(name)) {
                summonTexts.put(name, before.summonTexts().get(name));
            }
            problems.add(problem + ". The block " + name + " keeps what it had");
        });
        problems.addAll(repository.getProblems());

        FormerNames.Names formerNames = lines == null ? FormerNames.inUse() : FormerNames.resolved(lines, blocks.keySet(), problems);
        return Loaded.of(blocks, summonTexts, repository, formerNames);
    }

    @Override
    public void reload(@NotNull String name, @Nullable Runnable onComplete) throws NoSuchElementException {
        read(name, read -> {
            if (onComplete != null) {
                onComplete.run();
            }
        });
    }

    /**
     * What reading one file again gave.
     *
     * @param applied  whether the block is now what its file says; false when the file could not be read: the block
     *                 keeps what it had
     * @param problems what is wrong in the file, one line each
     */
    public record Read(boolean applied, List<String> problems) {
    }

    /**
     * Reads the file of one custom block again, off the main thread. When its file is gone, so is the block.
     *
     * @param onComplete run on the main thread afterwards (what is wrong in the file is already written in the console)
     * @throws NoSuchElementException when no custom block has this name
     */
    public void read(@NotNull String asked, @NotNull Consumer<Read> onComplete) throws NoSuchElementException {
        String name = FormerNames.now(asked);
        Loaded before = this.loaded;
        CustomBlockConfigurationFile file = before.repository() == null ? null : before.repository().getFile(name);
        if (file == null || !before.blocks().containsKey(name)) {
            throw new NoSuchElementException("Block \"" + name + "\" is not in storage");
        }

        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            Path path = Path.of(file.getPath());
            String shown = this.plugin.getDataFolder().toPath().relativize(path).toString().replace('\\', '/');
            List<String> problems = new ArrayList<>();
            CustomBlockConfigurationFile read = null;
            AbstractCustomBlock block = null;
            List<String[]> texts = null;
            boolean gone = Files.notExists(path);
            if (gone) {
                problems.add(shown + " is gone. The block " + name + " is no longer loaded");
            } else {
                try {
                    read = new CustomBlockYamlFile(new YamlConfigFile(path, false));
                    block = read.getAbstractCustomBlock();
                    texts = summonTexts(block);
                } catch (RuntimeException e) {
                    block = null;
                    problems.add(shown + ", " + reason(name, e) + ". The block " + name + " keeps what it had");
                }
                if (read != null) {
                    for (String warning : read.getWarnings()) {
                        problems.add(shown + ", " + warning);
                    }
                }
            }
            problems.forEach(problem -> this.plugin.getLogger().warning(problem));

            CustomBlockConfigurationFile newFile = read;
            AbstractCustomBlock newBlock = block;
            List<String[]> newTexts = texts;
            onMainThread(() -> {
                if (newBlock != null) {
                    before.repository().addFile(newFile);
                    replace(name, newBlock, newTexts);
                } else if (gone) {
                    replace(name, null, null);
                }
                onComplete.accept(new Read(newBlock != null || gone, problems));
            });
        });
    }

    /**
     * Renames the file of a custom block, and notes the name it had in {@link FormerNames}. The blocks are to be read again afterwards.
     *
     * @return the path of the file now, as the one who edits it knows it
     * @throws IllegalArgumentException when the block is unknown or the new name cannot be given, in words for the one who asked
     */
    @NotNull
    public String rename(@NotNull String asked, @NotNull String now) throws IOException {
        String name = FormerNames.now(asked);
        CustomBlockRepository repository = this.loaded.repository();
        CustomBlockConfigurationFile file = repository == null ? null : repository.getFile(name);
        if (file == null) {
            throw new IllegalArgumentException("no custom block is named " + asked);
        }
        if (!now.matches("[a-z0-9_]{1,60}")) {
            throw new IllegalArgumentException("a name takes lower case letters, digits and underscores only, not " + now);
        }
        for (String other : getNames()) {
            // some file systems, and some plugins, do not tell capitals apart
            if (other.equalsIgnoreCase(now) && !other.equals(name)) {
                throw new IllegalArgumentException("a custom block is already named " + other);
            }
        }
        if (now.equals(name)) {
            throw new IllegalArgumentException("it is already named so");
        }
        Path from = Path.of(file.getPath());
        Path to = from.resolveSibling(now + ".yml");
        if (Files.exists(to) && !Files.isSameFile(from, to)) {
            throw new IllegalArgumentException("there is already a file " + to.getFileName());
        }
        Files.move(from, to);
        FormerNames.add(this.plugin.getDataFolder().toPath(), name, now);
        return this.plugin.getDataFolder().toPath().relativize(to).toString().replace('\\', '/');
    }

    private void onMainThread(Runnable task) {
        if (!this.plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            task.run();
            BlockDisplayCreatorCAPICommand bdcCommand = BlockDisplayCreator.getInstance().getBdcCommand();
            if (bdcCommand != null) {
                bdcCommand.reloadSuggestions();
            }
        });
    }

    /**
     * Why the file of a block does not load, in words for the one who wrote it.
     */
    private String reason(String name, RuntimeException error) {
        if (error instanceof ConfigurationDataTypeMismatchException mismatch) {
            return FileProblems.of(mismatch);
        }
        if (error instanceof InvalidFileFormatException) {
            return error.getMessage();
        }
        if (error instanceof CustomBlockLoadException) {
            // "Unable to load block X, parameter ...": the file is already named
            String said = org.bukkit.ChatColor.stripColor(ChatUtil.color(String.valueOf(error.getMessage())));
            String named = "Unable to load block " + name + ", ";
            return said.startsWith(named) ? said.substring(named.length()) : said;
        }
        this.plugin.getLogger().log(Level.WARNING, "Could not read the custom block " + name, error);
        return error.toString();
    }

    /**
     * The summon commands of a custom block as text, or null when one of them is not a plain summon command.
     */
    @Nullable
    private static List<String[]> summonTexts(AbstractCustomBlock abstractCustomBlock) {
        if (!(abstractCustomBlock.getDisplaySummoner() instanceof AutomaticCommandDisplaySummoner summoner) || summoner.getCommands() == null) {
            return null;
        }
        List<String[]> texts = new ArrayList<>();
        for (CommandLine command : summoner.getCommands()) {
            if (!(command instanceof SummonCommandLine summon)) {
                return null;
            }
            texts.add(new String[]{"minecraft:summon " + summon.getSummonEntity().toString().toLowerCase(), summon.getNbtArg().toString()});
        }
        return texts;
    }

    // ---------- The custom blocks ----------

    /**
     * The custom block of a name, or of a name it had, as the storage holds it, not a copy: to be read only.
     */
    @Nullable
    public AbstractCustomBlock peek(@NotNull String name) {
        Map<String, AbstractCustomBlock> blocks = this.loaded.blocks();
        AbstractCustomBlock block = blocks.get(FormerNames.now(name));
        // while a file just renamed is read
        return block == null ? blocks.get(name) : block;
    }

    private synchronized void use(Loaded read) {
        Map<String, String> before = this.loaded.hoverNames();
        read.hoverNames().forEach((name, hoverName) -> {
            if (!hoverName.equals(before.get(name))) {
                this.renamed.add(name);
            }
        });
        for (String name : before.keySet()) {
            if (!read.hoverNames().containsKey(name)) {
                this.renamed.add(name);
            }
        }
        // together with the files: a name is never asked of one without the other
        FormerNames.use(read.formerNames());
        this.loaded = read;
    }

    private synchronized void replace(String name, @Nullable AbstractCustomBlock block, @Nullable List<String[]> texts) {
        use(this.loaded.with(name, block, texts));
    }

    /**
     * The custom blocks whose hover name is not what it was when this was last asked.
     */
    @NotNull
    public synchronized Set<String> takeRenamed() {
        Set<String> taken = Set.copyOf(this.renamed);
        this.renamed.clear();
        return taken;
    }

    @Override
    public synchronized void addAbstractCustomBlock(AbstractCustomBlock abstractCustomBlock) {
        if (this.containsAbstractCustomBlock(abstractCustomBlock.getName())) {
            throw new IllegalStateException("Block named " + abstractCustomBlock.getName() + " already exists in storage");
        }
        replace(abstractCustomBlock.getName(), abstractCustomBlock, null);
    }

    @Override
    public synchronized void removeAbstractCustomBlock(String name) throws NoSuchElementException {
        if (!this.containsAbstractCustomBlock(name)) {
            throw new NoSuchElementException("Block named " + name + " does not exists in storage");
        }
        replace(FormerNames.now(name), null, null);
    }

    @Override
    @Nullable
    public AbstractCustomBlock getAbstractCustomBlock(@NotNull String name, Object... data) {
        AbstractCustomBlock held = peek(name);
        if (held == null) {
            return null;
        }
        AbstractCustomBlock cloned = held.clone();
        cloned.getItem().setAmount(1);
        return cloned;
    }

    @Override
    public boolean containsAbstractCustomBlock(@NotNull String name) {
        return peek(name) != null;
    }

    @Override
    @NotNull
    public List<AbstractCustomBlock> getAbstractCustomBlocks() {
        return this.loaded.blocks().values().stream()
                .map(AbstractCustomBlock::clone)
                .toList();
    }

    @Override
    @NotNull
    public List<String> getNames() {
        return List.copyOf(this.loaded.blocks().keySet());
    }
}
