package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.leaderboard.LeaderboardManager;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

public class BoardCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;

    public BoardCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(lang.get("only_players"));
            return;
        }

        // args[0] = "board", args[1] = "place" / "remove"
        if (args.length < 2) {
            sender.sendMessage(lang.get("board_usage_place"));
            sender.sendMessage(lang.get("board_usage_remove"));
            return;
        }

        LeaderboardManager mgr = plugin.getLeaderboardManager();

        switch (args[1].toLowerCase()) {
            case "place" -> {
                Location loc = player.getEyeLocation().clone();
                loc.setYaw(player.getLocation().getYaw());
                mgr.placeBoard(loc);
                sender.sendMessage(lang.get("board_placed"));
            }
            case "remove" -> {
                boolean removed = mgr.removeNearest(player.getLocation(), 10.0);
                if (removed) sender.sendMessage(lang.get("board_removed"));
                else         sender.sendMessage(lang.get("board_none"));
            }
            default -> {
                sender.sendMessage(lang.get("board_usage_place"));
                sender.sendMessage(lang.get("board_usage_remove"));
            }
        }
    }

    @Override
    public Collection<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) return List.of("place", "remove");
        return Collections.emptyList();
    }

    @Override
    public String getPermission() { return "has.board"; }

    @Override
    public String getName() { return "board"; }
}
