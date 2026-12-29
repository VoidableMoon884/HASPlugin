package de.vmoon.hasPlugin.commands;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.commands.has.*;
import de.vmoon.hasPlugin.game.GameState;
import de.vmoon.hasPlugin.manager.LanguageManager;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

public class HasCommand implements BasicCommand {

    private static final String OWNER = "VoidableMoon884";

    private final HasPlugin plugin;
    private final LanguageManager lang;
    private final Map<String, SubCommand> subCommands = new LinkedHashMap<>();
    private final StartCommand startCommand;

    private volatile String ownerRoleOverride = null;

    public HasCommand(HasPlugin plugin) {
        this.plugin = plugin;
        this.lang   = plugin.getLanguageManager();

        this.startCommand = new StartCommand(plugin);

        register(new StopCommand(plugin));
        register(new SelectCommand(plugin));
        register(new AddTimeCommand(plugin));
        register(new VoteCommand(plugin));
        register(new UnvoteCommand(plugin));
        register(new MaxtimeCommand(plugin));
        register(new ReloadCommand(plugin));
        register(new LanguageCommand(plugin));
        register(new BoardCommand(plugin));

        register(simple("skip", "has.skip", (sender, args) -> {
            if (plugin.getGameManager().getState() != GameState.HIDING) {
                sender.sendMessage(lang.get("no_timer")); return;
            }
            if (!plugin.getGameManager().skipToFive()) { sender.sendMessage(lang.get("timer_under_5")); return; }
            Bukkit.broadcast(lang.component("timer_set", "time", "5"));
        }));

        register(simple("teleportall", "has.teleportall", (sender, args) -> {
            if (plugin.getGameManager().getTeleportManager().teleportAllPlayers()) sender.sendMessage(lang.get("teleport_all"));
            else sender.sendMessage(lang.get("world_not_found", "world", plugin.getConfigManager().getWorld()));
        }));

        register(simple("version", "has.version", (sender, args) ->
                sender.sendMessage("\u00a7c[HasPlugin] \u00a7rVersion " + plugin.getPluginMeta().getVersion())
        ));

        register(simple("beep", "has.beep", (sender, args) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage(lang.get("only_players")); return; }
            if (player.getGameMode() == org.bukkit.GameMode.SPECTATOR) { sender.sendMessage(lang.get("spectator_error")); return; }
            playBeep(player);
            sender.sendMessage(lang.get("sound_played"));
        }));

        register(simple("help", "has.help", (sender, args) -> sendHelp(sender)));

        register(simple("voidablemoon", "has.start", (sender, args) -> {
            if (!(sender instanceof Player player) || !player.getName().equals(OWNER)) return;
            if (args.length < 2) { sender.sendMessage("\u00a77Usage: /has voidablemoon <seeker|hider|title>"); return; }
            switch (args[1].toLowerCase()) {
                case "seeker" -> { ownerRoleOverride = "seeker"; sender.sendMessage("\u00a7aOverride: Seeker"); }
                case "hider"  -> { ownerRoleOverride = "hider";  sender.sendMessage("\u00a7aOverride: Hider"); }
                case "title"  -> {
                    Title t = Title.title(
                            Component.text(OWNER).color(NamedTextColor.RED).decorate(TextDecoration.BOLD),
                            Component.text("(author)").color(NamedTextColor.GRAY),
                            Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofMillis(500)));
                    player.showTitle(t);
                }
                default -> sender.sendMessage("\u00a77Usage: /has voidablemoon <seeker|hider|title>");
            }
        }));
    }

    public String consumeOwnerRoleOverride() {
        String val = ownerRoleOverride;
        ownerRoleOverride = null;
        return val;
    }

    private void register(SubCommand cmd) { subCommands.put(cmd.getName().toLowerCase(), cmd); }

    @Override
    public void execute(CommandSourceStack stack, String[] args) {
        CommandSender sender = stack.getSender();
        if (args.length == 0 || isNumber(args[0])) {
            if (!sender.hasPermission(startCommand.getPermission())) { sender.sendMessage(lang.get("no_permission")); return; }
            startCommand.execute(sender, args);
            return;
        }
        SubCommand sub = subCommands.get(args[0].toLowerCase());
        if (sub == null) { sender.sendMessage(lang.get("unknown_command")); return; }
        if (!sender.hasPermission(sub.getPermission())) { sender.sendMessage(lang.get("no_permission")); return; }
        sub.execute(sender, args);
    }

    @Override
    public Collection<String> suggest(CommandSourceStack stack, String[] args) {
        CommandSender sender = stack.getSender();
        if (args.length <= 1) {
            String input = args.length == 1 ? args[0].toLowerCase() : "";
            return subCommands.values().stream()
                    .filter(s -> sender.hasPermission(s.getPermission()))
                    .map(SubCommand::getName)
                    .filter(name -> !name.equals("voidablemoon"))
                    .filter(name -> name.startsWith(input))
                    .collect(Collectors.toList());
        }
        SubCommand sub = subCommands.get(args[0].toLowerCase());
        if (sub != null && sender.hasPermission(sub.getPermission())) return sub.tabComplete(sender, args);
        return Collections.emptyList();
    }

    /** Zeigt nur Befehle, die der Spieler auch benutzen darf. Die Texte stehen als help_<Befehl> in der Sprachdatei. */
    private void sendHelp(CommandSender sender) {
        sender.sendMessage(lang.get("help_header"));

        // vote zuerst und ausfuehrlicher, das braucht jeder Mitspieler
        if (sender.hasPermission("has.vote")) {
            sender.sendMessage(lang.get("help_vote"));
            sender.sendMessage(lang.get("help_vote_info"));
            sender.sendMessage(lang.get("help_unvote"));
        }
        if (sender.hasPermission(startCommand.getPermission())) sender.sendMessage(lang.get("help_start"));

        for (SubCommand sub : subCommands.values()) {
            String name = sub.getName();
            if (List.of("vote", "unvote", "voidablemoon").contains(name)) continue;
            if (sender.hasPermission(sub.getPermission())) sender.sendMessage(lang.get("help_" + name));
        }
    }

    private boolean isNumber(String s) {
        try { Integer.parseInt(s); return true; } catch (NumberFormatException e) { return false; }
    }

    private SubCommand simple(String name, String permission, BiConsumer<CommandSender, String[]> action) {
        return new SubCommand() {
            @Override public void execute(CommandSender sender, String[] args) { action.accept(sender, args); }
            @Override public Collection<String> tabComplete(CommandSender sender, String[] args) { return Collections.emptyList(); }
            @Override public String getPermission() { return permission; }
            @Override public String getName() { return name; }
        };
    }

    private void playBeep(Player executor) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            // distance() wirft einen Fehler, wenn die Spieler in verschiedenen Welten sind
            if (player.getWorld().equals(executor.getWorld())
                    && player.getLocation().distance(executor.getLocation()) <= 200)
                player.playSound(executor.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 2.0f, 1.0f);
        }
    }

    public Collection<SubCommand> getSubCommands() { return Collections.unmodifiableCollection(subCommands.values()); }
}
