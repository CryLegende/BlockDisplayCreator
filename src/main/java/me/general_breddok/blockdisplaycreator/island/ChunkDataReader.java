package me.general_breddok.blockdisplaycreator.island;

import org.bukkit.World;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * Reads the custom blocks a chunk holds from its saved data, without loading the chunk into its world: the server's
 * own region file reader ({@code ChunkMap#read}, Mojang names, the server is Paper) reads it on its input/output
 * threads, the data of the chunk is looked into there, and the main thread does nothing but ask. Neither its blocks nor
 * its entities are loaded, no plugin sees a chunk load.
 * <p>
 * A chunk being saved is read as it is being written. Its custom blocks are those of the data of the chunk
 * ({@code ChunkBukkitValues}), one compound per block, keyed {@code blockdisplaycreator:x<x>y<y>z<z>} as CustomBlockData
 * writes them.
 */
final class ChunkDataReader {

    private static final String CHUNK_VALUES = "ChunkBukkitValues";

    private final String blockPrefix;
    private final Pattern blockKey;
    private final String nameKey;
    private Method handle;
    private Method chunkSource;
    private Field chunkMap;
    private Method read;
    private Constructor<?> chunkPos;
    private Method getCompound;
    private Method keySet;
    private Method getString;
    private volatile boolean resolved;

    /**
     * @param namespace the namespace of the plugin's keys ({@code blockdisplaycreator})
     * @param nameKey   the key of the name of a custom block in its compound
     *                  ({@code blockdisplaycreator:custom-block-material})
     */
    ChunkDataReader(String namespace, String nameKey) {
        this.blockPrefix = namespace + ":";
        this.blockKey = Pattern.compile(Pattern.quote(namespace) + ":x\\d+y-?\\d+z\\d+");
        this.nameKey = nameKey;
    }

    /**
     * Finds what it needs on the server of this world.
     *
     * @throws ReflectiveOperationException when the server has no such reader (not Paper, or another version)
     */
    private synchronized void resolve(World world) throws ReflectiveOperationException {
        if (this.resolved) {
            return;
        }
        this.handle = world.getClass().getMethod("getHandle");
        Object level = this.handle.invoke(world);
        this.chunkSource = level.getClass().getMethod("getChunkSource");
        Object source = this.chunkSource.invoke(level);
        this.chunkMap = source.getClass().getField("chunkMap");
        Object map = this.chunkMap.get(source);
        ClassLoader loader = level.getClass().getClassLoader();
        Class<?> position = Class.forName("net.minecraft.world.level.ChunkPos", false, loader);
        this.chunkPos = position.getConstructor(int.class, int.class);
        this.read = map.getClass().getMethod("read", position);
        if (!CompletableFuture.class.isAssignableFrom(this.read.getReturnType())) {
            throw new NoSuchMethodException("ChunkMap#read does not give a CompletableFuture");
        }
        Class<?> compound = Class.forName("net.minecraft.nbt.CompoundTag", false, loader);
        this.getCompound = compound.getMethod("getCompound", String.class);
        this.keySet = compound.getMethod("keySet");
        this.getString = compound.getMethod("getString", String.class);
        this.resolved = true;
    }

    /**
     * Checks the server has what this reader needs, on a world of it.
     *
     * @return null when it does, otherwise why not
     */
    @Nullable
    String check(World world) {
        try {
            resolve(world);
            return null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return e.toString();
        }
    }

    /**
     * The custom blocks of a chunk, by name, read off the main thread; completes with null when nothing is saved there.
     */
    CompletableFuture<DecorationTally> read(World world, int chunkX, int chunkZ) {
        CompletableFuture<?> data;
        try {
            resolve(world);
            Object source = this.chunkSource.invoke(this.handle.invoke(world));
            data = (CompletableFuture<?>) this.read.invoke(this.chunkMap.get(source), this.chunkPos.newInstance(chunkX, chunkZ));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return CompletableFuture.failedFuture(e);
        }
        return data.thenApply(result -> {
            Object tag = unwrap(result);
            if (tag == null) {
                return null;
            }
            try {
                return tally(tag);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private DecorationTally tally(Object chunk) throws ReflectiveOperationException {
        Object values = unwrap(this.getCompound.invoke(chunk, CHUNK_VALUES));
        if (values == null) {
            return DecorationTally.EMPTY;
        }
        Map<String, Integer> names = new HashMap<>();
        for (Object key : (Set<?>) this.keySet.invoke(values)) {
            String text = String.valueOf(key);
            if (!text.startsWith(this.blockPrefix) || !this.blockKey.matcher(text).matches()) {
                continue;
            }
            Object block = unwrap(this.getCompound.invoke(values, text));
            Object name = block == null ? null : unwrap(this.getString.invoke(block, this.nameKey));
            if (name != null && !String.valueOf(name).isEmpty()) {
                names.merge(String.valueOf(name), 1, Integer::sum);
            }
        }
        return DecorationTally.of(names);
    }

    /**
     * Newer servers answer an Optional where older ones answered the value or null.
     */
    @Nullable
    private static Object unwrap(@Nullable Object value) {
        return value instanceof Optional<?> optional ? optional.orElse(null) : value;
    }
}
