package dev.noahcode.nexaac;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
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
import dev.noahcode.nexaac.manager.ReplayManager;
import dev.noahcode.nexaac.manager.UpdateManager;
import dev.noahcode.nexaac.api.RestAPI;
import dev.noahcode.nexaac.command.NexaACCommand;
import dev.noahcode.nexaac.command.VerifyCommand;
import dev.noahcode.nexaac.listener.ChatListener;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.entity.Player;

import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicLong;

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
    private static final long VERIFICATION_CODE_TTL_MS = 5L * 60L * 1000L;
    private static final int DISCORD_MAX_CONTENT = 2000;
    private static final String WEBHOOK_PLACEHOLDER = "YOUR_WEBHOOK";
    private final java.security.SecureRandom verificationRandom = new java.security.SecureRandom();
    private final Map<String, VerificationCodeEntry> verificationCodes = new ConcurrentHashMap<>();
    private final Map<String, String> verificationCodesByPlayer = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<JsonObject> discordQueue = new ConcurrentLinkedDeque<>();
    private final AtomicLong discordRetryAfterMillis = new AtomicLong(0L);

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

            getServer().getConsoleSender().sendMessage("§d=================================================");
            getServer().getConsoleSender().sendMessage("§d[NexaAC] Generated API key (shown once): " + apiVal);
            getServer().getConsoleSender().sendMessage("§dStore this key securely and rotate if exposed.");
            getServer().getConsoleSender().sendMessage("§d=================================================");
        }
        String webhookVal = getConfig().getString("discord.webhook-url", "");
        String mysqlPass = getConfig().getString("mysql.password", "");
        String dashboardSecret = getConfig().getString("api.dashboard-secret", "");
        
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
        if (dashboardSecret == null || dashboardSecret.isBlank() || "CHANGE_ME_SECURE_SECRET".equalsIgnoreCase(dashboardSecret.trim())) {
            getLogger().warning("=================================================");
            getLogger().warning("  [NexaAC Warning] api.dashboard-secret is default/empty.");
            getLogger().warning("  /api/verify is disabled until this is changed.");
            getLogger().warning("=================================================");
        }

        getServer().getScheduler().runTaskTimerAsynchronously(this, this::cleanupVerificationCodes, 20L * 30L, 20L * 30L);
        getServer().getScheduler().runTaskTimerAsynchronously(this, this::processDiscordQueue, 40L, 40L);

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
        if (replayManager != null) {
            for (Player player : getServer().getOnlinePlayers()) {
                replayManager.stopPlayback(player);
            }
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
    public HistoryAndFreezeManager getHistoryAndFreezeManager() { return historyAndFreezeManager; }
    public RestAPI getRestAPI() { return restAPI; }
    public StaffChatManager getStaffChatManager() { return staffChatManager; }
    public AdminToolManager getAdminToolManager() { return adminToolManager; }
    public BanHistoryManager getBanHistoryManager() { return banHistoryManager; }
    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public UpdateManager getUpdateManager() { return updateManager; }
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
    public String generateVerificationCode(String playerName) {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            sb.append(chars.charAt(verificationRandom.nextInt(chars.length())));
        }
        String normalizedPlayer = playerName.toLowerCase(java.util.Locale.ROOT);
        String existing = verificationCodesByPlayer.remove(normalizedPlayer);
        if (existing != null) {
            verificationCodes.remove(existing);
        }
        String code = sb.toString().toUpperCase(java.util.Locale.ROOT);
        long expiresAt = System.currentTimeMillis() + VERIFICATION_CODE_TTL_MS;
        verificationCodes.put(code, new VerificationCodeEntry(playerName, expiresAt));
        verificationCodesByPlayer.put(normalizedPlayer, code);
        return code;
    }

    public String getPlayerByVerificationCode(String code) {
        if (code == null) return null;
        String normalizedCode = code.toUpperCase(java.util.Locale.ROOT);
        VerificationCodeEntry entry = verificationCodes.remove(normalizedCode);
        if (entry == null) return null;
        if (entry.expiresAt < System.currentTimeMillis()) {
            verificationCodesByPlayer.remove(entry.playerName.toLowerCase(java.util.Locale.ROOT), normalizedCode);
            return null;
        }
        verificationCodesByPlayer.remove(entry.playerName.toLowerCase(java.util.Locale.ROOT), normalizedCode);
        return entry.playerName;
    }

    public void clearVerificationCodeForPlayer(String playerName) {
        if (playerName == null || playerName.isBlank()) return;
        String key = playerName.toLowerCase(java.util.Locale.ROOT);
        String code = verificationCodesByPlayer.remove(key);
        if (code != null) {
            verificationCodes.remove(code);
        }
    }

    public boolean shouldBypass(org.bukkit.entity.Player player) {
        if (isTestAccount(player)) return false; // test accounts always get checked
        return player.hasPermission("nexaac.bypass");
    }

    public void sendDiscordWebhook(String content) {
        if (!isDiscordWebhookConfigured()) return;

        JsonObject payload = new JsonObject();
        payload.addProperty("content", sanitizeDiscordText(content));
        payload.add("allowed_mentions", createAllowedMentionsObject());
        enqueueDiscordPayload(payload);
    }

    public void sendDiscordWebhookEmbed(String title, String description, int colorDecimal) {
        if (!isDiscordWebhookConfigured()) return;

        JsonObject embed = new JsonObject();
        embed.addProperty("title", sanitizeDiscordText(title));
        embed.addProperty("description", sanitizeDiscordText(description));
        embed.addProperty("color", colorDecimal);
        embed.addProperty("timestamp", Instant.now().toString());
        JsonObject footer = new JsonObject();
        footer.addProperty("text", "NexaAC Security Log");
        embed.add("footer", footer);

        JsonArray embeds = new JsonArray();
        embeds.add(embed);

        JsonObject payload = new JsonObject();
        payload.add("embeds", embeds);
        payload.add("allowed_mentions", createAllowedMentionsObject());
        enqueueDiscordPayload(payload);
    }

    private boolean isDiscordWebhookConfigured() {
        String webhookUrl = getConfig().getString("discord.webhook-url", "");
        if (webhookUrl == null || webhookUrl.isBlank()) {
            webhookUrl = getConfig().getString("api.discord-webhook", "");
        }
        return webhookUrl != null && !webhookUrl.isBlank() && !webhookUrl.contains(WEBHOOK_PLACEHOLDER);
    }

    private JsonObject createAllowedMentionsObject() {
        JsonObject allowedMentions = new JsonObject();
        allowedMentions.add("parse", new JsonArray());
        return allowedMentions;
    }

    private void enqueueDiscordPayload(JsonObject payload) {
        int queueCap = Math.max(1, getConfig().getInt("discord.chat-bridge.queue-cap", 100));
        while (discordQueue.size() >= queueCap) {
            discordQueue.pollFirst();
        }
        discordQueue.offerLast(payload);
    }

    private void processDiscordQueue() {
        long now = System.currentTimeMillis();
        if (discordRetryAfterMillis.get() > now) {
            return;
        }
        JsonObject payload = discordQueue.pollFirst();
        if (payload == null) {
            return;
        }

        String webhookUrl = getConfig().getString("discord.webhook-url", "");
        if (webhookUrl == null || webhookUrl.isBlank()) {
            webhookUrl = getConfig().getString("api.discord-webhook", "");
        }
        if (webhookUrl == null || webhookUrl.isBlank() || webhookUrl.contains(WEBHOOK_PLACEHOLDER)) {
            return;
        }

        try {
            URL url = new URL(webhookUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setDoOutput(true);

            byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (java.io.OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }

            int responseCode = conn.getResponseCode();
            if (responseCode == 429) {
                long retryMs = 1000L;
                String retryAfter = conn.getHeaderField("Retry-After");
                if (retryAfter != null) {
                    try {
                        retryMs = Math.max(1000L, (long) (Double.parseDouble(retryAfter) * 1000L));
                    } catch (NumberFormatException ignored) {
                    }
                }
                discordRetryAfterMillis.set(System.currentTimeMillis() + retryMs);
                enqueueDiscordPayload(payload);
            }
            conn.disconnect();
        } catch (Exception ignored) {
        }
    }

    private String sanitizeDiscordText(String input) {
        if (input == null) return "";
        String sanitized = input
                .replaceAll("[\\p{Cntrl}&&[^\n\t]]", "")
                .replace("`", "\\`")
                .replace("*", "\\*")
                .replace("_", "\\_")
                .replace("~", "\\~")
                .replace("|", "\\|")
                .replace(">", "\\>")
                .replace("@everyone", "@\u200beveryone")
                .replace("@here", "@\u200bhere");
        if (sanitized.length() > DISCORD_MAX_CONTENT) {
            return sanitized.substring(0, DISCORD_MAX_CONTENT);
        }
        return sanitized;
    }

    private void cleanupVerificationCodes() {
        long now = System.currentTimeMillis();
        verificationCodes.entrySet().removeIf(entry -> {
            if (entry.getValue().expiresAt < now) {
                verificationCodesByPlayer.remove(entry.getValue().playerName.toLowerCase(java.util.Locale.ROOT), entry.getKey());
                return true;
            }
            return false;
        });
    }

    private static final class VerificationCodeEntry {
        private final String playerName;
        private final long expiresAt;

        private VerificationCodeEntry(String playerName, long expiresAt) {
            this.playerName = Objects.requireNonNull(playerName);
            this.expiresAt = expiresAt;
        }
    }
}
