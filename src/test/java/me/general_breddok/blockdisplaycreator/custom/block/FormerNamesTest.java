package me.general_breddok.blockdisplaycreator.custom.block;

import me.general_breddok.blockdisplaycreator.command.BlockNameSuggestions;
import me.general_breddok.blockdisplaycreator.island.DecorationTally;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What still says the name a file had is read as the name it has now.
 */
class FormerNamesTest {

    @TempDir
    Path folder;

    @AfterEach
    void forget() {
        FormerNames.use(FormerNames.Names.NONE);
    }

    private FormerNames.Names read(String text, Set<String> files, List<String> problems) throws IOException {
        Files.writeString(this.folder.resolve(FormerNames.FILE), text);
        Map<String, String> lines = FormerNames.read(this.folder, problems);
        assertNotNull(lines);
        return FormerNames.resolved(lines, files, problems);
    }

    @Test
    void aNameLeadsToTheLastOne() throws IOException {
        List<String> problems = new ArrayList<>();
        FormerNames.Names names = read("# a comment\n1_Capybara: capybara\ncapybara: creature_capybara\n4_CB12: 'nourriture_la_cb12'\nADMIN_gold.1: spawn_or_1\n",
                Set.of("creature_capybara", "nourriture_la_cb12", "spawn_or_1"), problems);
        assertEquals(List.of(), problems);
        assertEquals(Map.of("1_Capybara", "creature_capybara", "capybara", "creature_capybara", "4_CB12", "nourriture_la_cb12", "ADMIN_gold.1", "spawn_or_1"), names.now());

        FormerNames.use(names);
        assertEquals("creature_capybara", FormerNames.now("1_Capybara"));
        assertEquals("creature_capybara", FormerNames.now("creature_capybara"));
        assertEquals("unknown", FormerNames.now("unknown"));
        assertNull(FormerNames.now(null));
        assertTrue(FormerNames.isFormer("capybara"));
        assertFalse(FormerNames.isFormer("creature_capybara"));

        // an item keeps the first name, asked by any of them
        for (String name : List.of("1_Capybara", "capybara", "creature_capybara")) {
            assertEquals("1_Capybara", FormerNames.given(name));
        }
        assertEquals("barrel", FormerNames.given("barrel"));
    }

    @Test
    void whatCannotBeUsedIsTold() throws IOException {
        List<String> problems = new ArrayList<>();
        FormerNames.Names names = read("Frog: grenouille\na: b\nb: a\ngone: nothing\n", Set.of("Frog", "grenouille"), problems);
        // Frog is again the name of a file: that file is meant
        assertEquals(Map.of("gone", "nothing"), names.now());
        assertEquals(Map.of("nothing", "gone"), names.given());
        assertEquals(4, problems.size(), problems.toString());

        problems.clear();
        Files.writeString(this.folder.resolve(FormerNames.FILE), "a: [\n");
        assertNull(FormerNames.read(this.folder, problems));
        assertEquals(1, problems.size());
        Files.delete(this.folder.resolve(FormerNames.FILE));
        assertEquals(Map.of(), FormerNames.read(this.folder, problems));
    }

    private FormerNames.Names written(String file) {
        List<String> problems = new ArrayList<>();
        FormerNames.Names names = FormerNames.resolved(FormerNames.read(this.folder, problems), Set.of(file), problems);
        assertEquals(List.of(), problems);
        return names;
    }

