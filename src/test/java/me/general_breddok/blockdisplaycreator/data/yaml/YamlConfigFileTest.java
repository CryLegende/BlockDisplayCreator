package me.general_breddok.blockdisplaycreator.data.yaml;

import me.general_breddok.blockdisplaycreator.file.exception.InvalidFileFormatException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class YamlConfigFileTest {

    @TempDir
    Path folder;

    private final List<String> problems = new ArrayList<>();

    private static InputStream text(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private Path write(String name, String text) throws IOException {
        return Files.writeString(this.folder.resolve(name), text);
    }

    @Test
    void aFileIsCreatedFromItsDefaults() throws IOException {
        Path path = this.folder.resolve("sub/config.yml");
        YamlConfigFile file = YamlConfigFile.withDefaults(path, text("#What it does\nlimit: 5\n"), this.problems::add);
        assertEquals(5, file.getInt("limit"));
        assertTrue(Files.readString(path).contains("# What it does"));
        assertTrue(this.problems.isEmpty());
    }

    @Test
    void missingKeysAreAddedAndTheOthersKept() throws IOException {
        Path path = write("config.yml", "limit: 9\nown: mine\n");
        YamlConfigFile file = YamlConfigFile.withDefaults(path, text("limit: 5\ngizmo:\n  size: 2\n  open: true\n"), this.problems::add);
        assertEquals(9, file.getInt("limit"));
        assertEquals("mine", file.getString("own"));
        assertEquals(2, file.getInt("gizmo.size"));
        YamlConfiguration written = YamlConfiguration.loadConfiguration(path.toFile());
        assertEquals(9, written.getInt("limit"));
        assertEquals(2, written.getInt("gizmo.size"));
        assertTrue(written.getBoolean("gizmo.open"));
    }

    @Test
    void aCommentBesideAValueIsNotTheValue() throws IOException {
        Path path = write("config.yml", "limit: 9\n");
        YamlConfigFile file = YamlConfigFile.withDefaults(path, text("limit: 5 #how many\n"), this.problems::add);
        assertEquals(9, file.get("limit"));
        assertEquals(List.of("how many"), file.getInlineComments("limit"));
    }

    @Test
    void aFileWithNothingToAddIsNotWrittenAgain() throws IOException {
        String defaults = "#What it does\n#on two lines\nlimit: 5\n\n#A section\ngizmo:\n  #Inside\n  size: 2\n  names:\n  - a\n  - b\n";
        Path path = this.folder.resolve("config.yml");
        YamlConfigFile.withDefaults(path, text(defaults), this.problems::add);
        String first = Files.readString(path);
        Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.fromMillis(1_000_000));
        YamlConfigFile.withDefaults(path, text(defaults), this.problems::add);
        assertEquals(first, Files.readString(path));
        assertEquals(1_000_000, Files.getLastModifiedTime(path).toMillis());
    }

    @Test
    void theFilesOfTheJarAreStableOnceWritten() throws IOException {
        for (String name : List.of("config.yml", "messages.yml", "custom-blocks/barrel.yml")) {
            Path path = this.folder.resolve(name);
            YamlConfigFile.withDefaults(path, getClass().getResourceAsStream("/" + name), this.problems::add);
            Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.fromMillis(1_000_000));
            YamlConfigFile.withDefaults(path, getClass().getResourceAsStream("/" + name), this.problems::add);
            assertEquals(1_000_000, Files.getLastModifiedTime(path).toMillis(), name);
        }
        assertTrue(this.problems.isEmpty());
    }

    @Test
    void anInvalidFileIsLeftAsItIs() throws IOException {
        String broken = "limit: 9\nplace: [\nother: 1\n";
        Path path = write("config.yml", broken);
        YamlConfigFile file = YamlConfigFile.withDefaults(path, text("limit: 5\n"), this.problems::add);
        assertEquals(5, file.getInt("limit"));
        assertEquals(broken, Files.readString(path));
        assertEquals(1, this.problems.size());
        assertTrue(this.problems.get(0).startsWith("line "), this.problems.get(0));

        // corrected, it is read again
        Files.writeString(path, "limit: 9\n");
        file.reload();
        assertEquals(9, file.getInt("limit"));
    }

    @Test
    void aReloadThatFailsKeepsWhatWasRead() throws IOException {
        Path path = write("config.yml", "limit: 9\n");
        YamlConfigFile file = new YamlConfigFile(path);
        Files.writeString(path, "limit: 'nine\n");
        InvalidFileFormatException e = assertThrows(InvalidFileFormatException.class, file::reload);
        assertTrue(e.getMessage().startsWith("line "), e.getMessage());
        assertEquals(9, file.getInt("limit"));
    }

    @Test
    void theProblemNamesTheLastPlaceAndWhatWasExpectedThere() {
        assertEquals("line 15: expected ',' or ']', but got :", YamlConfigFile.problem("""
                while parsing a flow sequence
                 in 'reader', line 12, column 7:
                    item: [
                          ^
                expected ',' or ']', but got :
                 in 'reader', line 15, column 7:
                      name: 'x'
                          ^
                """));
        assertEquals("line 5: mapping values are not allowed here", YamlConfigFile.problem("mapping values are not allowed here\n in 'reader', line 5, column 12:\n    a: b: c\n"));
        assertEquals("Top level is not a Map.", YamlConfigFile.problem("Top level is not a Map."));
    }

    @Test
    void whatIsReadIsWhatBukkitReads() throws IOException {
        String text = "#Head\n\n#One\na: 1\nb:\n  c: 'it''s'\n  #Two\n  d:\n  - 1\n  - {x: 1, y: [2, 3]}\n  - text\n  e: {} #none\nf: 1.5\ng: true\nh: \"&cHello\\nworld\"\n1: number\n";
        Path path = write("block.yml", text);
        YamlConfiguration bukkit = YamlConfiguration.loadConfiguration(path.toFile());
        YamlConfigFile file = new YamlConfigFile(path);
        assertEquals(bukkit.getKeys(true), file.getKeys(true));
        for (String key : bukkit.getKeys(true)) {
            if (!bukkit.isConfigurationSection(key)) {
                assertEquals(bukkit.get(key), file.get(key), key);
            }
            assertEquals(bukkit.getComments(key), file.getComments(key), key);
            assertEquals(bukkit.getInlineComments(key), file.getInlineComments(key), key);
        }
        file.save();
        assertEquals(bukkit.saveToString(), Files.readString(path));
    }

    @Test
    void aLongTextStaysOnOneLine() throws IOException {
        String message = "word ".repeat(60).strip();
        Path path = this.folder.resolve("messages.yml");
        YamlConfigFile.withDefaults(path, text("message: \"" + message + "\"\n"), this.problems::add);
        assertEquals("message: " + message, Files.readString(path).strip());
    }
}
