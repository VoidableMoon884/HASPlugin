package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

public class SelectCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;

    public SelectCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (plugin.getServer().getOnlinePlayers().size() < 2) {
            sender.sendMessage(lang.get("not_enough_players"));
            return;
        }

        if (args.length < 2) {
            sender.sendMessage(lang.get("select_usage"));
            return;
        }

        String target = args[1];
        Player chosen;

        if (target.equalsIgnoreCase("random")) {
            List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
            chosen = online.get(new Random().nextInt(online.size()));
        } else {
            chosen = Bukkit.getPlayerExact(target);
            if (chosen == null || !chosen.isOnline()) {
                sender.sendMessage(lang.get("player_not_found"));
                return;
            }
        }

        // Seeker im GameManager setzen – überschreibt den Zufallsmechanismus beim nächsten Start
        plugin.getGameManager().setSeeker(chosen);
        sender.sendMessage(lang.get("player_selected", "player", chosen.getName()));
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            List<String> completions = new ArrayList<>(
                    Bukkit.getOnlinePlayers().stream()
                            .map(Player::getName)
                            .collect(Collectors.toList())
            );
            completions.add("random");
            return completions.stream()
                    .filter(s -> s.toLowerCase().startsWith(args[1].toLowerCase()))
                    .collect(Collectors.toList());
        }
        return Collections.emptyList();
    }

    @Override
    public String getPermission() { return "has.select"; }

    @Override
    public String getName() { return "select"; }
}
