package me.general_breddok.blockdisplaycreator.render;

import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;
import me.general_breddok.blockdisplaycreator.entity.display.TranslationVectorAdjustable;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockConfigurationFile;
import me.general_breddok.blockdisplaycreator.file.config.loader.CustomBlockYamlFile;
import me.general_breddok.blockdisplaycreator.file.config.value.BooleanConfigValue;
import me.general_breddok.blockdisplaycreator.file.config.value.LongConfigValue;
import me.general_breddok.blockdisplaycreator.permission.DefaultPermissions;
import me.general_breddok.blockdisplaycreator.rotation.DirectedVector;
import me.general_breddok.blockdisplaycreator.util.SilentCommands;
import me.general_breddok.blockdisplaycreator.util.TemporaryPermissions;
import me.general_breddok.blockdisplaycreator.world.TransformationBuilder;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Reads the models of the custom blocks, and prepares whatever else the server thread would only wait for.
 * <p>
 * The entities of a model are made by the game itself, from the text of the summon commands of its file, on the thread that reads it:
 * they never join a world. What follows (its animations, its boxes, what its blocks are sent) is worked out there too. The server
 * thread only takes the model once it is ready.
 * <p>
 * A file whose commands are not plain summons (a function, a text that names a player or a score) is read as before, from entities
 * summoned for an instant on the server thread, and so is every file on a server that makes entities otherwise.
 */
final class ModelReader {

    /**
     * What a model is read from, taken at one instant.
     *
     * @param summonTexts the summon commands of its file as text, null when they are not all plain summons
     * @param options     the options of config.yml it is read with
     */
    record Source(String name, AbstractCustomBlock definition, @Nullable List<String[]> summonTexts, @Nullable CustomBlockConfigurationFile file, String options) {

        /**
         * What the file held and the options: a model read with the same is the same. Null when it cannot be told.
         */
        @Nullable
        String print() {
            return print(this.file, this.options);
        }

        @Nullable
        static String print(@Nullable CustomBlockConfigurationFile file, String options) {
            String content = file == null ? null : file.getFingerprint();
            return content == null ? null : content + options;
        }

        @Nullable
        private ConfigurationSection section(String path) {
            return this.file != null && this.file.get(path) instanceof ConfigurationSection section ? section : null;
        }

        private int viewDistance() {
            try {
                return this.file == null ? 0 : Math.round(CustomBlockYamlFile.viewDistance(this.file.get("display.view-distance")));
            } catch (IllegalArgumentException e) {
                // the block itself does not load with it
                return 0;
            }
        }

        private int viewHeight(String path) {
            try {
                return this.file == null ? -1 : CustomBlockYamlFile.viewHeight(this.file.get(path));
            } catch (IllegalArgumentException e) {
                return -1;
            }
        }
    }

    /**
     * What a reading gave.
     *
     * @param model      the model, null when there is none
     * @param written    the same with its animations as the file writes them, when some are still to smooth
     * @param unsmoothed the fingerprint of each of those, by its name
     * @param problems   what could not be read of it, one line each
     * @param nothing    why its commands draw nothing, when they do not
     * @param failure    what stopped the reading
     * @param inWorld    whether it can only be read on the server thread: nothing was
     */
    record Reading(@Nullable DisplayModel model, @Nullable DisplayModel written, Map<String, String> unsmoothed, List<String> problems, @Nullable String nothing,
                   @Nullable Throwable failure, boolean inWorld) {

        private static final Reading IN_WORLD = new Reading(null, null, Map.of(), List.of(), null, null, true);

        private static Reading failed(Throwable failure) {
            return new Reading(null, null, Map.of(), List.of(), null, failure, false);
        }
    }

    /**
     * A model to read: by a worker, or by whoever cannot wait for one.
     */
    final class Task implements Runnable {
        final Source source;
        private final Consumer<Task> finished;
        private final AtomicBoolean taken = new AtomicBoolean();
        private final CountDownLatch over = new CountDownLatch(1);
        private volatile Reading reading;

        private Task(Source source, Consumer<Task> finished) {
            this.source = source;
            this.finished = finished;
        }

        /**
         * Reads it, unless another thread does or did.
         */
        @Override
        public void run() {
            if (!this.taken.compareAndSet(false, true)) {
                return;
            }
            Reading read;
            try {
                read = read(this.source);
            } catch (Throwable e) {
                // whatever it is: the server thread may wait for this
                read = Reading.failed(e);
            }
            this.reading = read;
            this.over.countDown();
            this.finished.accept(this);
        }

