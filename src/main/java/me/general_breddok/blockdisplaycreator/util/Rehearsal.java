package me.general_breddok.blockdisplaycreator.util;

import com.jeff_media.customblockdata.CustomBlockData;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.custom.block.ChunkData;
import me.general_breddok.blockdisplaycreator.custom.block.CustomBlockKey;
import me.general_breddok.blockdisplaycreator.custom.block.HoverNames;
import me.general_breddok.blockdisplaycreator.data.manager.PersistentDataTypes;
import me.general_breddok.blockdisplaycreator.island.IslandDecorations;
import me.general_breddok.blockdisplaycreator.listener.world.DisplayRepairListener;
import me.general_breddok.blockdisplaycreator.render.DisplayRenderer;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Interaction;
import org.bukkit.persistence.PersistentDataAdapterContext;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * What the server thread does of the first chunks that load and of the first player who comes, done beforehand on a thread apart while the
 * server starts. What is run for the first time is read from the jar and linked, about a millisecond for a class, then read step by step
 * until it has run a few hundred times: the chunks around the first player come by the dozen, all of it would fall in their ticks.
 */
public final class Rehearsal {

    /**
     * The packages whose classes the ticks and the chunks that load run.
     */
    private static final List<String> PACKAGES = Stream.of(DisplayRenderer.class, IslandDecorations.class, DisplayRepairListener.class, CustomBlockKey.class,
            PersistentDataTypes.class, CustomBlockData.class, Costs.class).map(type -> type.getPackageName().replace('.', '/') + '/').toList();
    /**
     * From about two hundred times on, the JVM compiles what it runs.
     */
    private static final int TIMES = 300;
    private static final int BLOCKS = 10;

    private Rehearsal() {
    }

    public static void start(BlockDisplayCreator plugin, File jar) {
        Thread thread = new Thread(() -> {
            loadClasses(jar);
            try {
                chunks(plugin);
            } catch (RuntimeException | LinkageError e) {
                // run for the first time by the first chunks, then
            }
        }, "BlockDisplayCreator rehearsal");
        thread.setDaemon(true);
        thread.start();
    }

    private static void loadClasses(File file) {
        try (JarFile jar = new JarFile(file)) {
            for (JarEntry entry : Collections.list(jar.entries())) {
                String path = entry.getName();
                if (!path.endsWith(".class") || PACKAGES.stream().noneMatch(path::startsWith)) {
                    continue;
                }
                try {
                    Class.forName(path.substring(0, path.length() - ".class".length()).replace('/', '.'), true, Rehearsal.class.getClassLoader());
                } catch (ClassNotFoundException | LinkageError e) {
                    // made for a plugin this server does not have
                }
            }
        } catch (IOException e) {
            // loaded as they are used
        }
    }

    /**
     * What is done of a chunk that loads and of its click boxes, with ones that stand nowhere.
     */
    private static void chunks(BlockDisplayCreator plugin) {
        DisplayRenderer renderer = plugin.getDisplayRenderer();
        String name = "rehearsal";
        Interaction box = renderer == null ? null : renderer.clickBoxOfNoWorld(name);
        if (box == null) {
            return;
        }
        PersistentDataContainer held = box.getPersistentDataContainer();
        held.set(CustomBlockKey.NAME, PersistentDataType.STRING, name);
        held.set(CustomBlockKey.INTERACTION_IDENTIFIER, PersistentDataType.STRING, name);
        PersistentDataAdapterContext context = held.getAdapterContext();
        PersistentDataContainer chunk = context.newPersistentDataContainer();
        for (int i = 0; i < BLOCKS; i++) {
            // without a name: they are read, then taken for the data of something else
            PersistentDataContainer block = context.newPersistentDataContainer();
            block.set(CustomBlockKey.INTERACTION_UUID, PersistentDataTypes.UUID_ARRAY, new UUID[]{UUID.randomUUID(), box.getUniqueId()});
            chunk.set(new NamespacedKey(plugin, "x1y0z" + i), PersistentDataType.TAG_CONTAINER, block);
        }
        CustomBlockKey.DataHolder holder = CustomBlockKey.holder(box);
        holder.setLocation(box.getLocation());
        for (int i = 0; i < TIMES; i++) {
            DisplayRepairListener.listed(chunk, CustomBlockKey.INTERACTION_UUID).contains(box.getUniqueId().toString());
            holder.getLocation();
            box.setCustomName(name);
            HoverNames.applyToClickBox(box);
            renderer.rehearse(chunk);
            renderer.rehearse(Integer.toString(i));
            ChunkData.has(chunk, 1, 0, i % BLOCKS);
        }
    }
}
