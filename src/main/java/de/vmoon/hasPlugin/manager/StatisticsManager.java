package de.vmoon.hasPlugin.manager;

import de.vmoon.hasPlugin.HasPlugin;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Speichert die Statistiken in MySQL.
 * Alle Zugriffe laufen nacheinander ueber run() und duerfen nur aus Async-Tasks kommen.
 */
public class StatisticsManager {

    private static final int  ERROR_UNKNOWN_DATABASE = 1049;
    private static final int  ERROR_DUPLICATE_COLUMN = 1060;
    private static final long RETRY_DELAY_MILLIS     = 30_000;

    private final HasPlugin plugin;
    private volatile boolean enabled = false;
    private Connection connection;
    private long nextConnectAttempt = 0;

    public record KillEntry(UUID killerUuid, UUID victimUuid, long killedAt) {}

    /** Eine Zeile fuers Leaderboard. name kann null sein (alte Eintraege ohne Namen). */
    public record RankRow(String uuid, String name, long value, int rank) {}

    private interface SqlWork<T> { T run(Connection conn) throws SQLException; }

    public StatisticsManager(HasPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    // ─── Verbindung ───────────────────────────────────────────────────

    /** Uebernimmt die aktuellen Config-Werte und verbindet im Hintergrund neu. */
    public void reload() {
        enabled = plugin.getConfigManager().isStatisticsEnabled();
        Bukkit.getAsyncScheduler().runNow(plugin, task -> {
            synchronized (this) {
                close();
                nextConnectAttempt = 0;
                run("Verbinden", null, conn -> null);
            }
        });
    }

    private synchronized <T> T run(String what, T fallback, SqlWork<T> work) {
        if (!enabled) return fallback;
        try {
            if (connection == null || !connection.isValid(2)) {
                close();
                if (System.currentTimeMillis() < nextConnectAttempt) return fallback;
                nextConnectAttempt = System.currentTimeMillis() + RETRY_DELAY_MILLIS;
                connection = connect();
                initTables(connection);
                plugin.getLogger().info("MySQL-Verbindung hergestellt.");
            }
            return work.run(connection);
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "MySQL-Fehler (" + what + "): " + e.getMessage(), e);
            return fallback;
        }
    }

    private Connection connect() throws SQLException {
        ConfigManager cfg = plugin.getConfigManager();
        String dbName = cfg.getMysqlDatabase();
        if (!dbName.matches("[A-Za-z0-9_-]+")) throw new SQLException("Ungueltiger Datenbankname: " + dbName);

        String url = "jdbc:mysql://" + cfg.getMysqlHost() + ":" + cfg.getMysqlPort() + "/" + dbName;
        Properties props = new Properties();
        props.setProperty("user", cfg.getMysqlUsername());
        props.setProperty("password", cfg.getMysqlPassword());
        props.setProperty("sslMode", cfg.getMysqlSslMode());
        props.setProperty("connectTimeout", "5000");
        props.setProperty("socketTimeout", "10000");

        Driver driver = new com.mysql.cj.jdbc.Driver();
        try {
            return driver.connect(url, props);
        } catch (SQLException e) {
            // Nur anlegen, wenn sie wirklich fehlt. So reicht sonst ein Nutzer ohne CREATE-Recht auf dem Server.
            if (e.getErrorCode() != ERROR_UNKNOWN_DATABASE) throw e;
            props.setProperty("createDatabaseIfNotExist", "true");
            return driver.connect(url, props);
        }
    }

    public synchronized void close() {
        if (connection == null) return;
        try { connection.close(); }
        catch (SQLException e) { plugin.getLogger().log(Level.WARNING, "Fehler beim Schließen der DB-Verbindung", e); }
        connection = null;
    }

    // ─── Tabellen anlegen ─────────────────────────────────────────────

