package de.vmoon.hasPlugin;

import de.vmoon.hasPlugin.commands.HasCommand;
import de.vmoon.hasPlugin.game.GameManager;
import de.vmoon.hasPlugin.leaderboard.LeaderboardManager;
import de.vmoon.hasPlugin.manager.*;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.plugin.java.JavaPlugin;

public final class HasPlugin extends JavaPlugin {

    private static HasPlugin instance;
    private ConfigManager      configManager;
    private LanguageManager    languageManager;
    private NametagManager     nametagManager;
    private StatisticsManager  statisticsManager;
    private GameManager        gameManager;
    private LeaderboardManager leaderboardManager;
    private HasCommand         hasCommand;
    private UpdateChecker      updateChecker;

    @Override
    public void onEnable() {
        instance = this;

        new Metrics(this, 24385);

        configManager      = new ConfigManager(this);
        languageManager    = new LanguageManager(this, configManager);
        nametagManager     = new NametagManager(this);
        statisticsManager  = new StatisticsManager(this);
        gameManager        = new GameManager(this);
        leaderboardManager = new LeaderboardManager(this);
        hasCommand         = new HasCommand(this);

        // Update-Checker starten und als Listener registrieren
        updateChecker = new UpdateChecker(this);
        getServer().getPluginManager().registerEvents(updateChecker, this);
        updateChecker.checkAsync();

        getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event ->
                event.registrar().register("has", "HasPlugin Hauptbefehl", hasCommand));

        getLogger().info("HasPlugin v" + getPluginMeta().getVersion() + " geladen!");
    }

    @Override
    public void onDisable() {
        if (leaderboardManager != null) leaderboardManager.shutdown();
        if (statisticsManager  != null) statisticsManager.close();
        getLogger().info("HasPlugin deaktiviert.");
    }

    public static HasPlugin    getInstance()             { return instance; }
    public ConfigManager       getConfigManager()        { return configManager; }
    public LanguageManager     getLanguageManager()      { return languageManager; }
    public NametagManager      getNametagManager()       { return nametagManager; }
    public StatisticsManager   getStatisticsManager()    { return statisticsManager; }
    public GameManager         getGameManager()          { return gameManager; }
    public LeaderboardManager  getLeaderboardManager()   { return leaderboardManager; }
    public HasCommand          getHasCommand()           { return hasCommand; }
    public UpdateChecker       getUpdateChecker()        { return updateChecker; }
}
