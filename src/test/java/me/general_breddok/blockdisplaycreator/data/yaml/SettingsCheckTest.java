package me.general_breddok.blockdisplaycreator.data.yaml;

import com.google.common.reflect.TypeToken;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SettingsCheckTest {

    @TempDir
    Path folder;

    private static YamlConfiguration yaml(String text) {
        YamlConfiguration yaml = new YamlConfiguration();
        assertDoesNotThrow(() -> yaml.loadFromString(text));
        return yaml;
    }

    private static final YamlConfiguration DEFAULTS = yaml("place: true\nlimit: -1\ncolor: '#FFFFFF'\nsection:\n  size: 1.5\n  names:\n  - a\n");

    @Test
    void whatIsOfTheRightKindIsNotTold() {
        assertEquals(List.of(), SettingsCheck.problems(DEFAULTS, DEFAULTS));
        assertEquals(List.of(), SettingsCheck.problems(yaml("place: non\nlimit: '1500'\ncolor: 5\nsection:\n  size: 2\n  names: b\n"), DEFAULTS));
        // a key left out has its default
        assertEquals(List.of(), SettingsCheck.problems(yaml("limit: 3\n"), DEFAULTS));
    }

    @Test
    void whatIsNotIsNamed() {
        assertEquals(List.of("place: \"perhaps\" is not true or false", "limit: \"many\" is not a number", "section: \"5\" is not a section, with its own keys under it"),
                SettingsCheck.problems(yaml("place: perhaps\nlimit: many\nsection: 5\n"), DEFAULTS));
        assertEquals(List.of("color: a section is not a text"), SettingsCheck.problems(yaml("color:\n  red: 5\n"), DEFAULTS));
    }

    @Test
    void anUnknownOptionIsNamedOnce() {
        assertEquals(List.of("plcae: this option does not exist", "section.sise: this option does not exist"),
                SettingsCheck.unknownKeys(yaml("plcae:\n  a: 1\n  b: 2\nsection:\n  sise: 1\n  own:\n    x: 1\n"), DEFAULTS, "section.own").stream()
                        .filter(line -> !line.startsWith("section.own")).toList());
        assertEquals(List.of(), SettingsCheck.unknownKeys(DEFAULTS, DEFAULTS));
    }

    @Test
    void theConfigurationOfTheJarHasNothingWrong() throws IOException {
        for (String name : List.of("config.yml", "messages.yml")) {
            YamlConfiguration jar;
            try (InputStreamReader reader = new InputStreamReader(getClass().getResourceAsStream("/" + name), StandardCharsets.UTF_8)) {
                jar = YamlConfiguration.loadConfiguration(reader);
            }
            assertFalse(jar.getKeys(true).isEmpty(), name);
            assertEquals(List.of(), SettingsCheck.problems(jar, jar), name);
        }
    }

    @Test
    void yesAndNoAreReadInFrenchToo() {
        assertEquals(true, Booleans.of("oui"));
        assertEquals(false, Booleans.of(" NON "));
        assertEquals(false, Booleans.of("false"));
        assertEquals(true, Booleans.of(true));
        assertNull(Booleans.of("peut-être"));
        assertNull(Booleans.of(null));
        assertNull(Booleans.of(1));
        assertTrue(Booleans.of("peut-être", true));
        assertFalse(Booleans.of(null, false));
    }

    @Test
    void aValueOfAnotherKindKeepsTheLastGoodOne() throws IOException {
        Path path = Files.writeString(this.folder.resolve("config.yml"), "place: non\nlimit: '1500'\n");
        YamlConfigFile file = new YamlConfigFile(path);
        Map<String, Object> lastGood = new HashMap<>();
        assertEquals(false, new SettingsData<>(file, TypeToken.of(Boolean.class), lastGood).get("place", true));

        Files.writeString(path, "place: perhaps\n");
        file.reload();
        assertEquals(false, new SettingsData<>(file, TypeToken.of(Boolean.class), lastGood).get("place", true));
        // never good yet: the default
        assertEquals(true, new SettingsData<>(file, TypeToken.of(Boolean.class), new HashMap<>()).get("place", true));

        Files.writeString(path, "other: 1\n");
        file.reload();
        assertEquals(true, new SettingsData<>(file, TypeToken.of(Boolean.class), lastGood).get("place", true));
    }
}
