package me.general_breddok.blockdisplaycreator.render;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionTest {

    private static boolean holds(String condition) {
        return Condition.parse(condition).test(UnaryOperator.identity());
    }

    @Test
    void numbers() {
        assertTrue(holds("10 >= 9"));
        assertTrue(holds("1 000,50 == 1000.5"));
        assertTrue(holds("&a1.000.000 > 999999"));
        assertFalse(holds("-1 > 0"));
        assertEquals(new BigDecimal("1234.5"), Condition.number("1,234.5"));
        assertNull(Condition.number("12a"));
        assertNull(Condition.number(""));
    }

    @Test
    void texts() {
        assertTrue(holds("&6Épée == epee"));
        assertTrue(holds("Terminé != en cours"));
        assertTrue(holds("La tour contient TOUR"));
        assertFalse(holds("La tour !contient tour"));
        // an order between texts is never true
        assertFalse(holds("abc > abb"));
    }

    /**
     * Each side is read once and kept: the same texts give the same answer whatever was asked before, in whatever place.
     */
    @Test
    void readOnceKept() {
        for (int turn = 0; turn < 3; turn++) {
            for (int i = 0; i < 1500; i++) {
                String number = Integer.toString(i);
                assertTrue(Condition.parse("%a% == %b%").test(side -> side.equals("%a%") ? number : number + ",0"));
                assertFalse(Condition.parse("%a% == %b%").test(side -> side.equals("%a%") ? number : "x" + number));
            }
        }
        assertTrue(Condition.parse("%a% == %b%").test(side -> null));
    }

    @Test
    void aLineThatIsNoConditionIsNeverTrue() {
        List<String> problems = new ArrayList<>();
        List<Condition> conditions = Condition.readAll(List.of("1 == 1", "nothing"), "display.visible-if", problems);
        assertEquals(1, problems.size());
        assertFalse(Condition.all(conditions, UnaryOperator.identity()));
        assertTrue(Condition.all(List.of(), UnaryOperator.identity()));
    }
}
