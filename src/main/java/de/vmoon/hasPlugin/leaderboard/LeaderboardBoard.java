package de.vmoon.hasPlugin.leaderboard;

import de.vmoon.hasPlugin.HasPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public class LeaderboardBoard {

    private static final int    LINES         = 10;
    private static final double LINE_SPACING  = 0.28;

    // Eine Trefferflaeche ueber der ganzen Kopfzeile. Welche Haelfte gemeint ist,
    // wird aus Sicht des Spielers berechnet (siehe isRightOfCenter).
    private static final float  BUTTON_WIDTH  = 3.0f;
    private static final float  BUTTON_HEIGHT = 0.8f;
    private static final double BUTTON_OFFSET = 0.25;

    private static final long   SCROLL_MILLIS = 9_500; // knapp unter 10s, damit das 5s-Raster passt

    private final HasPlugin plugin;
    private final Location  origin;
    private final String    worldName;
    private volatile LeaderboardPage page;
    private volatile long nextAutoScroll = System.currentTimeMillis() + SCROLL_MILLIS;

    // Es werden nur UUIDs gespeichert. Die Entities werden bei jedem Update im Region-Thread neu gesucht,
    // damit nach dem Entladen eines Chunks keine veralteten Objekte benutzt werden.
    private final List<UUID> armorStandIds = new CopyOnWriteArrayList<>();
    private volatile UUID buttonId;

    /** Die zwei festen Buttons aus Version 3.0.x. Werden beim ersten Update entfernt. */
    private final List<UUID> oldButtonIds = new CopyOnWriteArrayList<>();

    private record Parts(List<ArmorStand> lines, Interaction button) {}

    // ─── Konstruktoren ───────────────────────────────────────────────

    /** Neues Board – muss im Region-Thread der Position aufgerufen werden. */
    public LeaderboardBoard(HasPlugin plugin, Location origin, LeaderboardPage startPage) {
        this.plugin = plugin;
        this.origin = origin.clone();
        this.worldName = origin.getWorld().getName();
        this.page   = startPage;
        spawnEntities();
    }

    /**
     * Gespeichertes Board – die Entities existieren schon in der Welt.
     *
     * @param buttonId null bei Boards aus Version 3.0.x, die werden beim ersten Update umgebaut
     */
    public LeaderboardBoard(HasPlugin plugin, Location origin, LeaderboardPage page,
                            List<UUID> armorStandIds, UUID buttonId, List<UUID> oldButtonIds) {
        this.plugin = plugin;
        this.origin = origin.clone();
        this.worldName = origin.getWorld().getName();
        this.page   = page;
        this.armorStandIds.addAll(armorStandIds);
        this.buttonId = buttonId;
        this.oldButtonIds.addAll(oldButtonIds);
    }

    // ─── Entity Spawn ────────────────────────────────────────────────────

    private Parts spawnEntities() {
        World world = origin.getWorld();
        double topY = origin.getY() + (LINES * LINE_SPACING) / 2.0;

        List<ArmorStand> lines = new ArrayList<>();
        for (int i = 0; i <= LINES; i++) {
            double y = topY - i * LINE_SPACING;
            lines.add(spawnArmorStand(new Location(world, origin.getX(), y, origin.getZ(), origin.getYaw(), 0)));
        }
        Interaction button = world.spawn(
                new Location(world, origin.getX(), topY + BUTTON_OFFSET, origin.getZ()), Interaction.class, e -> {
            e.setInteractionWidth(BUTTON_WIDTH);
            e.setInteractionHeight(BUTTON_HEIGHT);
            e.setResponsive(true); // Arm schwingt beim Klick
            e.setPersistent(true);
        });

        armorStandIds.clear();
        armorStandIds.addAll(lines.stream().map(Entity::getUniqueId).toList());
        buttonId = button.getUniqueId();
        oldButtonIds.clear();
        return new Parts(lines, button);
    }

    private ArmorStand spawnArmorStand(Location loc) {
        return loc.getWorld().spawn(loc, ArmorStand.class, as -> {
            as.setVisible(false);
            as.setGravity(false);
            as.setCustomNameVisible(false);
            as.setMarker(true);
            as.setPersistent(true);
            as.customName(Component.empty());
        });
    }

    // ─── Entities suchen (nur im Region-Thread) ──────────────────────────

    /** @return alle Teile oder null, wenn etwas vom Board fehlt. */
    private Parts findEntities() {
        World world = origin.getWorld();
        if (buttonId == null || !(world.getEntity(buttonId) instanceof Interaction button)) return null;

        List<ArmorStand> lines = new ArrayList<>();
        for (UUID id : armorStandIds) {
            if (world.getEntity(id) instanceof ArmorStand as) lines.add(as);
        }
        return lines.size() == LINES + 1 ? new Parts(lines, button) : null;
    }

    /** Prueft auch die Nachbar-Chunks, weil die alten Buttons 0.7 Bloecke neben der Mitte lagen. */
    private boolean areEntitiesLoaded() {
        World world = origin.getWorld();
        int chunkZ = origin.getBlockZ() >> 4;
        for (int blockX = origin.getBlockX() - 1; blockX <= origin.getBlockX() + 1; blockX++) {
            int chunkX = blockX >> 4;
            if (!world.isChunkLoaded(chunkX, chunkZ)) return false;
            if (!world.getChunkAt(chunkX, chunkZ).isEntitiesLoaded()) return false;
        }
        return true;
    }

    private void removeEntities() {
        List<UUID> ids = new ArrayList<>(armorStandIds);
        ids.addAll(oldButtonIds);
        if (buttonId != null) ids.add(buttonId);
        for (UUID id : ids) {
            Entity entity = origin.getWorld().getEntity(id);
            if (entity != null) entity.remove();
        }
    }

    // ─── Anzeige aktualisieren ────────────────────────────────────────────

    /**
     * Schreibt die Zeilen im richtigen Region-Thread. Von ueberall aufrufbar.
     * null als entries = Board komplett ausblenden (hide-during-game).
     *
     * @param forPage   Seite, zu der die Eintraege gehoeren. Wurde inzwischen geblaettert, passiert nichts.
     * @param onRespawn wird aufgerufen, wenn das Board neu erstellt wurde (z.B. nach /kill oder einem Update)
     */
    public void refresh(LeaderboardPage forPage, List<LeaderboardEntry> entries, Runnable onRespawn) {
        if (!origin.isWorldLoaded()) return;
        Bukkit.getRegionScheduler().run(plugin, origin, task -> {
            if (page != forPage) return;
            Parts parts = findEntities();
            if (parts == null) {
                if (!areEntitiesLoaded()) return; // naechster Versuch beim naechsten Update
                removeEntities();
                parts = spawnEntities();
                onRespawn.run();
            }
            // Ausgeblendet darf die Trefferflaeche keine Schlaege abfangen
            parts.button().setInteractionWidth(entries != null ? BUTTON_WIDTH : 0f);
            parts.button().setInteractionHeight(entries != null ? BUTTON_HEIGHT : 0f);
            writeLines(parts.lines(), forPage, entries);
        });
    }

    private void writeLines(List<ArmorStand> lines, LeaderboardPage forPage, List<LeaderboardEntry> entries) {
        // null = komplett ausblenden (kein Header, keine Zeilen)
        if (entries == null) {
            for (ArmorStand as : lines) setLine(as, null);
            return;
        }

        // Header
        setLine(lines.get(0), Component.text("[", NamedTextColor.GRAY)
                .append(Component.text("\u25C4", NamedTextColor.YELLOW))
                .append(Component.text("] ", NamedTextColor.GRAY))
                .append(Component.text(forPage.getTitle(), NamedTextColor.GOLD, TextDecoration.BOLD))
                .append(Component.text(" [", NamedTextColor.GRAY))
                .append(Component.text("\u25BA", NamedTextColor.YELLOW))
                .append(Component.text("]", NamedTextColor.GRAY)));

        String[] medals = {"\uD83E\uDD47", "\uD83E\uDD48", "\uD83E\uDD49"};
        for (int i = 1; i <= LINES; i++) {
            if (i > entries.size()) { setLine(lines.get(i), null); continue; }

            LeaderboardEntry e = entries.get(i - 1);
            String prefix = e.rank() <= 3 ? medals[e.rank() - 1] + " " : e.rank() + ". ";
            NamedTextColor color = switch (e.rank()) {
                case 1  -> NamedTextColor.GOLD;
                case 2  -> NamedTextColor.GRAY;
                case 3  -> NamedTextColor.RED;
                default -> NamedTextColor.WHITE;
            };
            setLine(lines.get(i), Component.text(prefix + e.name(), color)
                    .append(Component.text("  " + formatValue(forPage, e.value()), NamedTextColor.AQUA)));
        }
    }

    private void setLine(ArmorStand as, Component text) {
        as.customName(text != null ? text : Component.empty());
        as.setCustomNameVisible(text != null);
    }

    private String formatValue(LeaderboardPage forPage, long value) {
        if (forPage == LeaderboardPage.PLAYTIME) {
            long hours = value / 3600;
            long mins  = (value % 3600) / 60;
            return hours > 0 ? hours + "h " + mins + "m" : mins + "m";
        }
        return String.valueOf(value);
    }

    // ─── Seitenwechsel ──────────────────────────────────────────────────

    /** Blaettert automatisch weiter, aber fruehestens 10s nach dem letzten Wechsel oder Klick. */
    public void autoScroll() {
        if (System.currentTimeMillis() >= nextAutoScroll) setPage(page.next());
    }

    /** Rechts von der Mitte = naechste Seite, links = vorherige. */
    public void click(Location eye) {
        setPage(isRightOfCenter(eye, origin) ? page.next() : page.prev());
    }

    private void setPage(LeaderboardPage newPage) {
        page = newPage;
        nextAutoScroll = System.currentTimeMillis() + SCROLL_MILLIS;
    }

    /**
     * Schaut der Spieler rechts oder links an der Mitte vorbei?
     * Der Text dreht sich immer zum Spieler, deshalb zaehlt nur seine Blickrichtung und nicht die Himmelsrichtung.
     */
    static boolean isRightOfCenter(Location eye, Location center) {
        double toCenterX = center.getX() - eye.getX();
        double toCenterZ = center.getZ() - eye.getZ();
        double yaw   = Math.toRadians(eye.getYaw());
        double lookX = -Math.sin(yaw);
        double lookZ =  Math.cos(yaw);
        return lookZ * toCenterX - lookX * toCenterZ > 0;
    }

    public boolean isButton(UUID id) { return id.equals(buttonId); }

    // ─── Entfernen ────────────────────────────────────────────────────────

    public void remove() {
        Bukkit.getRegionScheduler().run(plugin, origin, task -> removeEntities());
    }

    // ─── Getter ──────────────────────────────────────────────────────────

    public Location        getOrigin()        { return origin.clone(); }
    public String          getWorldName()     { return worldName; }
    public LeaderboardPage getPage()          { return page; }
    public List<UUID>      getArmorStandIds() { return armorStandIds; }
    public UUID            getButtonId()      { return buttonId; }
    public List<UUID>      getOldButtonIds()  { return oldButtonIds; }

    /** Quadrierte Entfernung, oder Double.MAX_VALUE in einer anderen Welt. */
    public double distanceSquared(Location loc) {
        if (!origin.isWorldLoaded() || !origin.getWorld().equals(loc.getWorld())) return Double.MAX_VALUE;
        return origin.distanceSquared(loc);
    }

    public Player findNearestPlayer(double radius) {
        Player nearest = null;
        double best = radius * radius;
        for (Player p : Bukkit.getOnlinePlayers()) {
            double d = distanceSquared(p.getLocation());
            if (d <= best) { best = d; nearest = p; }
        }
        return nearest;
    }
}
