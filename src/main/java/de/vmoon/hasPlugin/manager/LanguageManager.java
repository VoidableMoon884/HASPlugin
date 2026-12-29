package de.vmoon.hasPlugin.manager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.regex.Pattern;

public class LanguageManager {

    private static final String FALLBACK = "de";
    private static final List<String> BUNDLED = List.of("de", "en");

    /** Erlaubte Dateinamen ohne .yml. Punkte und Schraegstriche sind nicht dabei, also kommt man nie aus dem lang-Ordner heraus. */
    private static final Pattern VALID_NAME = Pattern.compile("[A-Za-z0-9_-]{1,32}");

    public enum SetResult { OK, NOT_SAVED, BROKEN, UNKNOWN }

    private final Plugin plugin;
    private final ConfigManager configManager;
    private final File langFolder;
    private volatile YamlConfiguration langConfig;
    private volatile String currentLanguage;

    public LanguageManager(Plugin plugin, ConfigManager configManager) {
        this.plugin        = plugin;
        this.configManager = configManager;
        this.langFolder    = new File(plugin.getDataFolder(), "lang");
        reload();
    }

    /** @return false, wenn die Sprachdatei fehlerhaft ist und deshalb die Standardtexte gelten. */
    public boolean reload() { return load(configManager.getLanguage()); }

    private synchronized boolean load(String name) {
        // Nur bekannte Namen zulassen, sonst koennte "../config" beliebige Dateien laden
        String language = findLanguage(name);
        if (language == null) {
            plugin.getLogger().warning("Sprache '" + name + "' nicht gefunden! Fallback: " + FALLBACK);
            language = FALLBACK;
        }

        // Eigene Sprachen werden mit den englischen Texten ergaenzt
        boolean bundled = BUNDLED.contains(language);
        YamlConfiguration defaults = YamlFiles.loadResource(plugin, "lang/" + (bundled ? language : "en") + ".yml");
        String fileName = "lang/" + language + ".yml";
        File   langFile = new File(langFolder, language + ".yml");
        if (!langFile.exists()) plugin.saveResource(fileName, false);

        currentLanguage = language;
        try {
            YamlConfiguration loaded = YamlFiles.load(langFile);
            int fileVersion    = loaded.getInt("lang-version", 0);
            int currentVersion = defaults.getInt("lang-version");
            boolean outdated   = fileVersion < currentVersion;

            if (outdated) migrate(loaded);
            List<String> added = YamlFiles.addMissing(loaded, defaults);
            if (outdated) loaded.set("lang-version", currentVersion);
            langConfig = loaded;

            if (!outdated && added.isEmpty()) return true;
            if (outdated) YamlFiles.backup(langFile, "v" + fileVersion);
            YamlFiles.save(loaded, langFile);
            plugin.getLogger().info(fileName + " aktualisiert. Neue Keys: "
                    + (added.isEmpty() ? "keine" : String.join(", ", added)));
            return true;
        } catch (InvalidConfigurationException e) {
            langConfig = defaults;
            plugin.getLogger().log(Level.SEVERE, fileName + " ist fehlerhaft und wird NICHT ueberschrieben. "
                    + "Solange gelten die Standardtexte.", e);
            return false;
        } catch (IOException e) {
            if (langConfig == null) langConfig = defaults;
            plugin.getLogger().log(Level.SEVERE, "Fehler beim Lesen oder Speichern von " + fileName, e);
            return false;
        }
    }

