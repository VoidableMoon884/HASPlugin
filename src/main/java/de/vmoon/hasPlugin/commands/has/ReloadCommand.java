package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.manager.ConfigManager;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.command.CommandSender;

import java.util.Collections;
import java.util.List;

public class ReloadCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;
    private final ConfigManager config;

    public ReloadCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();
        this.config = plugin.getConfigManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        // 1. Config neu laden (ergänzt auch neue Keys automatisch)
        config.reload();

        // 2. Sprache neu laden – liest die ggf. geänderte language aus der
        //    frisch geladenen config und lädt die passende lang/*.yml
        boolean langOk = lang.reload();

        // 3. MySQL-Einstellungen uebernehmen (verbindet im Hintergrund neu)
        plugin.getStatisticsManager().reload();

        sender.sendMessage(lang.get("config_reload"));
        if (!langOk) {
            sender.sendMessage(lang.get("language_broken", "language", lang.getCurrentLanguage()));
        } else if (!config.getLanguage().equalsIgnoreCase(lang.getCurrentLanguage())) {
            sender.sendMessage(lang.get("language_unknown", "language", config.getLanguage(),
                    "languages", String.join(", ", lang.getAvailableLanguages())));
        }
    }

    @Override
    public List<String> tabComplete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }

    @Override
    public String getPermission() {
        return "has.reload";
    }

    @Override
    public String getName() {
        return "reload";
    }
}
