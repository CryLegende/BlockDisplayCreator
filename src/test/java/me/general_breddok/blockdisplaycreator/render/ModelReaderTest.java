package me.general_breddok.blockdisplaycreator.render;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ModelReaderTest {

    /**
     * The server makes one plain space of the spaces of a command before it runs it: a model read without running it draws the same texts.
     */
    @Test
    void spacesAreThoseOfACommandThatRuns() {
        assertEquals("{text:\"CB 12\"}", ModelReader.asRun("{text:\"CB\u2000 12\"}"));
        assertEquals("{text:\"1, 2, 3 \"}", ModelReader.asRun("  {text:\"1,\u00A02,\u00A03\u00A0\"} "));
        assertEquals("{a:1, b:[ 2 ]}", ModelReader.asRun("{a:1,\t\n  b:[ 2   ]}"));
        // one that does not break is taken for a letter: two of them stay two
        assertEquals("a  b", ModelReader.asRun("a\u00A0\u00A0b"));
        assertEquals("a\u202Fb", ModelReader.asRun("a\u202Fb"));
        assertEquals("", ModelReader.asRun("   "));
    }

    /**
     * An animation that cannot be drawn is left out, and told: the model keeps the others.
     */
    @Test
    void anAnimationThatFailsLeavesTheModel() {
        List<String> kept = ModelReader.leavingOut(left -> {
            List<String> read = new ArrayList<>();
            for (String animation : List.of("idle", "broken", "click", "worse")) {
                if (left.containsKey(animation)) {
                    continue;
                }
                if (animation.equals("broken") || animation.equals("worse")) {
                    throw new ModelReader.Unplayable(animation, new IllegalStateException("no pose"));
                }
                read.add(animation);
            }
            assertEquals(Set.of("broken", "worse"), left.keySet());
            assertEquals("no pose", left.get("broken").getMessage());
            return read;
        });
        assertEquals(List.of("idle", "click"), kept);
        // what fails even without it is not tried for ever
        assertThrows(ModelReader.Unplayable.class, () -> ModelReader.leavingOut(left -> {
            throw new ModelReader.Unplayable("idle", new IllegalStateException());
        }));
    }
}