    @Test
    void aRenamedFileIsWrittenDown() throws IOException {
        FormerNames.add(this.folder, "P_mario", "peluche_mario");
        FormerNames.add(this.folder, "peluche_mario", "peluche_plombier");
        FormerNames.Names names = written("peluche_plombier");
        assertEquals(Map.of("P_mario", "peluche_plombier", "peluche_mario", "peluche_plombier"), names.now());
        assertEquals(Map.of("peluche_plombier", "P_mario"), names.given());

        // it takes back a name it had, then the first one: the items never change
        FormerNames.add(this.folder, "peluche_plombier", "peluche_mario");
        names = written("peluche_mario");
        assertEquals(Map.of("P_mario", "peluche_mario", "peluche_plombier", "peluche_mario"), names.now());
        assertEquals(Map.of("peluche_mario", "P_mario"), names.given());
        FormerNames.add(this.folder, "peluche_mario", "P_mario");
        names = written("P_mario");
        assertEquals(Map.of("peluche_mario", "P_mario", "peluche_plombier", "P_mario"), names.now());
        assertEquals(Map.of("P_mario", "P_mario"), names.given());
        assertTrue(Files.readString(this.folder.resolve(FormerNames.FILE)).startsWith("# "));
    }

    @Test
    void aNameNeverHasTwoLines() throws IOException {
        // renamed, renamed back, renamed again
        Files.writeString(this.folder.resolve(FormerNames.FILE), "# a comment\n'4_CB12': nourriture_la_cb12\n");
        FormerNames.add(this.folder, "casino_machine", "casino_essai");
        FormerNames.add(this.folder, "casino_essai", "casino_machine");
        FormerNames.add(this.folder, "casino_machine", "casino_essai");
        assertEquals(List.of("# a comment", "casino_machine: casino_essai", "'4_CB12': nourriture_la_cb12"), Files.readAllLines(this.folder.resolve(FormerNames.FILE)));

        // through two other names, back to the first one, then to a new one: the items keep the first
        FormerNames.add(this.folder, "casino_essai", "casino_b");
        FormerNames.add(this.folder, "casino_b", "casino_machine");
        FormerNames.add(this.folder, "casino_machine", "casino_c");
        FormerNames.add(this.folder, "nourriture_la_cb12", "nourriture_cb12");
        List<String> written = Files.readAllLines(this.folder.resolve(FormerNames.FILE));
        assertEquals(written.size(), written.stream().map(line -> line.replaceAll("['\"]|:.*", "")).distinct().count(), written.toString());
        List<String> problems = new ArrayList<>();
        FormerNames.use(FormerNames.resolved(FormerNames.read(this.folder, problems), Set.of("casino_c", "nourriture_cb12"), problems));
        assertEquals(List.of(), problems);
        for (String name : List.of("casino_machine", "casino_essai", "casino_b", "casino_c")) {
            assertEquals("casino_c", FormerNames.now(name));
            assertEquals("casino_machine", FormerNames.given(name));
        }
        assertEquals("nourriture_cb12", FormerNames.now("4_CB12"));
        assertEquals("4_CB12", FormerNames.given("nourriture_cb12"));
    }

    @Test
    void blocksAreCountedUnderTheNameOfToday() {
        DecorationTally before = DecorationTally.of(Map.of("P_mario", 2, "peluche_mario", 1, "barrel", 1));
        FormerNames.use(FormerNames.resolved(Map.of("P_mario", "peluche_mario"), null, new ArrayList<>()));
        assertEquals(Map.of("peluche_mario", 3, "barrel", 1), counts(before.renamed()));
        assertEquals(Map.of("peluche_mario", 3, "barrel", 1), counts(DecorationTally.decode("P_mario=2,barrel=1,peluche_mario=1")));
        assertEquals(2, before.renamed().plus("P_mario", -1).count("peluche_mario"));
        assertSame(DecorationTally.UNKNOWN, DecorationTally.UNKNOWN.renamed());
        DecorationTally now = before.renamed();
        assertSame(now, now.renamed());
    }

    private static Map<String, Integer> counts(DecorationTally tally) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        tally.names().forEach(name -> counts.put(name, tally.count(name)));
        return counts;
    }

    @Test
    void aNameIsFoundByAnyOfItsWords() {
        List<String> found = new ArrayList<>();
        BlockNameSuggestions.of("Mo", List.of("spawn_moulin", "moto", "barrel"), found);
        assertEquals(List.of("moto", "spawn_moulin"), found);
    }
}
