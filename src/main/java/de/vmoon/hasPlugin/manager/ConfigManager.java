package de.vmoon.hasPlugin.manager;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;

public class ConfigManager {

    public static final int MAX_AUTO_END_MINUTES = 1440;

    private final Plugin plugin;
    private final File configFile;
    private volatile YamlConfiguration config;

    /** true, wenn die config.yml einen Syntaxfehler hat. Dann wird sie nie ueberschrieben. */
    private boolean broken = false;

    public ConfigManager(Plugin plugin) {
        this.plugin     = plugin;
        this.configFile = new File(plugin.getDataFolder(), "config.yml");
        reload();
    }

    // ─── Laden und Aktualisieren ──────────────────────────────────────

    /** Liest die Datei neu ein und ergaenzt fehlende Keys. Vorhandene Werte bleiben immer erhalten. */
    public synchronized void reload() {
        YamlConfiguration defaults = YamlFiles.loadResource(plugin, "config.yml");
        if (!configFile.exists()) plugin.saveResource("config.yml", false);

        YamlConfiguration loaded;
        try {
            loaded = YamlFiles.load(configFile);
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            if (config == null) config = defaults;
            plugin.getLogger().log(Level.SEVERE, "config.yml ist fehlerhaft und wird NICHT ueberschrieben. "
                    + "Bis sie korrigiert und mit /has reload geladen ist, gelten die bisherigen Werte.", e);
            return;
        }
        broken = false;

        int fileVersion    = loaded.getInt("config-version", 0);
        int currentVersion = defaults.getInt("config-version");
        boolean outdated   = fileVersion < currentVersion;

        if (outdated) migrate(loaded);
        List<String> added = YamlFiles.addMissing(loaded, defaults);
        if (outdated) loaded.set("config-version", currentVersion);
        config = loaded;

        if (!outdated && added.isEmpty()) return;
        try {
            if (outdated) YamlFiles.backup(configFile, "v" + fileVersion);
            YamlFiles.save(loaded, configFile);
            plugin.getLogger().info("config.yml aktualisiert (Version " + fileVersion + " -> " + loaded.getInt("config-version")
                    + "). Neue Keys: " + (added.isEmpty() ? "keine" : String.join(", ", added)));
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Fehler beim Speichern der config.yml", e);
        }
    }

    /** Uebernimmt umbenannte Keys. Muss vor dem Ergaenzen der Standardwerte laufen. */
    private void migrate(YamlConfiguration yml) {
        // HASPlugin 2.x (Spigot): teleportLocation -> game.world und game.spawn
        if (yml.isConfigurationSection("teleportLocation")) {
            moveKey(yml, "teleportLocation.world", "game.world");
            moveKey(yml, "teleportLocation.x", "game.spawn.x");
            moveKey(yml, "teleportLocation.y", "game.spawn.y");
            moveKey(yml, "teleportLocation.z", "game.spawn.z");
            yml.set("teleportLocation", null);
        }
    }

    private void moveKey(YamlConfiguration yml, String from, String to) {
        if (yml.contains(from) && !yml.contains(to)) yml.set(to, yml.get(from));
    }

    // ─── Einzelne Werte aendern ───────────────────────────────────────

    /**
     * Laedt vorher neu, damit Aenderungen von Hand in der Datei nicht ueberschrieben werden.
     *
     * @return false, wenn die Aenderung nicht gespeichert werden konnte und nur bis zum Neustart gilt.
     */
    private synchronized boolean change(Consumer<YamlConfiguration> change) {
        reload();
        change.accept(config);
        if (broken) {
            plugin.getLogger().warning("config.yml ist fehlerhaft, die Aenderung gilt nur bis zum Neustart.");
            return false;
        }
        try {
            YamlFiles.save(config, configFile);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Fehler beim Speichern der config.yml", e);
            return false;
        }
    }

    public boolean setLanguage(String language) {
        return change(yml -> yml.set("language", language));
    }

    /** 0 schaltet das automatische Rundenende aus, alles andere schaltet es ein. */
    public void setAutoEndMinutes(int minutes) {
        change(yml -> {
            yml.set("game.auto-end.enabled", minutes > 0);
            if (minutes > 0) yml.set("game.auto-end.max-duration-minutes", minutes);
        });
    }

    // ─── Getter ───────────────────────────────────────────────────────

    public String  getLanguage()                   { return config.getString("language", "en"); }
    public int     getDefaultTime()                { return config.getInt("game.default-time", 90); }
    public String  getWorld()                      { return config.getString("game.world", "world"); }
    public boolean isStatisticsEnabled()           { return config.getBoolean("statistics.enabled", false); }
    public String  getMysqlHost()                  { return config.getString("statistics.mysql.host", "localhost"); }
    public int     getMysqlPort()                  { return config.getInt("statistics.mysql.port", 3306); }
    public String  getMysqlDatabase()              { return config.getString("statistics.mysql.database", "hasplugin_db"); }
    public String  getMysqlUsername()              { return config.getString("statistics.mysql.username", "your_user"); }
    public String  getMysqlPassword()              { return config.getString("statistics.mysql.password", "your_password"); }
    public String  getMysqlSslMode()               { return config.getString("statistics.mysql.ssl-mode", "PREFERRED"); }
    public double  getSpawnX()                     { return config.getDouble("game.spawn.x", 0); }
    public double  getSpawnY()                     { return config.getDouble("game.spawn.y", 64); }
    public double  getSpawnZ()                     { return config.getDouble("game.spawn.z", 0); }
    public boolean isSeekerGlowingEnabled()        { return config.getBoolean("game.seeker-glowing", false); }
    public boolean isOneHitKillEnabled()           { return config.getBoolean("game.one-hit-kill", false); }
    public boolean isFarmlandProtected()           { return config.getBoolean("game.protect-farmland", true); }
    public boolean isAutoEndEnabled()              { return config.getBoolean("game.auto-end.enabled", false); }
    public int     getAutoEndMinutes()             { return Math.clamp(config.getInt("game.auto-end.max-duration-minutes", 10), 0, MAX_AUTO_END_MINUTES); }
    public boolean isLeaderboardHideDuringGame()   { return config.getBoolean("leaderboard.hide-during-game", true); }
}
