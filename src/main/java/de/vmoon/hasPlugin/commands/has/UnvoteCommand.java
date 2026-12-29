package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.game.GameManager;
import de.vmoon.hasPlugin.game.GameState;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Collections;

public class UnvoteCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;

    public UnvoteCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(lang.get("only_players"));
            return;
        }

        if (plugin.getGameManager().getState() != GameState.HIDING) {
            sender.sendMessage(lang.get("no_game_running"));
            return;
        }

        GameManager.UnvoteResult result = plugin.getGameManager().castUnvote(player);

        switch (result) {
            case REMOVED -> {
                sender.sendMessage(lang.get("unvote_removed"));
                // aktuellen Stimmstand broadcasten
                int voted    = plugin.getGameManager().getVoteCount();
                int required = plugin.getGameManager().getRequiredVotes();
                Bukkit.broadcast(lang.component("vote_not_all",
                        "voted", String.valueOf(voted), "required", String.valueOf(required)));
            }
            case NOT_VOTED  -> sender.sendMessage(lang.get("unvote_not_voted"));
            case TOO_LATE   -> sender.sendMessage(lang.get("unvote_too_late"));
        }
    }

    @Override
    public Collection<String> tabComplete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }

    @Override
    public String getPermission() { return "has.vote"; }

    @Override
    public String getName() { return "unvote"; }
}
