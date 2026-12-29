package de.vmoon.hasPlugin.manager;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Gemeinsames Laden, Ergaenzen und Speichern fuer config.yml, lang/*.yml und leaderboards.yml. */
public final class YamlFiles {

    private YamlFiles() {}

    /**
     * Anders als YamlConfiguration.loadConfiguration() wirft das hier bei Syntaxfehlern einen Fehler.
     * loadConfiguration() liefert dann eine leere Config, die beim Speichern die Datei ueberschreiben wuerde.
     */
    public static YamlConfiguration load(File file) throws IOException, InvalidConfigurationException {
        YamlConfiguration yml = new YamlConfiguration();
        yml.load(file);
        return yml;
    }

    /** Laedt eine Standarddatei aus der JAR. */
    public static YamlConfiguration loadResource(Plugin plugin, String path) {
        InputStream in = plugin.getResource(path);
        if (in == null) throw new IllegalArgumentException(path + " fehlt in der JAR");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
    }

    /**
     * Ergaenzt fehlende Keys samt Kommentaren. Vorhandene Werte werden nie veraendert.
     *
     * @return die neu hinzugefuegten Keys
     */
    public static List<String> addMissing(YamlConfiguration target, YamlConfiguration defaults) {
        List<String> added       = new ArrayList<>();
        List<String> newSections = new ArrayList<>();
        for (String key : defaults.getKeys(true)) {
            if (target.contains(key)) continue;
            if (defaults.isConfigurationSection(key)) {
                newSections.add(key);
                continue;
            }
            target.set(key, defaults.get(key));
            copyComments(target, defaults, key);
            added.add(key);
        }
        for (String key : newSections) copyComments(target, defaults, key);
        return added;
    }

    private static void copyComments(YamlConfiguration target, YamlConfiguration defaults, String key) {
        target.setComments(key, defaults.getComments(key));
        target.setInlineComments(key, defaults.getInlineComments(key));
    }

    /** Speichert erst in eine Temp-Datei, damit ein Absturz keine halbe Datei hinterlaesst. */
    public static void save(YamlConfiguration yml, File file) throws IOException {
        yml.options().width(1000); // lange Texte nicht umbrechen
        File temp = new File(file.getParentFile(), file.getName() + ".tmp");
        yml.save(temp);
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** Kopiert die Datei nach z.B. config.yml.v6.bak. */
    public static void backup(File file, String suffix) throws IOException {
        Path target = file.toPath().resolveSibling(file.getName() + "." + suffix + ".bak");
        Files.copy(file.toPath(), target, StandardCopyOption.REPLACE_EXISTING);
    }
}
