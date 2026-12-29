package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.command.CommandSender;

import java.util.Collection;
import java.util.Collections;

public class StopCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;

    public StopCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (!plugin.getGameManager().isRoundActive()) {
            sender.sendMessage(lang.get("no_game_running"));
            return;
        }
        plugin.getGameManager().cancelGame();
    }

    @Override
    public Collection<String> tabComplete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }

    @Override
    public String getPermission() {
        return "has.stop";
    }

    @Override
    public String getName() {
        return "stop";
    }
}
