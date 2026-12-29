package de.vmoon.hasPlugin;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UpdateChecker implements Listener {

    private static final String  CHECK_URL       = "https://hasplugin.moonprojects-mc.de/plugin_versions?plugin=HASPlugin";
    private static final String  NOTIFY_PERM     = "has.update-notify";
    private static final Pattern VERSION_PATTERN = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern LINK_PATTERN    = Pattern.compile("\"download_link\"\\s*:\\s*\"([^\"]+)\"");

    private final HasPlugin plugin;
    private final String    currentVersion;

    private volatile String  latestVersion   = null;
    private volatile String  downloadLink    = null;
    private volatile boolean updateAvailable = false;

    public UpdateChecker(HasPlugin plugin) {
        this.plugin         = plugin;
        this.currentVersion = plugin.getPluginMeta().getVersion();
    }

    // ─── Check starten (async) ────────────────────────────────────────

    public void checkAsync() {
        Bukkit.getAsyncScheduler().runNow(plugin, task -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        URI.create(CHECK_URL).toURL().openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(5_000);
                conn.setReadTimeout(5_000);
                conn.setRequestProperty("User-Agent", "HASPlugin-UpdateChecker/" + currentVersion);

                int status = conn.getResponseCode();
                if (status != 200) {
                    plugin.getLogger().warning("[UpdateChecker] Server antwortete mit HTTP " + status);
                    return;
                }

                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }

                String json = sb.toString();
                Matcher vm = VERSION_PATTERN.matcher(json);
                Matcher lm = LINK_PATTERN.matcher(json);

                if (!vm.find()) {
                    plugin.getLogger().warning("[UpdateChecker] Antwort konnte nicht geparst werden: " + json);
                    return;
                }

                latestVersion = vm.group(1).trim();

                if (lm.find()) {
                    // JSON-escaped Backslashes entfernen (\/  →  /)
                    String link = lm.group(1).trim().replace("\\/", "/");
                    // Nur Weblinks anklickbar machen
                    if (link.startsWith("https://") || link.startsWith("http://")) downloadLink = link;
                }

                if (!latestVersion.equalsIgnoreCase(currentVersion)) {
                    updateAvailable = true;
                    plugin.getLogger().warning(
                            "[UpdateChecker] New version available: " + latestVersion +
                            " (current: " + currentVersion + ")");
                    if (downloadLink != null)
                        plugin.getLogger().warning("[UpdateChecker] Download: " + downloadLink);
                } else {
                    plugin.getLogger().info("[UpdateChecker] Plugin is up to date (" + currentVersion + ").");
                }

            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING,
                        "[UpdateChecker] Update check failed: " + e.getMessage());
            }
        });
    }

    // ─── Benachrichtigung beim Join ───────────────────────────────────

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!updateAvailable) return;
        Player player = event.getPlayer();
        if (!player.hasPermission(NOTIFY_PERM)) return;

        player.getScheduler().runDelayed(plugin, t -> {
            Component msg = plugin.getLanguageManager().component("update_available",
                    "version", latestVersion, "link", downloadLink != null ? downloadLink : "");
            if (downloadLink != null) msg = msg.clickEvent(ClickEvent.openUrl(downloadLink));

            player.sendMessage(msg);
        }, null, 40L);
    }

    // ─── Getter ───────────────────────────────────────────────────────

    public boolean isUpdateAvailable() { return updateAvailable; }
    public String  getLatestVersion()  { return latestVersion; }
    public String  getDownloadLink()   { return downloadLink; }
}