    private void initTables(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                "CREATE TABLE IF NOT EXISTS has_games (" +
                "  id               INT AUTO_INCREMENT PRIMARY KEY," +
                "  start_time       DATETIME    NOT NULL," +
                "  end_time         DATETIME," +
                "  seeker_uuid      VARCHAR(36) NOT NULL," +
                "  winner           ENUM('SEEKER','HIDERS') DEFAULT NULL," +
                "  duration_seconds INT         DEFAULT 0" +
                ")"
            );
            stmt.executeUpdate(
                "CREATE TABLE IF NOT EXISTS has_kills (" +
                "  id          INT AUTO_INCREMENT PRIMARY KEY," +
                "  game_id     INT         NOT NULL," +
                "  killer_uuid VARCHAR(36) NOT NULL," +
                "  victim_uuid VARCHAR(36) NOT NULL," +
                "  killed_at   DATETIME    NOT NULL," +
                "  FOREIGN KEY (game_id) REFERENCES has_games(id)" +
                ")"
            );
            stmt.executeUpdate(
                "CREATE TABLE IF NOT EXISTS has_player_stats (" +
                "  uuid                   VARCHAR(36) PRIMARY KEY," +
                "  player_name            VARCHAR(16) DEFAULT NULL," +
                "  games_played           INT    DEFAULT 0," +
                "  seeker_wins            INT    DEFAULT 0," +
                "  hider_wins             INT    DEFAULT 0," +
                "  kills                  INT    DEFAULT 0," +
                "  deaths                 INT    DEFAULT 0," +
                "  total_playtime_seconds BIGINT DEFAULT 0" +
                ")"
            );
            // Migration: Spalte player_name nachträglich hinzufügen falls sie fehlt
            try {
                stmt.executeUpdate("ALTER TABLE has_player_stats ADD COLUMN player_name VARCHAR(16) DEFAULT NULL");
                plugin.getLogger().info("[DB] Spalte player_name zu has_player_stats hinzugefügt.");
            } catch (SQLException e) {
                if (e.getErrorCode() != ERROR_DUPLICATE_COLUMN)
                    plugin.getLogger().warning("[DB] Spalte player_name konnte nicht geprüft werden: " + e.getMessage());
            }
        }
    }

    // ─── Runde speichern ───────────────────────────────────────────────

    /**
     * @param allParticipants Alle Spieler, die beim Rundenstart dabei und am Ende noch online waren.
     *                        Jeder von ihnen bekommt Spielzeit und games_played +1.
     */
    public void saveGame(UUID seekerUuid, boolean seekerWon,
                         long startTimeMillis, long endTimeMillis,
                         List<KillEntry> kills,
                         Set<UUID> allParticipants) {
        if (!enabled) return;

        // Spielernamen zum Zeitpunkt des Spielendes erfassen (Spieler sind noch online)
        Map<UUID, String> nameSnapshot = new HashMap<>();
        for (UUID uuid : allParticipants) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) nameSnapshot.put(uuid, p.getName());
        }

        List<KillEntry> killSnapshot    = List.copyOf(kills);
        Set<UUID>       participantSnap = Set.copyOf(allParticipants);

        Bukkit.getAsyncScheduler().runNow(plugin, task -> run("Runde speichern", null, conn -> {
            conn.setAutoCommit(false);
            try {
                int gameId = insertGame(conn, seekerUuid, seekerWon, startTimeMillis, endTimeMillis);
                insertKills(conn, gameId, killSnapshot);
                updatePlayerStats(conn, seekerUuid, seekerWon, killSnapshot,
                        endTimeMillis - startTimeMillis, participantSnap, nameSnapshot);
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
            return null;
        }));
    }

    // ─── Leaderboard-Abfragen ─────────────────────────────────────────

    /** @param column fester Ausdruck aus LeaderboardPage, niemals Benutzereingaben. */
    public List<RankRow> getTop(String column, int limit) {
        String sql = "SELECT uuid, player_name, " + column + " AS val FROM has_player_stats "
                + "ORDER BY val DESC, player_name LIMIT ?";
        return run("Leaderboard laden", List.of(), conn -> {
            List<RankRow> rows = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next())
                        rows.add(new RankRow(rs.getString("uuid"), rs.getString("player_name"),
                                rs.getLong("val"), rows.size() + 1));
                }
            }
            return rows;
        });
    }

    /** Rang eines Spielers oder null, wenn er noch keine Statistik hat. */
    public RankRow getRank(String column, UUID player) {
        String sql = "SELECT uuid, player_name, " + column + " AS val, "
                + "(SELECT COUNT(*) FROM has_player_stats WHERE " + column + " > "
                + "(SELECT " + column + " FROM has_player_stats WHERE uuid = ?)) + 1 AS rnk "
                + "FROM has_player_stats WHERE uuid = ?";
        return run("Rang laden", null, conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, player.toString());
                ps.setString(2, player.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) return null;
                    return new RankRow(rs.getString("uuid"), rs.getString("player_name"),
                            rs.getLong("val"), rs.getInt("rnk"));
                }
            }
        });
    }

    // ─── Hilfsmethoden ────────────────────────────────────────────────

    private int insertGame(Connection conn, UUID seekerUuid, boolean seekerWon,
                           long startMillis, long endMillis) throws SQLException {
        String sql = "INSERT INTO has_games (start_time, end_time, seeker_uuid, winner, duration_seconds) "
                + "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setTimestamp(1, new Timestamp(startMillis));
            ps.setTimestamp(2, new Timestamp(endMillis));
            ps.setString(3, seekerUuid.toString());
            ps.setString(4, seekerWon ? "SEEKER" : "HIDERS");
            ps.setInt(5, (int) ((endMillis - startMillis) / 1000));
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        throw new SQLException("Keine ID fuer die neue Runde erhalten");
    }

    private void insertKills(Connection conn, int gameId, List<KillEntry> kills) throws SQLException {
        if (kills.isEmpty()) return;
        String sql = "INSERT INTO has_kills (game_id, killer_uuid, victim_uuid, killed_at) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (KillEntry kill : kills) {
                ps.setInt(1, gameId);
                ps.setString(2, kill.killerUuid().toString());
                ps.setString(3, kill.victimUuid().toString());
                ps.setTimestamp(4, new Timestamp(kill.killedAt()));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private void updatePlayerStats(Connection conn, UUID seekerUuid, boolean seekerWon,
                                   List<KillEntry> kills,
                                   long durationMillis,
                                   Set<UUID> allParticipants,
                                   Map<UUID, String> nameSnapshot) throws SQLException {
        long durationSeconds = durationMillis / 1000;

        // Alle Teilnehmer sicherstellen und Namen setzen (ein bekannter Name wird nie durch null ersetzt)
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO has_player_stats (uuid, player_name) VALUES (?, ?) " +
                "ON DUPLICATE KEY UPDATE player_name = COALESCE(VALUES(player_name), player_name)")) {
            for (UUID uuid : allParticipants) {
                ps.setString(1, uuid.toString());
                ps.setString(2, nameSnapshot.get(uuid));
                ps.addBatch();
            }
            ps.executeBatch();
        }

        // Spielzeit + games_played für ALLE Teilnehmer
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE has_player_stats SET " +
                "games_played = games_played + 1, " +
                "total_playtime_seconds = total_playtime_seconds + ? " +
                "WHERE uuid = ?")) {
            for (UUID uuid : allParticipants) {
                ps.setLong(1, durationSeconds);
                ps.setString(2, uuid.toString());
                ps.addBatch();
            }
            ps.executeBatch();
        }

        // Win-Spalte nur für die Gewinner
        if (seekerWon) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE has_player_stats SET seeker_wins = seeker_wins + 1 WHERE uuid = ?")) {
                ps.setString(1, seekerUuid.toString());
                ps.executeUpdate();
            }
        } else {
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE has_player_stats SET hider_wins = hider_wins + 1 WHERE uuid = ?")) {
                for (UUID uuid : allParticipants) {
                    if (uuid.equals(seekerUuid)) continue;
                    ps.setString(1, uuid.toString());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }

        // Kills & Deaths
        if (!kills.isEmpty()) {
            try (PreparedStatement psK = conn.prepareStatement(
                        "UPDATE has_player_stats SET kills = kills + 1 WHERE uuid = ?");
                 PreparedStatement psD = conn.prepareStatement(
                        "UPDATE has_player_stats SET deaths = deaths + 1 WHERE uuid = ?")) {
                for (KillEntry kill : kills) {
                    psK.setString(1, kill.killerUuid().toString());
                    psK.addBatch();
                    psD.setString(1, kill.victimUuid().toString());
                    psD.addBatch();
                }
                psK.executeBatch();
                psD.executeBatch();
            }
        }
    }

    public boolean isEnabled() { return enabled; }
}
