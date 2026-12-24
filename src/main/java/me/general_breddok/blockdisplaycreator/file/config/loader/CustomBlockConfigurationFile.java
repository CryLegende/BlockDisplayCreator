package me.general_breddok.blockdisplaycreator.file.config.loader;

import me.general_breddok.blockdisplaycreator.custom.block.AbstractCustomBlock;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public interface CustomBlockConfigurationFile {
    AbstractCustomBlock getAbstractCustomBlock();

    void set(String key, Object value);

    Object get(String key);

    String getName();

    String getPath();

    void reload();

    /**
     * The same text for the same content of the file, null when it was changed from the code since it was read.
     */
    @Nullable
    String getFingerprint();

    /**
     * What does nothing in the file, or was left aside, found when its block was last read: one line each.
     */
    List<String> getWarnings();
}
