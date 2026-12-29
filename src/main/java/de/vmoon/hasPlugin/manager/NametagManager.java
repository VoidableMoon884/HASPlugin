package de.vmoon.hasPlugin.manager;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Versteckt Nametags ueber ein Team, das nur die Clients kennen.
 *
 * Die Scoreboard-API geht nicht, weil Folia sie nicht unterstuetzt. Deshalb werden die Team-Pakete
 * vom Server selbst verschickt. Die Klassen dafuer sind nicht Teil der Paper-API und werden per
 * Reflection geholt. Aendert Minecraft sie, laeuft das Spiel weiter, nur die Nametags bleiben sichtbar.
 */
public class NametagManager {

    private static final String TEAM_NAME = "hasHide";

    private final Plugin plugin;

    /** Spieler, deren Client das Team kennt. Nur an die darf das Remove-Paket gehen. */
    private final Set<UUID> hiddenFor = ConcurrentHashMap.newKeySet();

    private volatile boolean available = false;

    private Constructor<?> newScoreboard;
    private Constructor<?> newTeam;
    private Method setVisibility;
    private Method setCollision;
    private Method getTeamPlayers;
    private Method createPacket;
    private Method addPlayerPacket;
    private Method removePacket;
    private Method send;
    private Field  connection;
    private Object neverVisible;
    private Object neverCollide;
    private Object actionAdd;

    public NametagManager(Plugin plugin) {
        this.plugin = plugin;
        try {
            loadServerClasses();
            available = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "Nametags koennen auf dieser Serverversion nicht versteckt werden.", e);
        }
    }

    private void loadServerClasses() throws ReflectiveOperationException {
        Class<?> scoreboard = Class.forName("net.minecraft.world.scores.Scoreboard");
        Class<?> team       = Class.forName("net.minecraft.world.scores.PlayerTeam");
        Class<?> visibility = Class.forName("net.minecraft.world.scores.Team$Visibility");
        Class<?> collision  = Class.forName("net.minecraft.world.scores.Team$CollisionRule");
        Class<?> packet     = Class.forName("net.minecraft.network.protocol.Packet");
        Class<?> teamPacket = Class.forName("net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket");
        Class<?> action     = Class.forName("net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket$Action");

        newScoreboard   = scoreboard.getConstructor();
        newTeam         = team.getConstructor(scoreboard, String.class);
        setVisibility   = team.getMethod("setNameTagVisibility", visibility);
        setCollision    = team.getMethod("setCollisionRule", collision);
        getTeamPlayers  = team.getMethod("getPlayers");
        createPacket    = teamPacket.getMethod("createAddOrModifyPacket", team, boolean.class);
        addPlayerPacket = teamPacket.getMethod("createPlayerPacket", team, String.class, action);
        removePacket    = teamPacket.getMethod("createRemovePacket", team);
        neverVisible    = visibility.getField("NEVER").get(null);
        neverCollide    = collision.getField("NEVER").get(null);
        actionAdd       = action.getField("ADD").get(null);

        connection = Class.forName("net.minecraft.server.level.ServerPlayer").getField("connection");
        send       = connection.getType().getMethod("send", packet);
    }

    public void hideAllNametags() {
        List<String> names = onlineNames();
        for (Player player : Bukkit.getOnlinePlayers()) sendCreate(player, names);
    }

    /**
     * Versteckt Nametags fuer einen einzelnen Spieler, der (re)joined.
     * Der Spieler bekommt das Team mit allen Namen, alle anderen bekommen seinen Namen dazu.
     */
    public void hideNametagsForPlayer(Player joining) {
        sendCreate(joining, onlineNames());
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.equals(joining) && hiddenFor.contains(other.getUniqueId()))
                sendPacket(other, () -> addPlayerPacket.invoke(null, createTeam(List.of()), joining.getName(), actionAdd));
        }
    }

    public void showAllNametags() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (hiddenFor.remove(player.getUniqueId()))
                sendPacket(player, () -> removePacket.invoke(null, createTeam(List.of())));
        }
        hiddenFor.clear();
    }

    /** Beim Quit aufrufen: Der Client vergisst das Team mit der Verbindung. */
    public void forget(Player player) {
        hiddenFor.remove(player.getUniqueId());
    }

    private void sendCreate(Player player, List<String> names) {
        hiddenFor.add(player.getUniqueId());
        sendPacket(player, () -> createPacket.invoke(null, createTeam(names), true));
    }

    private List<String> onlineNames() {
        return Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
    }

    // ─── Pakete ───────────────────────────────────────────────────────

    private interface PacketFactory { Object create() throws ReflectiveOperationException; }

    /** Das Team haengt an einem eigenen, leeren Scoreboard. Das echte Scoreboard des Servers bleibt unberuehrt. */
    @SuppressWarnings("unchecked")
    private Object createTeam(List<String> names) throws ReflectiveOperationException {
        Object team = newTeam.newInstance(newScoreboard.newInstance(), TEAM_NAME);
        setVisibility.invoke(team, neverVisible);
        setCollision.invoke(team, neverCollide);
        ((Collection<String>) getTeamPlayers.invoke(team)).addAll(names);
        return team;
    }

    private void sendPacket(Player player, PacketFactory factory) {
        if (!available) return;
        try {
            Object handle = player.getClass().getMethod("getHandle").invoke(player);
            Object conn   = connection.get(handle);
            if (conn != null) send.invoke(conn, factory.create());
        } catch (ReflectiveOperationException | LinkageError e) {
            available = false; // sonst kaeme der Fehler fuer jeden Spieler einzeln
            plugin.getLogger().log(Level.WARNING, "Nametag-Paket konnte nicht gesendet werden.", e);
        }
    }
}