        /**
         * What it gave: read on this thread when no worker has it yet, else once the one that has it is done.
         */
        Reading now() {
            run();
            boolean interrupted = false;
            while (true) {
                try {
                    this.over.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            return this.reading;
        }
    }

    /**
     * How soon a worker takes what it is given: what a chunk or a player waits for goes before the models read in advance.
     */
    static final int AT_ONCE = 0;
    static final int SOON = 1;
    static final int AHEAD = 2;
    /**
     * For a model that who asks for it reads: no worker is given it.
     */
    static final int BY_CALLER = -1;

    private record Job(int urgency, long order, Runnable work) implements Runnable, Comparable<Job> {

        @Override
        public void run() {
            this.work.run();
        }

        @Override
        public int compareTo(Job other) {
            int first = Integer.compare(this.urgency, other.urgency);
            return first != 0 ? first : Long.compare(this.order, other.order);
        }
    }

    private static final String CACHE_FILE = "animation-cache.txt";
    /**
     * How far above the build limit a model read in the world is summoned, out of everyone's sight.
     */
    private static final int READING_HEIGHT = 1000;
    private static final String SUMMON = "minecraft:summon ";

    private final BlockDisplayCreator plugin;
    private final NmsBridge nms;
    private final ThreadPoolExecutor workers;
    /**
     * Smooths the animations, one model at a time: it takes seconds for some, which nothing waits for.
     */
    private final ExecutorService smoother;
    private final AtomicLong order = new AtomicLong();
    /**
     * What {@link Curves} keeps of each animation, by block and animation: the fingerprint of the
     * animation it was worked out for, a tab, then the frames kept. Saved in {@link #CACHE_FILE}.
     */
    private final Map<String, String> smoothed = new ConcurrentHashMap<>();
    private final AtomicBoolean cacheChanged = new AtomicBoolean();
    private volatile Object displayType;
    private final World world = Bukkit.getWorlds().get(0);

    ModelReader(BlockDisplayCreator plugin, NmsBridge nms) {
        this.plugin = plugin;
        this.nms = nms;
        // enough to read all the models of a server in a second or two after a start, and none of the cores its worlds tick on
        int count = Math.max(1, Math.min(3, Runtime.getRuntime().availableProcessors() / 4));
        AtomicInteger number = new AtomicInteger();
        this.workers = new ThreadPoolExecutor(count, count, 30, TimeUnit.SECONDS, new PriorityBlockingQueue<>(),
                named(() -> "BlockDisplayCreator reader " + number.incrementAndGet()));
        this.workers.allowCoreThreadTimeOut(true);
        // a thread takes longer to start than what it is started for: not in the tick of the first chunks
        this.workers.prestartAllCoreThreads();
        this.smoother = Executors.newSingleThreadExecutor(named(() -> "BlockDisplayCreator animation optimiser"));
        loadCache();
    }

    private static ThreadFactory named(java.util.function.Supplier<String> name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name.get());
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        };
    }

    // ---------- Work off the server thread ----------

    int workers() {
        return this.workers.getCorePoolSize();
    }

    /**
     * Has a worker do something, unless the plugin is stopping.
     */
    void execute(int urgency, Runnable work) {
        try {
            this.workers.execute(new Job(urgency, this.order.getAndIncrement(), () -> {
                try {
                    work.run();
                } catch (RuntimeException | LinkageError | StackOverflowError e) {
                    this.plugin.getLogger().log(Level.WARNING, "Could not prepare what the players around custom blocks are sent", e);
                }
            }));
        } catch (RejectedExecutionException e) {
            // stopping
        }
    }

    /**
     * A model to read, for a worker (see {@link #execute}) or for who asks for it.
     *
     * @param finished told by the thread that read it once it is done
     */
    Task task(Source source, Consumer<Task> finished) {
        return new Task(source, finished);
    }

    /**
     * Has a model that waits for a worker read sooner than it was asked.
     */
    void hurry(Task task) {
        if (!task.taken.get()) {
            execute(AT_ONCE, task);
        }
    }

    void shutdown() {
        this.workers.shutdownNow();
        this.smoother.shutdownNow();
        saveCache();
    }

    // ---------- Reading ----------

