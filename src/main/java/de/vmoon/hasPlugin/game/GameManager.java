package de.vmoon.hasPlugin.game;

import de.vmoon.hasPlugin.HasPlugin;
import de.vmoon.hasPlugin.commands.HasCommand;
import de.vmoon.hasPlugin.manager.ConfigManager;
import de.vmoon.hasPlugin.manager.LanguageManager;
import de.vmoon.hasPlugin.manager.NametagManager;
import de.vmoon.hasPlugin.manager.StatisticsManager;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Steuert den Ablauf einer Runde.
 *
 * Threads (wichtig fuer Folia):
 * - Start, Ende und Phasenwechsel laufen immer ueber runGlobal(), also nie gleichzeitig.
 * - Alles, was einen Spieler veraendert, laeuft ueber runFor(player, ...).
 * - Events kommen aus beliebigen Region-Threads, deshalb volatile und Concurrent-Sets.
 */
public class GameManager implements Listener {

    public static final int MAX_COUNTDOWN_SECONDS = 3600;

    private static final String OWNER = "VoidableMoon884";

    private final HasPlugin plugin;
    private final LanguageManager lang;
    private final ConfigManager cfg;
    private final TeleportManager teleportManager;
    private final NametagManager nametagManager;
    private final StatisticsManager statisticsManager;

    /** Markiert Spieler, die noch Effekte/Items/Spielmodus aus einer Runde haben. Uebersteht Quit und Neustart. */
    private final NamespacedKey inRoundKey;

    private volatile GameState state = GameState.IDLE;
    private volatile Player seeker        = null;
    private volatile Player pendingSeeker = null;

    /** Sucher der letzten Runde. Bleibt nach dem Rundenende stehen, damit er nicht direkt wieder gezogen wird. */
    private volatile UUID lastSeeker = null;

    private final AtomicInteger countdownTime = new AtomicInteger(0);
    private final AtomicInteger huntingTime   = new AtomicInteger(0);

    /** Maximale Jagd-Dauer in Sekunden (0 = kein auto-end). */
    private final AtomicInteger maxHuntingSeconds = new AtomicInteger(0);

    private ScheduledTask countdownTask = null;
    private ScheduledTask huntingTask   = null;

    private final Set<UUID> playersVoted        = ConcurrentHashMap.newKeySet();
    private final Set<UUID> playersThisRound    = ConcurrentHashMap.newKeySet();
    private final Set<UUID> foundPlayers        = ConcurrentHashMap.newKeySet();
    private final Set<UUID> disconnectedPlayers = ConcurrentHashMap.newKeySet();

    private volatile boolean voteSkipTriggered = false;

    private long gameStartTime = 0;
    private final List<StatisticsManager.KillEntry> killsThisRound = new CopyOnWriteArrayList<>();

