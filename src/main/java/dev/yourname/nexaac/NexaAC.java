package dev.yourname.nexaac;

import dev.yourname.nexaac.gui.AdminGUI;
import dev.yourname.nexaac.manager.AdminModeManager;
import dev.yourname.nexaac.manager.CheckManager;
import dev.yourname.nexaac.manager.PlayerDataManager;
import dev.yourname.nexaac.manager.PunishmentManager;
import dev.yourname.nexaac.manager.TrapManager;
import dev.yourname.nexaac.manager.BanHistoryManager;
import dev.yourname.nexaac.manager.DatabaseManager;
import dev.yourname.nexaac.command.NexaACCommand;
import org.bukkit.plugin.java.JavaPlugin;

public class NexaAC extends JavaPlugin {

    private static NexaAC instance;
    private CheckManager checkManager;
    private PlayerDataManager playerDataManager;
    private PunishmentManager punishmentManager;
    private AdminModeManager adminModeManager;
    private AdminGUI adminGUI;
    private dev.yourname.nexaac.manager.HistoryAndFreezeManager historyAndFreezeManager;
    private TrapManager trapManager;
    private dev.yourname.nexaac.api.RestAPI restAPI;
    private dev.yourname.nexaac.manager.StaffChatManager staffChatManager;
    private dev.yourname.nexaac.manager.AdminToolManager adminToolManager;
    private BanHistoryManager banHistoryManager;
    private DatabaseManager databaseManager;

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();

        getLogger().info("====================================");
        getLogger().info("  NexaAC v" + getDescription().getVersion() + " starting...");
        getLogger().info("====================================");

        historyAndFreezeManager = new dev.yourname.nexaac.manager.HistoryAndFreezeManager(this);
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
        staffChatManager = new dev.yourname.nexaac.manager.StaffChatManager(this);
        adminToolManager = new dev.yourname.nexaac.manager.AdminToolManager(this);
        banHistoryManager = new BanHistoryManager(this);
        
        restAPI = new dev.yourname.nexaac.api.RestAPI(this);
        restAPI.start();

        NexaACCommand cmd = new NexaACCommand(this);
        getCommand("nexaac").setExecutor(cmd);
        getCommand("nexaac").setTabCompleter(cmd);
        getCommand("nac").setExecutor(cmd);
        getCommand("nac").setTabCompleter(cmd);
        
        dev.yourname.nexaac.command.VerifyCommand verifyCmd = new dev.yourname.nexaac.command.VerifyCommand(this);
        getCommand("verify").setExecutor(verifyCmd);
        
        getServer().getPluginManager().registerEvents(new dev.yourname.nexaac.listener.ChatListener(this), this);

        // Single global tick task to process arm animation swing-miss detection with zero scheduler overhead
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (org.bukkit.entity.Player p : getServer().getOnlinePlayers()) {
                dev.yourname.nexaac.data.PlayerData data = playerDataManager.getData(p);
                if (data != null) {
                    if (data.swungThisTick && data.triggerBotSwings > data.triggerBotHits) {
                        data.triggerBotSwings = 0;
                        data.triggerBotHits = 0;
                    }
                    data.swungThisTick = false;
                }
            }
        }, 1L, 1L);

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
        getLogger().info("NexaAC disabled.");
    }

    public static NexaAC getInstance() { return instance; }
    public TrapManager getTrapManager() { return trapManager; }
    public CheckManager getCheckManager() { return checkManager; }
    public PlayerDataManager getPlayerDataManager() { return playerDataManager; }
    public PunishmentManager getPunishmentManager() { return punishmentManager; }
    public AdminModeManager getAdminModeManager() { return adminModeManager; }
    public AdminGUI getAdminGUI() { return adminGUI; }
    public dev.yourname.nexaac.manager.HistoryAndFreezeManager getHistoryAndFreezeManager() { return historyAndFreezeManager; }
    public dev.yourname.nexaac.api.RestAPI getRestAPI() { return restAPI; }
    public dev.yourname.nexaac.manager.StaffChatManager getStaffChatManager() { return staffChatManager; }
    public dev.yourname.nexaac.manager.AdminToolManager getAdminToolManager() { return adminToolManager; }
    public BanHistoryManager getBanHistoryManager() { return banHistoryManager; }
    public DatabaseManager getDatabaseManager() { return databaseManager; }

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
