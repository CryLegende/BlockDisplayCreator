package me.general_breddok.blockdisplaycreator.custom.block;

import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * The data of the custom blocks of a chunk, read as a whole. {@code CustomBlockData} is made for one block: it copies all it holds
 * whenever it is opened, and a chunk full of decorations is read each time it loads.
 * <p>
 * A copy of the data of a chunk costs nothing whatever it holds, and is read on any thread: what a chunk holds is replaced when
 * it changes, never altered.
 */
public final class ChunkData {

    /**
     * A chunk keeps the data of its blocks under the name of the plugin and where they stand in it: blockdisplaycreator:x4y65z12.
     */
    private static final String NAMESPACE = BlockDisplayCreator.getInstance().getName().toLowerCase(Locale.ROOT);
    private static final String PREFIX = NAMESPACE + ":";

    /**
     * Copies all a container holds into another at once, null on a server without it.
     */
    @Nullable
    private static final Method COPY = method(PersistentDataContainer.class, "copyTo", PersistentDataContainer.class, boolean.class);

    private ChunkData() {
    }

    @Nullable
    private static Method method(Class<?> type, String name, Class<?>... takes) {
        try {
            return type.getMethod(name, takes);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    /**
     * A copy of the data of a chunk, for another thread to read.
     */
    @NotNull
    public static PersistentDataContainer copy(@NotNull PersistentDataContainer chunk) {
        PersistentDataContainer copy = chunk.getAdapterContext().newPersistentDataContainer();
        if (COPY != null) {
            try {
                COPY.invoke(chunk, copy, true);
                return copy;
            } catch (ReflectiveOperationException e) {
                // one by one
            }
        }
        for (NamespacedKey key : chunk.getKeys()) {
            if (key.getNamespace().equals(NAMESPACE) && chunk.has(key, PersistentDataType.TAG_CONTAINER)) {
                copy.set(key, PersistentDataType.TAG_CONTAINER, chunk.get(key, PersistentDataType.TAG_CONTAINER));
            }
        }
        return copy;
    }

    /**
     * Whether a chunk holds data for a block.
     */
    public static boolean has(@NotNull PersistentDataContainer chunk, int x, int y, int z) {
        return chunk.has(new NamespacedKey(NAMESPACE, "x" + (x & 0xF) + "y" + y + "z" + (z & 0xF)), PersistentDataType.TAG_CONTAINER);
    }

    /**
     * The custom blocks of a chunk, from its data or a copy of it: on any thread for a copy. One whose data cannot be read is left
     * out, and told.
     *
     * @param minY the lowest height a block may stand at, in the world of the chunk
     * @param maxY the height above the highest
     */
    @NotNull
    public static List<StoredBlock> read(@NotNull PersistentDataContainer chunk, int chunkX, int chunkZ, int minY, int maxY, @NotNull BiConsumer<String, RuntimeException> problem) {
        List<StoredBlock> blocks = new ArrayList<>();
        for (NamespacedKey key : chunk.getKeys()) {
            if (!key.getNamespace().equals(NAMESPACE)) {
                continue;
            }
            int[] at = StoredBlock.position(key.getKey());
            if (at == null || at[1] < minY || at[1] >= maxY) {
                continue;
            }
            try {
                blocks.add(StoredBlock.of((chunkX << 4) + at[0], at[1], (chunkZ << 4) + at[2], chunk.get(key, PersistentDataType.TAG_CONTAINER)));
            } catch (RuntimeException e) {
                problem.accept(((chunkX << 4) + at[0]) + " " + at[1] + " " + ((chunkZ << 4) + at[2]), e);
            }
        }
        return blocks;
    }

    // ---------- One value of every block ----------

    /**
     * What the server keeps a container in, by its own names: the name of a block is then read where it lies. Null on a server that
     * names it otherwise, where each container is opened.
     */
    private record Raw(Method all, Method get, Method text) {

        @Nullable
        static Raw of(Object container) {
            try {
                Method all = container.getClass().getMethod("getRaw");
                Class<?> compound = Class.forName("net.minecraft.nbt.CompoundTag", true, container.getClass().getClassLoader());
                Class<?> tag = Class.forName("net.minecraft.nbt.Tag", true, container.getClass().getClassLoader());
                return new Raw(all, compound.getMethod("get", String.class), tag.getMethod("asString"));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return null;
            }
        }

        @Nullable
        String text(Object compound, String key) throws ReflectiveOperationException {
            Object value = this.get.getDeclaringClass().isInstance(compound) ? this.get.invoke(compound, key) : null;
            return value != null && this.text.invoke(value) instanceof Optional<?> text ? (String) text.orElse(null) : null;
        }
    }

    @Nullable
    private static volatile Raw raw;
    private static volatile boolean rawSought;

    @Nullable
    private static Raw raw(PersistentDataContainer chunk) {
        if (!rawSought) {
            raw = Raw.of(chunk);
            rawSought = true;
        }
        return raw;
    }

    /**
     * Whether a chunk holds data of custom blocks: most of those that hold data hold that of other plugins.
     */
    public static boolean holdsBlocks(@NotNull PersistentDataContainer chunk) {
        if (chunk.isEmpty()) {
            return false;
        }
        Raw direct = raw(chunk);
        if (direct != null) {
            try {
                for (Object key : ((Map<?, ?>) direct.all().invoke(chunk)).keySet()) {
                    if (((String) key).startsWith(PREFIX)) {
                        return true;
                    }
                }
                return false;
            } catch (ReflectiveOperationException | ClassCastException e) {
                raw = null;
            }
        }
        for (NamespacedKey key : chunk.getKeys()) {
            if (key.getNamespace().equals(NAMESPACE)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gives a text of the data of each custom block of a chunk that has it: its name, the entities it lists.
     *
     * @param to receives the key of the block (x4y65z12) and the text
     */
    public static void forEach(@NotNull PersistentDataContainer chunk, @NotNull NamespacedKey wanted, @NotNull BiConsumer<String, String> to) {
        if (chunk.isEmpty()) {
            return;
        }
        Raw direct = raw(chunk);
        if (direct != null) {
            try {
                String name = wanted.toString();
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) direct.all().invoke(chunk)).entrySet()) {
                    String key = (String) entry.getKey();
                    String text = key.startsWith(PREFIX) ? direct.text(entry.getValue(), name) : null;
                    if (text != null) {
                        to.accept(key.substring(PREFIX.length()), text);
                    }
                }
                return;
            } catch (ReflectiveOperationException | ClassCastException e) {
                raw = null;
            }
        }
        for (NamespacedKey key : chunk.getKeys()) {
            if (key.getNamespace().equals(NAMESPACE)) {
                PersistentDataContainer block = chunk.get(key, PersistentDataType.TAG_CONTAINER);
                String text = block == null ? null : block.get(wanted, PersistentDataType.STRING);
                if (text != null) {
                    to.accept(key.getKey(), text);
                }
            }
        }
    }

    /**
     * The names of the custom blocks of a chunk, one for each block, from its data.
     */
    @NotNull
    public static List<String> names(@NotNull PersistentDataContainer chunk) {
        List<String> names = new ArrayList<>();
        forEach(chunk, CustomBlockKey.NAME, (key, name) -> {
            if (StoredBlock.position(key) != null) {
                names.add(FormerNames.now(name));
            }
        });
        return names;
    }

    /**
     * Erases the data of every custom block of a loaded chunk.
     */
    public static void clear(@NotNull PersistentDataContainer chunk) {
        List<String> keys = new ArrayList<>();
        forEach(chunk, CustomBlockKey.NAME, (key, name) -> keys.add(key));
        for (String key : keys) {
            chunk.remove(new NamespacedKey(NAMESPACE, key));
        }
    }
}