    public GameManager(HasPlugin plugin) {
        this.plugin            = plugin;
        this.lang              = plugin.getLanguageManager();
        this.cfg               = plugin.getConfigManager();
        this.teleportManager   = new TeleportManager(plugin);
        this.nametagManager    = plugin.getNametagManager();
        this.statisticsManager = plugin.getStatisticsManager();
        this.inRoundKey        = new NamespacedKey(plugin, "in_round");
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    // ─── SCHEDULER ───────────────────────────────────────────────────────────

    private void runGlobal(Runnable action) {
        Bukkit.getGlobalRegionScheduler().run(plugin, task -> action.run());
    }

    private void runFor(Player player, Runnable action) {
        player.getScheduler().run(plugin, task -> action.run(), null);
    }

    // ─── SPIELSTART ──────────────────────────────────────────────────────────

    public void startGame(int time) {
        runGlobal(() -> startRound(time));
    }

    private void startRound(int time) {
        if (state != GameState.IDLE) return;

        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        Location spawn = teleportManager.getSpawnLocation();
        if (players.size() < 2 || spawn == null) return;

        HasCommand hasCmd    = plugin.getHasCommand();
        String ownerOverride = hasCmd != null ? hasCmd.consumeOwnerRoleOverride() : null;

        // Die Auswahl mit /has select gilt nur fuer diese eine Runde
        Player selected = pendingSeeker != null ? Bukkit.getPlayer(pendingSeeker.getUniqueId()) : null;
        pendingSeeker = null;
        Player newSeeker = selected != null ? selected : selectSeekerWithOverride(players, ownerOverride);
        lastSeeker = newSeeker.getUniqueId();

        clearRoundData();
        seeker = newSeeker;
        for (Player p : players) playersThisRound.add(p.getUniqueId());
        countdownTime.set(time);
        gameStartTime = System.currentTimeMillis();
        maxHuntingSeconds.set(cfg.isAutoEndEnabled() ? cfg.getAutoEndMinutes() * 60 : 0);
        state = GameState.HIDING;

        setPvp(false);
        nametagManager.hideAllNametags();

        boolean glowing = cfg.isSeekerGlowingEnabled();
        for (Player player : players) {
            boolean isSeeker = isSeeker(player);
            runFor(player, () -> {
                player.getPersistentDataContainer().set(inRoundKey, PersistentDataType.BOOLEAN, true);
                player.setGameMode(GameMode.ADVENTURE);
                player.getInventory().clear();
                player.setLevel(time);
                if (isSeeker) {
                    giveBlindness(player, time);
                    player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, PotionEffect.INFINITE_DURATION, 1, false, false));
                    if (glowing) player.setGlowing(true);
                } else {
                    giveSlowness(player);
                }
                giveSaturation(player);
                player.teleportAsync(spawn);
            });
        }