    /**
     * The options of config.yml a model depends on, as they are now.
     */
    static String options() {
        return " " + BooleanConfigValue.ANIMATION_OPTIMISATION + ' ' + BooleanConfigValue.ANIMATION_EASING + ' ' + BooleanConfigValue.ANIMATION_FRAME_DELTAS
                + ' ' + BooleanConfigValue.LOOP_DISTANCE_FREEZE + ' ' + LongConfigValue.ANIMATION_PARTICLES_MAX;
    }

    private Reading read(Source source) {
        if (source.summonTexts() == null || !this.nms.canMake()) {
            return Reading.IN_WORLD;
        }
        List<DisplayModel.Element> elements = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        String refused = null;
        for (String[] text : source.summonTexts()) {
            Object nbt;
            try {
                nbt = this.nms.readNbt(asRun(text[1]));
            } catch (IllegalArgumentException e) {
                refused = e.getMessage();
                problems.add("a summon command is left out, the game does not read its data: " + refused);
                continue;
            }
            if (this.nms.asksServer(nbt)) {
                return Reading.IN_WORLD;
            }
            String type = text[0].substring(SUMMON.length());
            Entity root = this.nms.make(type, nbt);
            if (NmsBridge.made(root) < this.nms.written(nbt)) {
                // one of its entities is of a type this version does not know, or could not be made this once
                root = this.nms.make(type, nbt);
            }
            if (root instanceof Display display) {
                translate(source.definition(), display);
                DisplayModel.collect(this.nms, display, elements);
            }
        }
        return read(source, elements, source.summonTexts().size(), problems, refused);
    }

