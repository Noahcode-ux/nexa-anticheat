package dev.noahcode.nexaac;

import dev.noahcode.nexaac.gui.AdminGUI;
import dev.noahcode.nexaac.manager.AdminModeManager;
import dev.noahcode.nexaac.manager.CheckManager;
import dev.noahcode.nexaac.manager.PlayerDataManager;
import dev.noahcode.nexaac.manager.PunishmentManager;
import dev.noahcode.nexaac.manager.TrapManager;
import dev.noahcode.nexaac.manager.BanHistoryManager;
import dev.noahcode.nexaac.manager.DatabaseManager;
import dev.noahcode.nexaac.manager.HistoryAndFreezeManager;
import dev.noahcode.nexaac.manager.StaffChatManager;
import dev.noahcode.nexaac.manager.AdminToolManager;
import dev.noahcode.nexaac.manager.UpdateManager;
import dev.noahcode.nexaac.manager.ReplayManager;
import dev.noahcode.nexaac.api.RestAPI;
import dev.noahcode.nexaac.command.NexaACCommand;
import dev.noahcode.nexaac.command.VerifyCommand;
import dev.noahcode.nexaac.listener.ChatListener;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.entity.Player;

public class NexaAC extends JavaPlugin {

    private static NexaAC instance;
    private UpdateManager updateManager;
    private ReplayManager replayManager;
    private CheckManager checkManager;
    private PlayerDataManager playerDataManager;
    private PunishmentManager punishmentManager;
    private AdminModeManager adminModeManager;
    private AdminGUI adminGUI;
    private HistoryAndFreezeManager historyAndFreezeManager;
    private TrapManager trapManager;
    private RestAPI restAPI;
    private StaffChatManager staffChatManager;
    private AdminToolManager adminToolManager;
    private BanHistoryManager banHistoryManager;
    private DatabaseManager databaseManager;
    private dev.noahcode.nexaac.physics.AsyncPhysicsEngine asyncPhysicsEngine;

    /**
     * Initializes NexaAC, its managers, integrations, commands, listeners, scheduled tasks, and configuration.
     */
    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();

        getLogger().info("====================================");
        getLogger().info("  NexaAC v" + getDescription().getVersion() + " starting...");
        getLogger().info("====================================");

        historyAndFreezeManager = new HistoryAndFreezeManager(this);
        playerDataManager = new PlayerDataManager(this);
        punishmentManager = new PunishmentManager(this);
        checkManager = new CheckManager(this);
        
        this.databaseManager = new DatabaseManager(this);
        try {
            this.databaseManager.connect();
        } catch (Exception e) {
            getLogger().severe("Failed to connect to MySQL! Ban history will not be saved correctly.");
        }
        
        adminModeManager = new AdminModeManager(this);
        adminGUI = new AdminGUI(this);
        trapManager = new TrapManager(this);
        staffChatManager = new StaffChatManager(this);
        adminToolManager = new AdminToolManager(this);
        banHistoryManager = new BanHistoryManager(this);
        replayManager = new ReplayManager(this);
        asyncPhysicsEngine = new dev.noahcode.nexaac.physics.AsyncPhysicsEngine(this);
        
        updateManager = new UpdateManager(this);
        updateManager.checkForUpdates();
        
        restAPI = new RestAPI(this);
        restAPI.start();

        NexaACCommand cmd = new NexaACCommand(this);
        getCommand("nexaac").setExecutor(cmd);
        getCommand("nexaac").setTabCompleter(cmd);
        getCommand("nac").setExecutor(cmd);
        getCommand("nac").setTabCompleter(cmd);
        