        Bukkit.broadcast(lang.component("game_start", "seeker", newSeeker.getName()));
        broadcastRemainingTime(time);
        startCountdown();
    }

    /** Zufaelliger Sucher nach denselben Regeln wie beim Rundenstart. */
    public Player randomSeeker() {
        return selectSeekerWithOverride(new ArrayList<>(Bukkit.getOnlinePlayers()), null);
    }

    /** Bei mehr als zwei Spielern ist der Sucher der letzten Runde nicht direkt wieder dran. */
    private Player selectSeekerWithOverride(List<Player> online, String override) {
        Player owner = Bukkit.getPlayerExact(OWNER);
        if ("seeker".equals(override) && owner != null) return owner;

        List<Player> candidates = new ArrayList<>(online);
        if ("hider".equals(override) && owner != null) candidates.remove(owner);
        if (online.size() > 2) candidates.removeIf(p -> p.getUniqueId().equals(lastSeeker));
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }

    // ─── COUNTDOWN ───────────────────────────────────────────────────────────

    private void startCountdown() {
        countdownTask = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            int t = Math.max(countdownTime.decrementAndGet(), 0);
            for (Player player : Bukkit.getOnlinePlayers()) runFor(player, () -> player.setLevel(t));
            if (shouldBroadcast(t)) broadcastRemainingTime(t);
            if (t == 0) {
                cancelCountdown();
                startHunting();
            }
        }, 20L, 20L);
    }

    private boolean shouldBroadcast(int t) {
        return (t >= 1 && t <= 10) || t == 20 || t == 30 || t == 40 || t == 50
                || t == 60 || t == 90 || t == 120 || t == 150 || t == 180 || t == 200;
    }

    private void broadcastRemainingTime(int t) {
        Bukkit.broadcast(lang.component(t == 1 ? "timer_broadcast_one" : "timer_broadcast", "time", String.valueOf(t)));
    }

    private void cancelCountdown() {
        if (countdownTask != null) { countdownTask.cancel(); countdownTask = null; }
    }

    // ─── JAGD-PHASE ──────────────────────────────────────────────────────────

    private void startHunting() {
        state = GameState.HUNTING;
        huntingTime.set(0);
        playersVoted.clear();
        voteSkipTriggered = false;

        setPvp(true);
        Player currentSeeker = seeker;
        runFor(currentSeeker, () -> {
            currentSeeker.removePotionEffect(PotionEffectType.BLINDNESS);
            giveItems(currentSeeker);
        });
        Bukkit.broadcast(lang.component("timer_end"));

        huntingTask = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            int elapsed = huntingTime.incrementAndGet();
            int maxSec  = maxHuntingSeconds.get();
            updateHuntingBar(elapsed, maxSec);
            if (maxSec > 0 && elapsed >= maxSec) {
                Bukkit.broadcast(lang.component("auto_end_time_up"));
                finishRound(false);
            }
        }, 20L, 20L);
    }

    private void updateHuntingBar(int elapsed, int maxSec) {
        Component bar = lang.component(maxSec > 0 ? "action_bar_time_max" : "action_bar_time",
                "time", formatTime(elapsed), "max", formatTime(maxSec));

        float progress = maxSec > 0 ? Math.clamp(1f - ((float) elapsed / maxSec), 0f, 1f) : 0f;
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendActionBar(bar);
            runFor(player, () -> {
                player.setExp(progress);
                player.setLevel(0);
            });
        }
    }

    public static String formatTime(int totalSeconds) {
        int minutes = totalSeconds / 60;
        int secs    = totalSeconds % 60;
        if (minutes > 0 && secs > 0) return minutes + "m " + secs + "s";
        if (minutes > 0)             return minutes + "m";
        return secs + "s";
    }

    private void cancelHuntingTask() {
        if (huntingTask != null) { huntingTask.cancel(); huntingTask = null; }
    }

    // ─── MAXTIME LIVE-UPDATE ─────────────────────────────────────────────────

    public void setMaxHuntingSeconds(int seconds) { maxHuntingSeconds.set(seconds); }
    public int  getMaxHuntingSeconds()            { return maxHuntingSeconds.get(); }

    // ─── SPIELENDE ───────────────────────────────────────────────────────────

    public void endGame(boolean seekerWon) {
        runGlobal(() -> finishRound(seekerWon));
    }

    /** Nur aus dem Global-Thread aufrufen. */
    private void finishRound(boolean seekerWon) {
        if (!isRoundActive()) return;
        state = GameState.ENDING;
        cancelCountdown();
        cancelHuntingTask();

        Player finalSeeker = seeker;
        Set<UUID> participants = new HashSet<>(playersThisRound);
        participants.removeAll(disconnectedPlayers);
        statisticsManager.saveGame(finalSeeker.getUniqueId(), seekerWon,
                gameStartTime, System.currentTimeMillis(), killsThisRound, participants);

        setPvp(false);
        for (Player p : Bukkit.getOnlinePlayers()) runFor(p, () -> clearRoundEffects(p));
        nametagManager.showAllNametags();

        if (seekerWon) {
            Bukkit.broadcast(lang.component("game_end_seeker_wins", "seeker", finalSeeker.getName()));
            showEndTitle(lang.get("title_seeker_wins"),
                    lang.get("title_seeker_wins_sub", "seeker", finalSeeker.getName()), true);
        } else {
            Bukkit.broadcast(lang.component("game_end_hiders_win"));
            showEndTitle(lang.get("title_hiders_win"), lang.get("title_hiders_win_sub"), false);
        }

        Bukkit.getGlobalRegionScheduler().runDelayed(plugin, task -> {
            for (Player p : Bukkit.getOnlinePlayers()) runFor(p, () -> restorePlayer(p, true));
            reset();
        }, 20L * 5);
    }

    public void cancelGame() {
        runGlobal(() -> {
            if (!isRoundActive()) return;
            cancelCountdown();
            cancelHuntingTask();
            setPvp(false);
            for (Player p : Bukkit.getOnlinePlayers()) runFor(p, () -> restorePlayer(p, false));
            nametagManager.showAllNametags();
            Bukkit.broadcast(lang.component("game_stop"));
            reset();
        });
    }

    private void reset() {
        clearRoundData();
        seeker = null;
        state = GameState.IDLE;
    }

    private void clearRoundData() {
        playersVoted.clear();
        voteSkipTriggered = false;
        playersThisRound.clear();
        foundPlayers.clear();
        disconnectedPlayers.clear();
        killsThisRound.clear();
        huntingTime.set(0);
        countdownTime.set(0);
        maxHuntingSeconds.set(0);
        gameStartTime = 0;
    }

    // ─── EVENTS ──────────────────────────────────────────────────────────────

    /** Verhindert, dass der Sucher waehrend der Runde Items droppen kann. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        if (isRoundActive() && isSeeker(event.getPlayer())) event.setCancelled(true);
    }

    /**
     * Selektives PvP: Sucher ↔ Hider erlaubt, Hider ↔ Hider verboten.
     * Prueft den Verursacher, damit auch Pfeile, Traenke usw. erfasst werden.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (state != GameState.HUNTING) return;
        if (!(event.getEntity() instanceof Player victim)) return;
        if (!(event.getDamageSource().getCausingEntity() instanceof Player damager)) return;
        if (damager.equals(victim) || isSeeker(damager) || isSeeker(victim)) return;
        event.setCancelled(true);
    }

    /** Behandelt Spieler, die waehrend oder nach einer Runde joinen oder rejoinen. */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uid = player.getUniqueId();

        if (!isRoundActive()) {
            // Hat die Runde verlassen und das Ende verpasst: Items, Effekte und Spielmodus zuruecksetzen
            runFor(player, () -> { if (hasRoundLeftovers(player)) restorePlayer(player, true); });
            return;
        }

        if (playersThisRound.contains(uid)) {
            disconnectedPlayers.remove(uid);
            runFor(player, () -> {
                nametagManager.hideNametagsForPlayer(player);
                giveSaturation(player);
                if (foundPlayers.contains(uid)) {
                    player.setGameMode(GameMode.SPECTATOR);
                } else {
                    player.setGameMode(GameMode.ADVENTURE);
                    giveSlowness(player);
                }
            });
        } else {
            runFor(player, () -> {
                if (hasRoundLeftovers(player)) restorePlayer(player, true);
                player.getPersistentDataContainer().set(inRoundKey, PersistentDataType.BOOLEAN, true);
                player.setGameMode(GameMode.SPECTATOR);
                nametagManager.hideNametagsForPlayer(player);
                player.sendMessage(lang.component("mid_game_join_spectator"));
            });
        }
    }

    /** Sucher weg → Hider gewinnen. Hider weg → zaehlt nicht mehr mit. */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        nametagManager.forget(player);
        if (!isRoundActive() || !playersThisRound.contains(player.getUniqueId())) return;

        disconnectedPlayers.add(player.getUniqueId());
        playersVoted.remove(player.getUniqueId());

        boolean seekerLeft = isSeeker(player);
        runGlobal(() -> {
            if (!isRoundActive()) return;
            if (seekerLeft) {
                Bukkit.broadcast(lang.component("seeker_left"));
                finishRound(false);
            } else {
                checkRound();
            }
        });
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player died = event.getEntity();
        UUID uid = died.getUniqueId();
        if (!isRoundActive() || !playersThisRound.contains(uid)) return;

        // Sonst liegen Schwert und Bogen des Suchers fuer alle auf dem Boden
        event.getDrops().clear();
        event.setDroppedExp(0);

        Player killer = died.getKiller();
        if (killer != null && !killer.equals(died)) {
            killsThisRound.add(new StatisticsManager.KillEntry(
                    killer.getUniqueId(), uid, System.currentTimeMillis()));
        }

        if (isSeeker(died)) {
            endGame(false);
            return;
        }
        foundPlayers.add(uid);
        playersVoted.remove(uid);
        runFor(died, () -> died.setGameMode(GameMode.SPECTATOR));
        runGlobal(this::checkRound);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (state != GameState.HIDING || !event.hasChangedBlock()) return;
        if (isSeeker(event.getPlayer())) event.setCancelled(true);
    }

    /** Spieler koennen kein Ackerland zertrampeln. Gilt immer, nicht nur waehrend einer Runde. */
    @EventHandler(ignoreCancelled = true)
    public void onFarmlandTrample(PlayerInteractEvent event) {
        if (event.getAction() != Action.PHYSICAL || !cfg.isFarmlandProtected()) return;
        Block block = event.getClickedBlock();
        if (block != null && block.getType() == Material.FARMLAND) event.setCancelled(true);
    }

    /** Dasselbe fuer Mobs, auch fuer Reittiere mit einem Spieler. */
    @EventHandler(ignoreCancelled = true)
    public void onMobFarmlandTrample(EntityInteractEvent event) {
        if (cfg.isFarmlandProtected() && event.getBlock().getType() == Material.FARMLAND) event.setCancelled(true);
    }

    // ─── WIN-CHECK ───────────────────────────────────────────────────────────

    /** Nur aus dem Global-Thread aufrufen. */
    private void checkRound() {
        if (!isRoundActive()) return;
        if (countAliveHiders() == 0) finishRound(true);
        else checkVotes();
    }

    private boolean isAliveHider(UUID uid) {
        Player s = seeker;
        return playersThisRound.contains(uid)
                && !foundPlayers.contains(uid)
                && !disconnectedPlayers.contains(uid)
                && (s == null || !s.getUniqueId().equals(uid));
    }

    private int countAliveHiders() {
        return (int) playersThisRound.stream().filter(this::isAliveHider).count();
    }

    // ─── VOTE / UNVOTE ───────────────────────────────────────────────────────

    public enum VoteResult   { ACCEPTED, SKIPPED, ALREADY_VOTED, NOT_ALLOWED }
    public enum UnvoteResult { REMOVED, NOT_VOTED, TOO_LATE }

    /** Nur lebende Hider duerfen voten, nicht der Sucher und keine Zuschauer. */
    public synchronized VoteResult castVote(Player voter) {
        if (!isAliveHider(voter.getUniqueId())) return VoteResult.NOT_ALLOWED;
        if (!playersVoted.add(voter.getUniqueId())) return VoteResult.ALREADY_VOTED;
        return checkVotes() ? VoteResult.SKIPPED : VoteResult.ACCEPTED;
    }

    public synchronized UnvoteResult castUnvote(Player voter) {
        if (voteSkipTriggered) return UnvoteResult.TOO_LATE;
        if (!playersVoted.remove(voter.getUniqueId())) return UnvoteResult.NOT_VOTED;
        return UnvoteResult.REMOVED;
    }

    private synchronized boolean checkVotes() {
        if (state != GameState.HIDING || playersVoted.isEmpty()) return false;
        if (playersVoted.size() < countAliveHiders()) return false;
        playersVoted.clear();
        voteSkipTriggered = true;
        if (skipToFive()) Bukkit.broadcast(lang.component("vote_success"));
        return true;
    }

    /** @return false, wenn der Timer nicht laeuft oder schon bei 5 Sekunden oder weniger ist. */
    public boolean skipToFive() {
        if (state != GameState.HIDING) return false;
        return countdownTime.getAndUpdate(t -> Math.min(t, 5)) > 5;
    }

    /** @return die neue Restzeit in Sekunden. */
    public int addTime(int seconds) {
        int newTime = countdownTime.updateAndGet(t -> Math.min(t + seconds, MAX_COUNTDOWN_SECONDS));
        voteSkipTriggered = false;
        Player s = seeker;
        if (s != null) {
            runFor(s, () -> {
                if (state != GameState.HIDING) return;
                s.removePotionEffect(PotionEffectType.BLINDNESS);
                giveBlindness(s, newTime);
            });
        }
        return newTime;
    }

    // ─── HILFSMETHODEN ───────────────────────────────────────────────────────

    public boolean isRoundActive() {
        GameState s = state;
        return s == GameState.HIDING || s == GameState.HUNTING;
    }

    private boolean isSeeker(Player player) {
        Player s = seeker;
        return s != null && s.getUniqueId().equals(player.getUniqueId());
    }

    private void giveBlindness(Player player, int seconds) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, (seconds + 2) * 20, 1, false, false, false));
    }

    private void giveSlowness(Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, PotionEffect.INFINITE_DURATION, 0, false, false));
    }

    private void giveSaturation(Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.SATURATION, PotionEffect.INFINITE_DURATION, 0, false, false));
    }

    private void giveItems(Player player) {
        boolean instaKill = cfg.isOneHitKillEnabled();

        // Schwert
        ItemStack sword = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta swordMeta = sword.getItemMeta();
        swordMeta.addEnchant(Enchantment.SHARPNESS, instaKill ? 255 : 5, true);
        sword.setItemMeta(swordMeta);

        // Bogen: bei Insta-Kill Power 255, immer Infinity
        ItemStack bow = new ItemStack(Material.BOW);
        ItemMeta bowMeta = bow.getItemMeta();
        bowMeta.addEnchant(Enchantment.POWER, instaKill ? 255 : 3, true);
        bowMeta.addEnchant(Enchantment.INFINITY, 1, true);
        bow.setItemMeta(bowMeta);

        // Bei Infinity reicht 1 Pfeil
        player.getInventory().addItem(sword, bow, new ItemStack(Material.ARROW, 1));
    }

    private boolean hasRoundLeftovers(Player player) {
        return player.getPersistentDataContainer().has(inRoundKey);
    }

    private void clearRoundEffects(Player player) {
        player.removePotionEffect(PotionEffectType.SLOWNESS);
        player.removePotionEffect(PotionEffectType.STRENGTH);
        player.removePotionEffect(PotionEffectType.SATURATION);
        player.removePotionEffect(PotionEffectType.BLINDNESS);
        player.setGlowing(false);
        player.setExp(0f);
        player.setLevel(0);
    }

    private void restorePlayer(Player player, boolean teleport) {
        clearRoundEffects(player);
        player.setGameMode(GameMode.ADVENTURE);
        player.getInventory().clear();
        player.getPersistentDataContainer().remove(inRoundKey);
        Location spawn = teleportManager.getSpawnLocation();
        if (teleport && spawn != null) player.teleportAsync(spawn);
    }

    private void setPvp(boolean enabled) {
        World world = Bukkit.getWorld(cfg.getWorld());
        if (world != null) world.setGameRule(GameRules.PVP, enabled);
    }

    private void showEndTitle(String titleText, String subtitleText, boolean seekerWon) {
        Component title = Component.text(stripLegacy(titleText),
                seekerWon ? NamedTextColor.RED : NamedTextColor.GREEN, TextDecoration.BOLD);
        Component subtitle = Component.text(stripLegacy(subtitleText),
                seekerWon ? NamedTextColor.YELLOW : NamedTextColor.WHITE);
        Title t = Title.title(title, subtitle,
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofMillis(500)));
        for (Player p : Bukkit.getOnlinePlayers()) p.showTitle(t);
    }

    private String stripLegacy(String input) {
        return input.replaceAll("§[0-9a-fk-orA-FK-OR]", "");
    }

    // ─── GETTER / SETTER ─────────────────────────────────────────────────────

    public GameState getState()              { return state; }
    public Player    getSeeker()             { return seeker; }
    public void      setSeeker(Player p)     { this.pendingSeeker = p; }
    public Player    getPendingSeeker()      { return pendingSeeker; }
    public int  getCountdownTime()           { return countdownTime.get(); }
    public int  getHuntingTime()             { return huntingTime.get(); }
    public int  getVoteCount()               { return playersVoted.size(); }
    public int  getRequiredVotes()           { return countAliveHiders(); }
    public TeleportManager getTeleportManager() { return teleportManager; }
}
