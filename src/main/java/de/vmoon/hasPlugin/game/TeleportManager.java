package de.vmoon.hasPlugin.game;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.manager.ConfigManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

public class TeleportManager {

    private final HasPlugin plugin;

    public TeleportManager(HasPlugin plugin) {
        this.plugin = plugin;
    }

    /** @return false, wenn die Welt aus der Config nicht geladen ist. */
    public boolean teleportAllPlayers() {
        Location loc = getSpawnLocation();
        if (loc == null) return false;
        for (Player player : Bukkit.getOnlinePlayers()) {
            // Folia: teleportAsync statt teleport()
            player.teleportAsync(loc);
        }
        return true;
    }

    public Location getSpawnLocation() {
        ConfigManager cfg = plugin.getConfigManager();
        World world = Bukkit.getWorld(cfg.getWorld());
        if (world == null) {
            plugin.getLogger().warning("Welt '" + cfg.getWorld() + "' aus der config.yml nicht gefunden!");
            return null;
        }
        return new Location(world, cfg.getSpawnX(), cfg.getSpawnY(), cfg.getSpawnZ());
    }
}
