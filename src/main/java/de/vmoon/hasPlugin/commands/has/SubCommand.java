package de.vmoon.hasPlugin.commands.has;

import org.bukkit.command.CommandSender;
import java.util.Collection;

public interface SubCommand {
    void execute(CommandSender sender, String[] args);
    Collection<String> tabComplete(CommandSender sender, String[] args);
    String getPermission();
    String getName();
}