        VerifyCommand verifyCmd = new VerifyCommand(this);
        getCommand("verify").setExecutor(verifyCmd);
        
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);

        // Single global tick task to process arm animation swing-miss detection with zero scheduler overhead
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : getServer().getOnlinePlayers()) {
                PlayerData data = playerDataManager.getData(p);
                if (data != null) {
                    if (data.swungThisTick && data.triggerBotSwings > data.triggerBotHits) {
                        data.triggerBotSwings = 0;
                        data.triggerBotHits = 0;
                    }
                    data.swungThisTick = false;
                }
            }
        }, 1L, 1L);

        // First-run configuration sanity warnings & API key generation
        String apiVal = getConfig().getString("api.key", "");
        if (apiVal == null || apiVal.trim().isEmpty() || apiVal.equalsIgnoreCase("GENERATE") || apiVal.equalsIgnoreCase("YOUR_API_KEY")) {
            String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
            StringBuilder sb = new StringBuilder();
            java.security.SecureRandom rnd = new java.security.SecureRandom();
            for (int i = 0; i < 32; i++) {
                sb.append(chars.charAt(rnd.nextInt(chars.length())));
            }
            apiVal = sb.toString();
            getConfig().set("api.key", apiVal);
            saveConfig();
            
            getLogger().info("=================================================");
            getLogger().info("  [NexaAC] GENERATED SECURE API KEY:");
            getLogger().info("  " + apiVal);
            getLogger().info("  Copy this key and use it in your Discord bot configuration!");
            getLogger().info("=================================================");
        }
        String webhookVal = getConfig().getString("discord.webhook-url", "");
        String mysqlPass = getConfig().getString("mysql.password", "");
        
        if (webhookVal.isEmpty() || webhookVal.contains("YOUR_WEBHOOK") || webhookVal.contains("INSERT_WEBHOOK_URL_HERE")) {
            getLogger().warning("=================================================");
            getLogger().warning("  [NexaAC Warning] discord.webhook-url is default/empty!");
            getLogger().warning("  Alerts will not be sent to Discord.");
            getLogger().warning("=================================================");
        }
        if (mysqlPass.isEmpty() || mysqlPass.equalsIgnoreCase("YOUR_DB_PASSWORD")) {
            getLogger().warning("=================================================");
            getLogger().warning("  [NexaAC Warning] mysql.password is not set!");
            getLogger().warning("  Ban history snapshot database log sync is disabled.");
            getLogger().warning("=================================================");
        }

        getLogger().info("  All checks loaded: " + checkManager.getCheckCount());
        getLogger().info("  Admin GUI ready.");
        getLogger().info("  Admin Mode ready.");
        getLogger().info("  Trap Manager ready.");
        getLogger().info("  REST API ready.");
        getLogger().info("  NexaAC is now protecting this server!");
        getLogger().info("====================================");
    }

    @Override
    public void onDisable() {
        if (restAPI != null) {
            restAPI.stop();
        }
        if (databaseManager != null) {
            databaseManager.disconnect();
        }
        // Force exit all admins from admin mode
        if (adminModeManager != null) {
            adminModeManager.forceExitAll();
        }
        // Clean up all honeypot entities
        if (checkManager != null && checkManager.triggerBot != null) {
            checkManager.triggerBot.cleanupAll();
        }
        // Clear traps
        if (trapManager != null) {
            trapManager.clearAll();
        }
        if (asyncPhysicsEngine != null) {
            asyncPhysicsEngine.shutdown();
        }
        getLogger().info("NexaAC disabled.");
    }

    public static NexaAC getInstance() { return instance; }
    public TrapManager getTrapManager() { return trapManager; }
    public CheckManager getCheckManager() { return checkManager; }
    public PlayerDataManager getPlayerDataManager() { return playerDataManager; }
    public PunishmentManager getPunishmentManager() { return punishmentManager; }
    public AdminModeManager getAdminModeManager() { return adminModeManager; }
    public AdminGUI getAdminGUI() { return adminGUI; }
    public HistoryAndFreezeManager getHistoryAndFreezeManager() { return historyAndFreezeManager; }
    public RestAPI getRestAPI() { return restAPI; }
    public StaffChatManager getStaffChatManager() { return staffChatManager; }
    public AdminToolManager getAdminToolManager() { return adminToolManager; }
    public BanHistoryManager getBanHistoryManager() { return banHistoryManager; }
    /**
 * Provides access to the database manager.
 *
 * @return the database manager
 */
public DatabaseManager getDatabaseManager() { return databaseManager; }
    /**
 * Provides access to the asynchronous physics engine.
 *
 * @return the asynchronous physics engine
 */
public dev.noahcode.nexaac.physics.AsyncPhysicsEngine getAsyncPhysicsEngine() { return asyncPhysicsEngine; }
    /**
 * Provides access to the update manager.
 *
 * @return the update manager
 */
public UpdateManager getUpdateManager() { return updateManager; }
    /**
 * Provides access to the replay manager.
 *
 * @return the replay manager
 */
public ReplayManager getReplayManager() { return replayManager; }

    /**
     * Check if a player is a test account (can be flagged/banned even with OP).
     */
    public boolean isTestAccount(org.bukkit.entity.Player player) {
        java.util.List<String> testAccounts = getConfig().getStringList("test-accounts");
        for (String name : testAccounts) {
            if (name.equalsIgnoreCase(player.getName())) return true;
        }
        return false;
    }

    /**
     * Returns true if the player should BYPASS all checks (i.e. NOT be checked).
     * Test accounts are NEVER bypassed even if they have OP.
     */
    private final java.util.Map<String, String> verificationCodes = new java.util.concurrent.ConcurrentHashMap<>();

    public String generateVerificationCode(String playerName) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder sb = new StringBuilder();
        java.util.Random rnd = new java.util.Random();
        for (int i = 0; i < 6; i++) {
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        }
        String code = sb.toString();
        verificationCodes.put(code, playerName);
        getServer().getScheduler().runTaskLater(this, () -> {
            verificationCodes.remove(code);
        }, 20 * 60 * 5L); // 5 minutes expiration
        return code;
    }

    public String getPlayerByVerificationCode(String code) {
        return verificationCodes.remove(code.toUpperCase());
    }

    public boolean shouldBypass(org.bukkit.entity.Player player) {
        if (isTestAccount(player)) return false; // test accounts always get checked
        return player.hasPermission("nexaac.bypass");
    }

    public void sendDiscordWebhook(String content) {
        String webhookUrl = getConfig().getString("discord.webhook-url", "");
        if (webhookUrl.isEmpty()) {
            webhookUrl = getConfig().getString("api.discord-webhook", "");
        }
        if (webhookUrl.isEmpty() || webhookUrl.contains("YOUR_WEBHOOK") || webhookUrl.contains("discordapp.com/api/webhooks/15215")) return;

        final String finalWebhookUrl = webhookUrl;
        String escaped = content.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        String jsonPayload = "{\"content\":\"" + escaped + "\"}";

        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            try {
                java.net.URL url = new java.net.URL(finalWebhookUrl);
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    byte[] input = jsonPayload.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    os.write(input, 0, input.length);
                }
                
                conn.getResponseCode();
                conn.disconnect();
            } catch (Exception ignored) {}
        });
    }
}
