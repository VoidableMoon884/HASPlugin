package de.vmoon.hasPlugin.commands.has;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.game.GameState;
import de.vmoon.hasPlugin.manager.LanguageManager;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Collections;

public class VoteCommand implements SubCommand {

    private final HasPlugin plugin;
    private final LanguageManager lang;

    public VoteCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(lang.get("only_players"));
            return;
        }

        if (plugin.getServer().getOnlinePlayers().size() < 2) {
            sender.sendMessage(lang.get("not_enough_players"));
            return;
        }

        if (plugin.getGameManager().getState() != GameState.HIDING) {
            sender.sendMessage(lang.get("no_timer"));
            return;
        }

        if (plugin.getGameManager().getSeeker() == null) {
            sender.sendMessage(lang.get("selected_player_not_online"));
            return;
        }

        switch (plugin.getGameManager().castVote(player)) {
            case NOT_ALLOWED   -> sender.sendMessage(lang.get("vote_hiders_only"));
            case ALREADY_VOTED -> sender.sendMessage(lang.get("vote_already"));
            // Der Erfolgs-Broadcast kommt aus dem GameManager
            case SKIPPED       -> sender.sendMessage(lang.get("vote_cast"));
            case ACCEPTED      -> {
                sender.sendMessage(lang.get("vote_cast"));
                // Fortschritt broadcasten
                int voted    = plugin.getGameManager().getVoteCount();
                int required = plugin.getGameManager().getRequiredVotes();
                Bukkit.broadcast(lang.component("vote_not_all",
                        "voted", String.valueOf(voted), "required", String.valueOf(required)));
            }
        }
    }

    @Override
    public Collection<String> tabComplete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }

    @Override
    public String getPermission() { return "has.vote"; }

    @Override
    public String getName() { return "vote"; }
}
