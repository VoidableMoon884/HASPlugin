package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.game.GameManager;
import de.vmoon.hasPlugin.game.GameState;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import java.util.Collection;
import java.util.Collections;

public class AddTimeCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;

    public AddTimeCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (plugin.getGameManager().getState() != GameState.HIDING) {
            sender.sendMessage(lang.get("no_game_running"));
            return;
        }

        if (args.length < 2) {
            sender.sendMessage(lang.get("timer_add_usage"));
            return;
        }

        int seconds;
        try {
            seconds = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            sender.sendMessage(lang.get("wrong_number"));
            return;
        }

        if (seconds < 1 || seconds > GameManager.MAX_COUNTDOWN_SECONDS) {
            sender.sendMessage(lang.get("time_out_of_range", "max", String.valueOf(GameManager.MAX_COUNTDOWN_SECONDS)));
            return;
        }

        int newTime = plugin.getGameManager().addTime(seconds);
        Bukkit.broadcast(lang.component("timer_add",
                "seconds", String.valueOf(seconds), "time", String.valueOf(newTime)));
    }

    @Override
    public Collection<String> tabComplete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }

    @Override
    public String getPermission() { return "has.add"; }

    @Override
    public String getName() { return "add"; }
}
