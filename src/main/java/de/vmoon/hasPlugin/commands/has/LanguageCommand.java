package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.command.CommandSender;

import java.util.Collection;
import java.util.Collections;
import java.util.stream.Collectors;

public class LanguageCommand implements SubCommand {

    private final LanguageManager lang;

    public LanguageCommand(HasPlugin plugin) {
        this.lang = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        String available = String.join(", ", lang.getAvailableLanguages());
        if (args.length < 2) {
            sender.sendMessage(lang.get("select_language", "language", lang.getCurrentLanguage(), "languages", available));
            return;
        }

        switch (lang.setLanguage(args[1])) {
            case OK        -> sender.sendMessage(lang.get("language_set", "language", lang.getCurrentLanguage()));
            case NOT_SAVED -> sender.sendMessage(lang.get("language_not_saved", "language", lang.getCurrentLanguage()));
            case BROKEN    -> sender.sendMessage(lang.get("language_broken", "language", args[1]));
            case UNKNOWN   -> sender.sendMessage(lang.get("language_unknown", "language", args[1], "languages", available));
        }
    }

    @Override
    public Collection<String> tabComplete(CommandSender sender, String[] args) {
        if (args.length == 2) {
            return lang.getAvailableLanguages().stream()
                    .filter(s -> s.toLowerCase().startsWith(args[1].toLowerCase()))
                    .collect(Collectors.toList());
        }
        return Collections.emptyList();
    }

    @Override
    public String getPermission() { return "has.language"; }

    @Override
    public String getName() { return "language"; }
}
