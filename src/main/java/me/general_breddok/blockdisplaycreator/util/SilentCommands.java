package me.general_breddok.blockdisplaycreator.util;

import lombok.experimental.UtilityClass;
import org.bukkit.GameRule;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@UtilityClass
public class SilentCommands {

    /**
     * The game rules that have what an entity's commands did told to the operators and written in the console. Found by
     * name: their constants moved from GameRule to GameRules, and the old ones are announced as removed. Null on a
     * server that has neither: its operators then see what the commands did.
     */
    private final GameRule<Boolean> TOLD_TO_OPERATORS = rule("SEND_COMMAND_FEEDBACK");
    private final GameRule<Boolean> WRITTEN_IN_CONSOLE = rule("LOG_ADMIN_COMMANDS");

    /**
     * Runs commands in a world without the operators or the console being told of what they did.
     */
    public void run(@NotNull World world, @NotNull Runnable commands) {
        Boolean told = value(world, TOLD_TO_OPERATORS);
        Boolean written = value(world, WRITTEN_IN_CONSOLE);
        try {
            set(world, TOLD_TO_OPERATORS, told, false);
            set(world, WRITTEN_IN_CONSOLE, written, false);
            commands.run();
        } finally {
            set(world, TOLD_TO_OPERATORS, told, true);
            set(world, WRITTEN_IN_CONSOLE, written, true);
        }
    }

    @Nullable
    private Boolean value(World world, @Nullable GameRule<Boolean> rule) {
        return rule == null ? null : world.getGameRuleValue(rule);
    }

    /**
     * Only a rule that was on is turned off, then on again.
     */
    private void set(World world, @Nullable GameRule<Boolean> rule, @Nullable Boolean before, boolean value) {
        if (Boolean.TRUE.equals(before)) {
            world.setGameRule(rule, value);
        }
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private GameRule<Boolean> rule(String constant) {
        for (String holder : new String[]{"org.bukkit.GameRules", "org.bukkit.GameRule"}) {
            try {
                return (GameRule<Boolean>) Class.forName(holder).getField(constant).get(null);
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // not on this version of the server
            }
        }
        return null;
    }
}
