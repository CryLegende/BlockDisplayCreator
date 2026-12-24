package me.general_breddok.blockdisplaycreator.custom;

import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.commandparser.CommandLine;
import me.general_breddok.blockdisplaycreator.commandparser.CommandRegistry;
import me.general_breddok.blockdisplaycreator.commandparser.SummonCommandLine;
import me.general_breddok.blockdisplaycreator.common.DeepCloneable;
import me.general_breddok.blockdisplaycreator.entity.CommandSummoner;
import me.general_breddok.blockdisplaycreator.entity.display.TranslationVectorAdjustable;
import me.general_breddok.blockdisplaycreator.permission.DefaultPermissions;
import me.general_breddok.blockdisplaycreator.rotation.DirectedVector;
import me.general_breddok.blockdisplaycreator.util.LocationUtil;
import me.general_breddok.blockdisplaycreator.util.OperationUtil;
import me.general_breddok.blockdisplaycreator.util.SilentCommands;
import me.general_breddok.blockdisplaycreator.util.TemporaryPermissions;
import me.general_breddok.blockdisplaycreator.world.TransformationBuilder;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.ListIterator;
import java.util.function.Predicate;

@Getter
@Setter
@EqualsAndHashCode
@FieldDefaults(level = AccessLevel.PRIVATE)
public class AutomaticCommandDisplaySummoner implements CommandSummoner<Display>, TranslationVectorAdjustable, DeepCloneable<AutomaticCommandDisplaySummoner> {
    List<CommandLine> commands;
    DirectedVector translation;
    boolean usePlaceholder;

    public AutomaticCommandDisplaySummoner(List<CommandLine> commands, DirectedVector translation) {
        this.commands = commands;
        this.translation = translation;
    }

    public AutomaticCommandDisplaySummoner(List<CommandLine> commands) {
        this.commands = commands;
    }

    @Override
    @SuppressWarnings("all")
    public List<Display> summon(@NotNull Location location, @NotNull Entity commandSender, @Nullable Predicate<Display> filter) {
        prepareDisplayCommands(location, this.commands);

        World world = location.getWorld();

        if (world == null) {
            return List.of();
        }

        TemporaryPermissions.with(BlockDisplayCreator.getInstance(), commandSender,
                List.of(DefaultPermissions.Vanilla.Command.SUMMON, DefaultPermissions.Vanilla.Command.FUNCTION),
                () -> SilentCommands.run(world, () -> executeDisplayCommands(this.commands, commandSender)));

        return LocationUtil.getEntities(location, entity -> {
                    if (entity instanceof Display display) {
                        if (this.translation != null) {
                            display.setTransformation(new TransformationBuilder(display).addTranslation(this.translation.clone()).build());
                        }

                        if (filter != null) {
                            return filter.test(display);
                        }
                        return true;
                    }
                    return false;
                })
                .stream()
                .map(entity -> (Display) entity)
                .collect(OperationUtil.toArrayList());
    }

    private void prepareDisplayCommands(Location location, List<CommandLine> displayCommands) {
        CommandRegistry registry = new CommandRegistry();

        ListIterator<CommandLine> iterator = displayCommands.listIterator();
        while (iterator.hasNext()) {
            CommandLine line = iterator.next();

            SummonCommandLine summon = (line instanceof SummonCommandLine sc)
                    ? sc
                    : (registry.getCommand(line.toString()) instanceof SummonCommandLine rc ? rc : null);

            if (summon != null) {
                summon.setCoordinates(location);
                iterator.set(summon);
            }
        }
    }

    private void executeDisplayCommands(List<CommandLine> displayCommand, Entity commandSender) {
        displayCommand.forEach(command -> command.execute(commandSender));
    }

    @Override
    public AutomaticCommandDisplaySummoner clone() {
        AutomaticCommandDisplaySummoner cloned = new AutomaticCommandDisplaySummoner(DeepCloneable.tryCloneList(this.commands));
        if (translation != null) {
            cloned.setTranslation(this.translation.clone());
        }
        cloned.setUsePlaceholder(this.usePlaceholder);
        return cloned;
    }
}