    /**
     * Version 1 -> 2: Aus Einzelteilen zusammengesetzte Nachrichten werden ganze Saetze mit Variablen.
     * Version 2 -> 3: Die Liste der Sprachen steht nicht mehr fest im Text.
     * Eigene Texte bleiben dabei erhalten.
     */
    private void migrate(YamlConfiguration yml) {
        for (String key : yml.getKeys(false)) {
            if (yml.isString(key) && !key.equals("prefix")) {
                yml.set(key, yml.getString(key, "").replace("[HAS]", "%prefix%"));
            }
        }

        String broadcast = yml.getString("timer_broadcast");
        if (broadcast != null && broadcast.contains("%unit%")) {
            yml.set("timer_broadcast",     broadcast.replace("%unit%", yml.getString("timer_seconds", "s")));
            yml.set("timer_broadcast_one", broadcast.replace("%unit%", yml.getString("timer_second", "s")));
        }

        String actionBar = yml.getString("action_bar_timer");
        if (actionBar != null) {
            yml.set("action_bar_time",     "§a" + actionBar + "§f%time%");
            yml.set("action_bar_time_max", "§a" + actionBar + "§f%time% §7/ §e%max%");
        }

        String select = yml.getString("select_language");
        if (select != null) yml.set("select_language", select.replace("de, en", "%languages%"));

        // Der alte Standardtext war falsch, sobald mindestens einer gefunden wurde
        String subtitle = yml.getString("title_hiders_win_sub");
        if ("Niemand wurde gefunden!".equals(subtitle) || "Nobody was found!".equals(subtitle))
            yml.set("title_hiders_win_sub", null);

        for (String old : List.of("timer_second", "timer_seconds", "action_bar_timer", "maxtime_disabled"))
            yml.set(old, null);
    }

    /**
     * Setzt die Sprache, lädt sie und speichert sie dauerhaft in der config.yml.
     * Bei UNKNOWN und BROKEN bleibt die bisherige Sprache aktiv.
     */
    public SetResult setLanguage(String name) {
        String language = findLanguage(name);
        if (language == null) return SetResult.UNKNOWN;
        if (!isReadable(language)) return SetResult.BROKEN;
        boolean saved = configManager.setLanguage(language);
        load(language);
        return saved ? SetResult.OK : SetResult.NOT_SAVED;
    }

    /** Prueft die Datei vor dem Umschalten, damit eine kaputte Datei nicht die laufende Sprache ersetzt. */
    private boolean isReadable(String language) {
        File file = new File(langFolder, language + ".yml");
        if (!file.exists()) return true; // mitgelieferte Sprache, wird beim Laden angelegt
        try {
            YamlFiles.load(file);
            return true;
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.WARNING, "lang/" + file.getName() + " ist fehlerhaft, die Sprache wurde nicht gewechselt.", e);
            return false;
        }
    }

    public String getCurrentLanguage() { return currentLanguage; }

    // ─── Texte ────────────────────────────────────────────────────────

    /**
     * Holt einen Text und ersetzt Variablen, z.B. get("timer_add", "seconds", "30", "time", "90").
     * %prefix% funktioniert in jedem Text.
     */
    public String get(String key, String... replacements) {
        YamlConfiguration yml = langConfig;
        String msg = yml.getString(key);
        if (msg == null) {
            plugin.getLogger().warning("Fehlender Language-Key: " + key);
            return "§c[MISSING: " + key + "]";
        }
        msg = msg.replace("%prefix%", yml.getString("prefix", "[HAS]")).replace("&", "§");
        for (int i = 0; i + 1 < replacements.length; i += 2)
            msg = msg.replace("%" + replacements[i] + "%", replacements[i + 1]);
        return msg;
    }

    /** Wie get(), aber als Component mit richtig umgewandelten Farbcodes (z.B. fuer Broadcasts). */
    public Component component(String key, String... replacements) {
        return LegacyComponentSerializer.legacySection().deserialize(get(key, replacements));
    }

    // ─── Verfuegbare Sprachen ─────────────────────────────────────────

    /** Sucht ohne Gross-/Kleinschreibung und gibt den echten Namen zurueck, oder null. */
    private String findLanguage(String name) {
        for (String language : getAvailableLanguages())
            if (language.equalsIgnoreCase(name)) return language;
        return null;
    }

    public List<String> getAvailableLanguages() {
        Set<String> langs = new TreeSet<>(BUNDLED);
        File[] files = langFolder.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files != null) {
            for (File f : files) {
                String name = f.getName().substring(0, f.getName().length() - 4);
                if (f.isFile() && VALID_NAME.matcher(name).matches()) langs.add(name);
            }
        }
        return new ArrayList<>(langs);
    }
}
