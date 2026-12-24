package me.general_breddok.blockdisplaycreator.file.config.loader;

import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;

import java.util.List;

public interface CustomBlockConfigurationFile {
    AbstractCustomBlock getAbstractCustomBlock();

    void set(String key, Object value);

    Object get(String key);

    String getName();

    String getPath();

    void reload();

    /**
     * What does nothing in the file, or was left aside, found when its block was last read: one line each.
     */
    List<String> getWarnings();
}
