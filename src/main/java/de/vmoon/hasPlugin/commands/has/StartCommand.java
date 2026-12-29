package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.game.GameManager;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.command.CommandSender;

import java.util.Collection;
import java.util.Collections;

public class StartCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;

    public StartCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (plugin.getServer().getOnlinePlayers().size() < 2) {
            sender.sendMessage(lang.get("not_enough_players"));
            return;
        }

        if (plugin.getGameManager().getState() != de.vmoon.hasPlugin.game.GameState.IDLE) {
            sender.sendMessage(lang.get("game_already_running"));
            return;
        }

        int time = plugin.getConfigManager().getDefaultTime();
        if (args.length > 0) {
            try {
                time = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) { }
        }

        if (time < 1 || time > GameManager.MAX_COUNTDOWN_SECONDS) {
            sender.sendMessage(lang.get("time_out_of_range", "max", String.valueOf(GameManager.MAX_COUNTDOWN_SECONDS)));
            return;
        }

        if (plugin.getGameManager().getTeleportManager().getSpawnLocation() == null) {
            sender.sendMessage(lang.get("world_not_found", "world", plugin.getConfigManager().getWorld()));
            return;
        }

        plugin.getGameManager().startGame(time);
    }

    @Override
    public Collection<String> tabComplete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }

    @Override
    public String getPermission() {
        return "has.start";
    }

    @Override
    public String getName() {
        return "start";
    }
}