    /**
     * A command as the server runs it: spaces that follow each other are one, whatever their kind, in the texts it draws too. A real display
     * entity shows its text so.
     */
    static String asRun(String command) {
        StringBuilder run = new StringBuilder(command.length());
        boolean spaced = true;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            boolean space = Character.isWhitespace(c);
            if (!space) {
                run.append(c == '\u00A0' ? ' ' : c);
            } else if (!spaced) {
                run.append(' ');
            }
            spaced = space;
        }
        return run.toString().trim();
    }

    /**
     * What a model is, from the entities its commands create: worked out on any thread.
     */
    private Reading read(Source source, List<DisplayModel.Element> elements, int roots, List<String> problems, @Nullable String refused) {
        if (elements.isEmpty()) {
            return new Reading(null, null, Map.of(), problems, refused == null ? "" : ": " + refused, null, false);
        }
        return leavingOut(left -> {
            List<String> told = new ArrayList<>(problems);
            Reading reading = readWithout(left, source, elements, roots, told);
            left.forEach((name, failure) -> told.add("animation " + name + ": it is left out, it cannot be played (" + failure + ")"));
            return reading;
        });
    }

    /**
     * An animation that cannot be drawn.
     */
    static final class Unplayable extends RuntimeException {
        final String animation;

        Unplayable(String animation, RuntimeException cause) {
            super(cause);
            this.animation = animation;
        }
    }

    /**
     * Reads again without the animations that cannot be drawn, one after the other: the model is shown all the same.
     *
     * @param read is given those to leave out, with what is wrong with each
     */
    static <T> T leavingOut(java.util.function.Function<Map<String, Throwable>, T> read) {
        Map<String, Throwable> left = new LinkedHashMap<>();
        while (true) {
            try {
                return read.apply(left);
            } catch (Unplayable e) {
                if (left.put(e.animation, e.getCause()) != null) {
                    throw e;
                }
            }
        }
    }

    private Reading readWithout(Map<String, Throwable> left, Source source, List<DisplayModel.Element> elements, int roots, List<String> problems) {
        boolean animates = this.nms.canAnimate();
        ConfigurationSection animations = animates ? source.section("animations") : null;
        if (animations != null && !left.isEmpty()) {
            ConfigurationSection kept = new YamlConfiguration();
            for (String name : animations.getKeys(false)) {
                if (!left.containsKey(name)) {
                    kept.set(name, animations.get(name));
                }
            }
            animations = kept;
        }
        DisplayModel written = DisplayModel.read(this.nms, source.definition(), elements, roots, this::displayType, animations,
                animates ? source.section("look-at") : null, source.section("root-motion"), animates ? source.section("spin") : null, source.viewDistance(),
                source.viewHeight("display.view-above"), source.viewHeight("display.view-below"),
                source.file() == null ? List.of() : Condition.readAll(source.file().get("display.visible-if"), "display.visible-if", problems), problems);
        Map<String, String> unsmoothed = new LinkedHashMap<>();
        DisplayModel model = lightened(source.name(), written, unsmoothed).settle(this.nms, this.world);
        return new Reading(model, unsmoothed.isEmpty() ? null : written, unsmoothed, problems, null, null, false);
    }

    /**
     * Moves the entities of a model by the {@code display.translation} of its file.
     */
    private static void translate(AbstractCustomBlock definition, Display display) {
        DirectedVector translation = definition.getDisplaySummoner() instanceof TranslationVectorAdjustable adjustable ? adjustable.getTranslation() : null;
        if (translation == null) {
            return;
        }
        display.setTransformation(new TransformationBuilder(display).addTranslation(translation.clone()).build());
        for (Entity passenger : display.getPassengers()) {
            if (passenger instanceof Display child) {
                translate(definition, child);
            }
        }
    }

    /**
     * The entity type of a block display: that of the carrier of a model that moves as a whole.
     */
    private Object displayType() {
        Object type = this.displayType;
        if (type == null) {
            type = this.nms.type(this.nms.handle(this.nms.make("minecraft:block_display", this.nms.readNbt("{}"))));
            this.displayType = type;
        }
        return type;
    }

    /**
     * Reads a model on the server thread, by running its commands for an instant far above a chunk, which must be loaded with its
     * entities: for the files that cannot be read otherwise.
     */
    Reading readInWorld(Source source, Chunk chunk) {
        try {
            World world = chunk.getWorld();
            Location location = new Location(world, (chunk.getX() << 4) + 8.5, world.getMaxHeight() + READING_HEIGHT, (chunk.getZ() << 4) + 8.5);
            if (this.displayType == null) {
                BlockDisplay display = world.spawn(location, BlockDisplay.class, entity -> entity.setPersistent(false));
                this.displayType = this.nms.type(this.nms.handle(display));
                display.remove();
            }
            Interaction sender = world.spawn(location, Interaction.class);
            List<Display> displays;
            try {
                // its commands run now, to their end, even from inside another command (a placement, a reload)
                displays = this.nms.outsideCommand(() -> source.summonTexts() == null ? source.definition().spawnDisplay(location, sender, display -> true)
                        : summon(source, location, sender));
            } finally {
                sender.remove();
            }
            List<DisplayModel.Element> elements = new ArrayList<>();
            try {
                // a model made of several commands has several roots, created in the order of the commands
                displays.stream()
                        .filter(display -> display.getVehicle() == null)
                        .sorted(Comparator.comparingInt(Entity::getEntityId))
                        .forEach(root -> DisplayModel.collect(this.nms, root, elements));
            } finally {
                for (Display display : displays) {
                    display.getPassengers().forEach(Entity::remove);
                    display.remove();
                }
            }
            return read(source, elements, source.summonTexts() == null ? 1 : source.summonTexts().size(), new ArrayList<>(), null);
        } catch (RuntimeException | LinkageError e) {
            return Reading.failed(e);
        }
    }

    private List<Display> summon(Source source, Location location, Interaction sender) {
        World world = location.getWorld();
        String at = " " + location.getX() + " " + location.getY() + " " + location.getZ() + " ";
        TemporaryPermissions.with(this.plugin, sender, List.of(DefaultPermissions.Vanilla.Command.SUMMON), () -> SilentCommands.run(world, () -> {
            for (String[] text : source.summonTexts()) {
                Bukkit.dispatchCommand(sender, text[0] + at + text[1]);
            }
        }));
        List<Display> displays = new ArrayList<>();
        for (Entity entity : world.getNearbyEntities(location, 0.01, 0.01, 0.01, entity -> entity instanceof Display)) {
            displays.add((Display) entity);
        }
        displays.stream().filter(display -> display.getVehicle() == null).forEach(root -> translate(source.definition(), root));
        return displays;
    }

    // ---------- Smoothed animations ----------

    /**
     * The model with its animations smoothed (see {@link Curves}), as far as they are already worked out.
     *
     * @param missing receives the others: their name and their fingerprint
     */
    private DisplayModel lightened(String name, DisplayModel model, Map<String, String> missing) {
        if (!BooleanConfigValue.ANIMATION_OPTIMISATION || model.animations.isEmpty()) {
            return model;
        }
        Set<Integer> mixed = Curves.mixed(model.animations);
        boolean rootMixed = Curves.rootMixed(model.animations);
        List<DisplayAnimation> animations = new ArrayList<>(model.animations);
        boolean changed = false;
        for (int i = 0; i < animations.size(); i++) {
            DisplayAnimation animation = animations.get(i);
            if (!animation.optimisable) {
                continue;
            }
            String print = Curves.fingerprint(animation, model.elements, mixed, rootMixed);
            String cached = this.smoothed.get(name + '\t' + animation.name);
            if (cached == null || !cached.startsWith(print + '\t')) {
                missing.put(animation.name, print);
                continue;
            }
            List<CurveFitter.Fit> pieces = Curves.decode(cached.substring(print.length() + 1));
            if (pieces != null) {
                try {
                    animations.set(i, animation.with(pieces, model.elements, mixed, rootMixed, this.nms));
                    changed = true;
                } catch (RuntimeException e) {
                    this.plugin.getLogger().log(Level.WARNING, "Could not draw the curves of the animation " + animation.name + " of the custom block " + name
                            + ": it plays as written", e);
                }
            }
        }
        return changed ? model.withAnimations(animations, this.nms) : model;
    }

    /**
     * A model whose animations have been smoothed since it was read.
     *
     * @param before how many packets its animations send a viewer in one turn as its file writes them, and after
     */
    record Lighter(DisplayModel model, long before, long after) {
    }

    /**
     * Smooths the animations a reading left as they are written, off the server thread, after those asked before.
     *
     * @param done told there once it is done, unless they are better left as they are
     */
    void smooth(String name, Reading reading, Consumer<Lighter> done) {
        DisplayModel written = reading.written();
        if (written == null) {
            return;
        }
        try {
            this.smoother.execute(() -> {
                Set<Integer> mixed = Curves.mixed(written.animations);
                boolean rootMixed = Curves.rootMixed(written.animations);
                for (DisplayAnimation animation : written.animations) {
                    String print = reading.unsmoothed().get(animation.name);
                    if (print == null) {
                        continue;
                    }
                    String pieces;
                    try {
                        pieces = Curves.encode(Curves.fit(animation, written.elements, mixed, rootMixed));
                    } catch (RuntimeException e) {
                        this.plugin.getLogger().log(Level.WARNING, "Could not smooth the animation " + animation.name + " of the custom block " + name
                                + ": it plays as written", e);
                        pieces = "-";
                    }
                    this.smoothed.put(name + '\t' + animation.name, print + '\t' + pieces);
                }
                this.cacheChanged.set(true);
                DisplayModel lighter = lightened(name, written, new LinkedHashMap<>());
                if (lighter == written) {
                    return;
                }
                long before = 0;
                long after = 0;
                for (int i = 0; i < written.animations.size(); i++) {
                    before += Curves.updates(written.animations.get(i));
                    after += Curves.updates(lighter.animations.get(i));
                }
                try {
                    lighter.settle(this.nms, this.world);
                } catch (RuntimeException e) {
                    this.plugin.getLogger().log(Level.WARNING, "Could not smooth the animations of the custom block " + name + ": they play as written", e);
                    return;
                }
                done.accept(new Lighter(lighter, before, after));
            });
        } catch (RejectedExecutionException e) {
            // stopping
        }
    }

    private Path cachePath() {
        return this.plugin.getDataFolder().toPath().resolve(CACHE_FILE);
    }

    private void loadCache() {
        Path path = cachePath();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(path)) {
                String[] fields = line.split("\t", 4);
                if (fields.length == 4) {
                    this.smoothed.put(fields[0] + '\t' + fields[1], fields[2] + '\t' + fields[3]);
                }
            }
        } catch (IOException e) {
            this.plugin.getLogger().log(Level.WARNING, "Could not read " + CACHE_FILE, e);
        }
    }

    /**
     * Writes the smoothed animations when there are new ones, on the thread that calls.
     */
    void saveCache() {
        if (!this.cacheChanged.compareAndSet(true, false)) {
            return;
        }
        Path path = cachePath();
        List<String> lines = new ArrayList<>(this.smoothed.size() + 1);
        lines.add("# Animations smoothed by BlockDisplayCreator: block, animation, fingerprint, then for each set of parts the pieces of its curve (tick:ticks). Worked out again when a file changes; safe to delete.");
        this.smoothed.forEach((key, value) -> lines.add(key + '\t' + value));
        try {
            Files.createDirectories(path.getParent());
            Path temporary = path.resolveSibling(CACHE_FILE + ".tmp");
            Files.write(temporary, lines);
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            this.plugin.getLogger().log(Level.WARNING, "Could not write " + CACHE_FILE, e);
        }
    }
}
