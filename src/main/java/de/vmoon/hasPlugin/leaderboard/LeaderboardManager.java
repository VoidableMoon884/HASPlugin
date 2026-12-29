package de.vmoon.hasPlugin.leaderboard;

import com.google.gson.JsonParser;
import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.game.GameState;
import de.vmoon.hasPlugin.manager.StatisticsManager;
import de.vmoon.hasPlugin.manager.StatisticsManager.RankRow;
import de.vmoon.hasPlugin.manager.YamlFiles;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;

public class LeaderboardManager implements Listener {

    private static final double NEARBY_RADIUS = 20.0;
    private static final long   UPDATE_TICKS  = 20L * 5;   // 5s
    private static final int    SLOTS         = 10;

    private final HasPlugin plugin;
    private final File      dataFile;
    private final List<LeaderboardBoard> boards = new CopyOnWriteArrayList<>();

    /** Boards, die nicht geladen werden konnten (z.B. Welt fehlt). Bleiben beim Speichern erhalten. */
    private final List<ConfigurationSection> skippedBoards = new ArrayList<>();

    private ScheduledTask updateTask;

    private final Map<String, String> nameCache = new ConcurrentHashMap<>();

    public LeaderboardManager(HasPlugin plugin) {
        this.plugin   = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "leaderboards.yml");
        loadBoards();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        updateTask = Bukkit.getGlobalRegionScheduler().runAtFixedRate(
                plugin, task -> updateBoards(), UPDATE_TICKS, UPDATE_TICKS);
    }

    // ─── Spiel-Zustand ───────────────────────────────────────────────────

    private boolean isBoardsDisabledDuringGame() {
        return plugin.getConfigManager().isLeaderboardHideDuringGame()
                && plugin.getGameManager().getState() != GameState.IDLE;
    }

    // ─── Update (alle 5s, alle 10s mit Seitenwechsel) ─────────────────

    private void updateBoards() {
        boolean hide = isBoardsDisabledDuringGame();
        for (Player p : Bukkit.getOnlinePlayers()) nameCache.put(p.getUniqueId().toString(), p.getName());

        for (LeaderboardBoard board : boards) {
            Player viewer = board.findNearestPlayer(NEARBY_RADIUS);
            if (viewer == null) continue;
            if (hide) {
                board.refresh(board.getPage(), null, this::saveBoards);
                continue;
            }
            board.autoScroll();
            loadAndShow(board, viewer.getUniqueId());
        }
    }

    private void loadAndShow(LeaderboardBoard board, UUID viewer) {
        LeaderboardPage page = board.getPage();
        Bukkit.getAsyncScheduler().runNow(plugin, task ->
                board.refresh(page, loadEntries(page, viewer), this::saveBoards));
    }

    /** Top 10. Ist der Betrachter nicht dabei, steht in der letzten Zeile sein eigener Rang. */
    private List<LeaderboardEntry> loadEntries(LeaderboardPage page, UUID viewer) {
        StatisticsManager stats = plugin.getStatisticsManager();
        List<RankRow> rows = new ArrayList<>(stats.getTop(page.getColumn(), SLOTS));

        if (rows.stream().noneMatch(row -> row.uuid().equals(viewer.toString()))) {
            RankRow self = stats.getRank(page.getColumn(), viewer);
            if (self != null) {
                if (rows.size() >= SLOTS) rows.removeLast();
                rows.add(self);
            }
        }
        return rows.stream()
                .map(row -> new LeaderboardEntry(resolveName(row), row.value(), row.rank()))
                .toList();
    }

    // ─── Name-Auflösung ─────────────────────────────────────────────────

    /** Reihenfolge: Online-Cache, Datenbank, Mojang-API, sonst die UUID. */
    private String resolveName(RankRow row) {
        String cached = nameCache.get(row.uuid());
        if (cached != null) return cached;
        if (row.name() != null && !row.name().isBlank()) return row.name();
        // Auch Fehlschlaege merken, damit nicht alle 5 Sekunden neu gefragt wird
        return nameCache.computeIfAbsent(row.uuid(), this::resolveNameFromMojang);
    }

    private String resolveNameFromMojang(String uuid) {
        try {
            HttpURLConnection c = (HttpURLConnection) URI.create(
                    "https://sessionserver.mojang.com/session/minecraft/profile/" + uuid.replace("-", ""))
                    .toURL().openConnection();
            c.setConnectTimeout(2000);
            c.setReadTimeout(2000);
            if (c.getResponseCode() == 200) {
                try (Reader reader = new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8)) {
                    return JsonParser.parseReader(reader).getAsJsonObject().get("name").getAsString();
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Mojang-Namensabfrage fehlgeschlagen fuer " + uuid + ": " + e.getMessage());
        }
        return uuid;
    }

    // ─── Interaction Event ────────────────────────────────────────────

    @EventHandler
    public void onInteract(PlayerInteractAtEntityEvent event) {
        UUID entityId = event.getRightClicked().getUniqueId();
        for (LeaderboardBoard board : boards) {
            if (!board.isButton(entityId)) continue;

            event.setCancelled(true);
            // Das Event kann fuer jede Hand einmal kommen, sonst wuerde doppelt geblaettert
            if (event.getHand() != EquipmentSlot.HAND || isBoardsDisabledDuringGame()) return;
            board.click(event.getPlayer().getEyeLocation());
            loadAndShow(board, event.getPlayer().getUniqueId());
            return;
        }
    }

    // ─── Board platzieren / entfernen ─────────────────────────────────

    public void placeBoard(Location loc) {
        boards.add(new LeaderboardBoard(plugin, loc, LeaderboardPage.WINS));
        saveBoards();
    }

    public boolean removeNearest(Location loc, double maxDist) {
        LeaderboardBoard nearest = null;
        double best = maxDist * maxDist;
        for (LeaderboardBoard b : boards) {
            double d = b.distanceSquared(loc);
            if (d <= best) { best = d; nearest = b; }
        }
        if (nearest == null || !boards.remove(nearest)) return false;
        nearest.remove();
        saveBoards();
        return true;
    }

    // ─── Persistenz ───────────────────────────────────────────────────

    private synchronized void saveBoards() {
        YamlConfiguration yml = new YamlConfiguration();
        int i = 0;
        for (LeaderboardBoard b : boards) {
            String   key = "boards." + i++;
            Location o   = b.getOrigin();
            yml.set(key + ".world",       b.getWorldName());
            yml.set(key + ".x",           o.getX());
            yml.set(key + ".y",           o.getY());
            yml.set(key + ".z",           o.getZ());
            yml.set(key + ".yaw",         o.getYaw());
            yml.set(key + ".page",        b.getPage().name());
            yml.set(key + ".armorStands", b.getArmorStandIds().stream().map(UUID::toString).toList());
            if (b.getButtonId() != null) yml.set(key + ".button", b.getButtonId().toString());
            if (!b.getOldButtonIds().isEmpty())
                yml.set(key + ".oldButtons", b.getOldButtonIds().stream().map(UUID::toString).toList());
        }
        for (ConfigurationSection skipped : skippedBoards)
            yml.createSection("boards." + i++, skipped.getValues(false));

        try { YamlFiles.save(yml, dataFile); }
        catch (IOException e) { plugin.getLogger().log(Level.WARNING, "Fehler beim Speichern der Leaderboards", e); }
    }

    private void loadBoards() {
        if (!dataFile.exists()) return;
        ConfigurationSection root;
        try {
            root = YamlFiles.load(dataFile).getConfigurationSection("boards");
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "leaderboards.yml ist fehlerhaft, es werden keine Boards geladen. "
                    + "Eine Kopie liegt in leaderboards.yml.broken.bak.", e);
            try { YamlFiles.backup(dataFile, "broken"); } catch (IOException ignored) {}
            return;
        }
        if (root == null) return;

        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) continue;
            try {
                World world = Bukkit.getWorld(s.getString("world", ""));
                if (world == null) throw new IllegalArgumentException("Welt '" + s.getString("world") + "' nicht gefunden");

                Location origin = new Location(world, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                        (float) s.getDouble("yaw"), 0);
                String button = s.getString("button");
                // Boards aus 3.0.x haben noch leftButton und rightButton
                List<String> oldButtons = new ArrayList<>(s.getStringList("oldButtons"));
                if (s.isString("leftButton"))  oldButtons.add(s.getString("leftButton"));
                if (s.isString("rightButton")) oldButtons.add(s.getString("rightButton"));

                boards.add(new LeaderboardBoard(plugin, origin,
                        LeaderboardPage.valueOf(s.getString("page", "WINS")),
                        s.getStringList("armorStands").stream().map(UUID::fromString).toList(),
                        button != null ? UUID.fromString(button) : null,
                        oldButtons.stream().map(UUID::fromString).toList()));
            } catch (IllegalArgumentException e) {
                skippedBoards.add(s);
                plugin.getLogger().warning("Leaderboard " + key + " uebersprungen: " + e.getMessage());
            }
        }
        plugin.getLogger().info(boards.size() + " Leaderboard(s) geladen.");
    }

    public void shutdown() {
        if (updateTask != null) updateTask.cancel();
    }
}
