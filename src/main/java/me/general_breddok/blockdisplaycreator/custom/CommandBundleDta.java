package me.general_breddok.blockdisplaycreator.custom;

import lombok.*;
import lombok.experimental.FieldDefaults;
import me.clip.placeholderapi.PlaceholderAPIPlugin;
import me.general_breddok.blockdisplaycreator.BlockDisplayCreator;
import me.general_breddok.blockdisplaycreator.commandparser.CommandLine;
import me.general_breddok.blockdisplaycreator.commandparser.MCCommandLine;
import me.general_breddok.blockdisplaycreator.placeholder.universal.UniversalPlaceholder;
import me.general_breddok.blockdisplaycreator.util.ChatUtil;
import me.general_breddok.blockdisplaycreator.util.TemporaryPermissions;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

@Getter
@Setter
@EqualsAndHashCode
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CommandBundleDta implements CommandBundle {
    List<CommandLine> commands;
    CommandSource commandSource;
    List<String> grantedCommandPermissions;

    @Override
    public void execute(CommandSender sender, UniversalPlaceholder<?>... placeholders) {
        if (sender == null || this.commands.isEmpty()) {
            return;
        }

        TemporaryPermissions.with(BlockDisplayCreator.getInstance(), sender, this.grantedCommandPermissions, () -> run(sender, placeholders));
    }

    private void run(CommandSender sender, UniversalPlaceholder<?>... placeholders) {
        Player player = sender instanceof Player online ? online : null;

        for (CommandLine command : this.commands) {
            if (command instanceof MCCommandLine mcl) {
                command = mcl.setPlaceholders(player, BlockDisplayCreator.getInstance().getDependentPluginsManager().isPlaceholderApiAvailable() ? PlaceholderAPIPlugin.getInstance() : null);
            }

            if (this.commandSource == CommandBundle.CommandSource.PLAYER) {
                command.execute(sender, placeholders);
            } else {
                command.execute(ChatUtil.CONSOLE, placeholders);
            }
        }
    }
}
