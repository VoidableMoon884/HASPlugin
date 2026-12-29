package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.game.GameManager;
import de.vmoon.hasPlugin.manager.ConfigManager;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.command.CommandSender;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;

public class MaxtimeCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;

    public MaxtimeCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        // /has maxtime set|add|remove <minuten>
        if (args.length < 3) {
            sender.sendMessage(lang.get("maxtime_usage"));
            return;
        }

        String subAction = args[1].toLowerCase();
        int minutes;
        try {
            minutes = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            sender.sendMessage(lang.get("wrong_number"));
            return;
        }
        if (minutes < 0 || minutes > ConfigManager.MAX_AUTO_END_MINUTES) {
            sender.sendMessage(lang.get("wrong_number"));
            return;
        }

        ConfigManager cfg   = plugin.getConfigManager();
        GameManager   gm    = plugin.getGameManager();
        int currentMinutes  = cfg.isAutoEndEnabled() ? cfg.getAutoEndMinutes() : 0;
        int newMinutes;

        switch (subAction) {
            case "set"    -> newMinutes = minutes;
            case "add"    -> newMinutes = Math.min(currentMinutes + minutes, ConfigManager.MAX_AUTO_END_MINUTES);
            case "remove" -> newMinutes = Math.max(0, currentMinutes - minutes);
            default -> {
                sender.sendMessage(lang.get("maxtime_usage"));
                return;
            }
        }

        // In Config speichern
        cfg.setAutoEndMinutes(newMinutes);

        // Laufendes Spiel sofort aktualisieren
        if (gm.isRoundActive()) gm.setMaxHuntingSeconds(newMinutes * 60);

        if (newMinutes > 0) sender.sendMessage(lang.get("maxtime_set", "time", newMinutes + " min"));
        else                sender.sendMessage(lang.get("maxtime_off"));
    }

    @Override
    public Collection<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) return Arrays.asList("set", "add", "remove");
        if (args.length == 3) return Arrays.asList("1", "5", "10", "15", "20", "30");
        return List.of();
    }

    @Override
    public String getPermission() { return "has.maxtime"; }

    @Override
    public String getName() { return "maxtime"; }
}
