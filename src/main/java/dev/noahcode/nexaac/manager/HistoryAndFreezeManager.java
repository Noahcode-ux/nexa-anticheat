package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Handles persistent player ban history, freeze states, unbanning,
 * and asynchronous Discord webhook integration.
 */
public class HistoryAndFreezeManager implements Listener {

    private final NexaAC plugin;
    private final File historyFile;
    private FileConfiguration historyConfig;

    // Active freezes: Player UUID -> original Location where they were frozen
    private final Map<UUID, Location> frozenPlayers = new ConcurrentHashMap<>();
    
    // Manually added strict mode players (watched extra hard)
    private final Set<UUID> manualStrictPlayers = ConcurrentHashMap.newKeySet();

    public HistoryAndFreezeManager(NexaAC plugin) {
        this.plugin = plugin;
        this.historyFile = new File(plugin.getDataFolder(), "history.yml");
        loadHistory();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    private void loadHistory() {
        if (!historyFile.exists()) {
            try {
                historyFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().severe("Could not create history.yml: " + e.getMessage());
            }
        }
        historyConfig = YamlConfiguration.loadConfiguration(historyFile);
    }

    public void saveHistory() {
        try {
            historyConfig.save(historyFile);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save history.yml: " + e.getMessage());
        }
    }

    /**
     * Get how many times a player has been banned by NexaAC.
     */
    public int getBanCount(UUID uuid) {
        return historyConfig.getInt("bans." + uuid.toString(), 0);
    }

    /**
     * Increment the ban count for a player.
     * If ban count >= 3, they will trigger "Strict Mode" (lower flag thresholds).
     */
    public void incrementBanCount(UUID uuid) {
        int count = getBanCount(uuid) + 1;
        historyConfig.set("bans." + uuid.toString(), count);
        saveHistory();
    }

    /**
     * Check if a player should be in strict mode (3+ bans or manually flagged).
     */
    public boolean isStrictMode(UUID uuid) {
        return manualStrictPlayers.contains(uuid) || getBanCount(uuid) >= 3;
    }

    /**
     * Manually enable or disable strict mode for a player.
     */
    public void setStrictMode(UUID uuid, boolean strict) {
        if (strict) {
            manualStrictPlayers.add(uuid);
        } else {
            manualStrictPlayers.remove(uuid);
        }
    }

    /**
     * Forgive a player — resets their ban history count to 0, disabling strict mode.
     */
    public void forgivePlayer(UUID uuid) {
        historyConfig.set("bans." + uuid.toString(), 0);
        saveHistory();
    }

    // ===== FREEZE SYSTEM =====

    public boolean freezePlayer(Player player) {
        if (frozenPlayers.containsKey(player.getUniqueId())) return false;
        frozenPlayers.put(player.getUniqueId(), player.getLocation());

        // Send screen title and messages from config
        String title = color(plugin.getConfig().getString("freeze.title", "&4&lFROZEN"));
        String subtitle = color(plugin.getConfig().getString("freeze.subtitle", "&cYou are under investigation."));
        player.sendTitle(title, subtitle, 10, 100, 20);

        String message = color(plugin.getConfig().getString("freeze.message",
                "&c&l⚠ YOU ARE FROZEN BY AN ADMIN! ⚠\n&cIf you log out, you will be permanently BANNED."));
        player.sendMessage(message);

        // Force open the screen-lock GUI to block Right Shift hacks overlay
        openFreezeScreen(player);
        return true;
    }

    private static final String FREEZE_TITLE = "§4§l❄ SCREENSHARE LOCKED ❄";

    public String getFreezeTitle() {
        return FREEZE_TITLE;
    }

    public void openFreezeScreen(Player player) {
        org.bukkit.inventory.Inventory gui = Bukkit.createInventory(null, 54, FREEZE_TITLE);
        
        ItemStack border = new ItemStack(Material.RED_STAINED_GLASS_PANE);
        org.bukkit.inventory.meta.ItemMeta borderMeta = border.getItemMeta();
        if (borderMeta != null) {
            borderMeta.setDisplayName("§c§l⚠ LOCK ACTIVE ⚠");
            border.setItemMeta(borderMeta);
        }
        for (int i = 0; i < 54; i++) {
            if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8) {
                gui.setItem(i, border);
            }
        }
        
        gui.setItem(22, createItem(Material.BARRIER, "§4§l⚠ DO NOT EXIT ⚠", 
                "§cClosing this menu or logging out",
                "§cwill result in a permanent ban.",
                "",
                "§ePlease wait for screenshare directions."));
                
        gui.setItem(31, createItem(Material.WRITABLE_BOOK, "§d§lDiscord ScreenShare Verification", 
                "§7To clear suspicion, you must connect",
                "§7to our Discord voice channel immediately.",
                "",
                "§fDiscord Invite: §e§ldiscord.gg/yourserver",
                "",
                "§7Staff will guide you on sharing your screen."));

        gui.setItem(33, createItem(Material.PAPER, "§b§lReply in Chat", 
                "§7Click here to temporarily unlock your chat",
                "§7for 20 seconds so you can type a message",
                "§7to screensharing staff."));
                
        player.openInventory(gui);
    }

    private ItemStack createItem(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(Arrays.asList(lore));
            item.setItemMeta(meta);
        }
        return item;
    }

    public boolean unfreezePlayer(Player player) {
        if (!frozenPlayers.containsKey(player.getUniqueId())) return false;
        frozenPlayers.remove(player.getUniqueId());
        player.sendMessage(color(plugin.getConfig().getString("freeze.unfrozen-message", "&a&l✔ You have been unfrozen. Thank you!")));
        player.sendTitle("", "", 0, 0, 0); // Clear titles
        return true;
    }

    public boolean isFrozen(UUID uuid) {
        return frozenPlayers.containsKey(uuid);
    }

    public Map<UUID, Location> getFrozenPlayers() {
        return frozenPlayers;
    }

    public Location getFreezeLocation(UUID uuid) {
        return frozenPlayers.get(uuid);
    }


    // ===== UNBANNING UTILITIES =====

    /**
     * Unban a player by their exact name.
     */
    public boolean unbanPlayer(String playerName) {
        boolean unbanned = false;
        
        // Remove from Bukkit ban list
        if (Bukkit.getBanList(BanList.Type.NAME).isBanned(playerName)) {
            Bukkit.getBanList(BanList.Type.NAME).pardon(playerName);
            unbanned = true;
        }

        // Execute console fallback pardon command to override caching or custom systems
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "pardon " + playerName);
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "unban " + playerName);

        // Even if not found in list, fallback may have unbanned them
        unbanned = true;

        // Log and notify Discord
        plugin.getLogger().info("[UNBAN] Pardon applied to " + playerName);
        sendDiscordWebhook("Unban Alert", "Player **" + playerName + "** has been unbanned.", 0x00FF00);
        return unbanned;
    }

    // ===== ASYNC DISCORD WEBHOOK INTEGRATION =====

    public void sendDiscordWebhook(String title, String description, int colorDecimal) {
        String webhookUrl = plugin.getConfig().getString("discord.webhook-url", "");
        if (webhookUrl == null || webhookUrl.isEmpty() || webhookUrl.equals("YOUR_DISCORD_WEBHOOK_HERE")) {
            return;
        }

        // Run asynchronously to prevent game thread lag
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                URL url = new URL(webhookUrl);
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);

                // Build simple rich embed JSON payload
                String json = "{"
                        + "\"embeds\": [{"
                        + "\"title\": \"" + title + "\","
                        + "\"description\": \"" + description + "\","
                        + "\"color\": " + colorDecimal + ","
                        + "\"timestamp\": \"" + java.time.Instant.now().toString() + "\","
                        + "\"footer\": {\"text\": \"NexaAC Security Log\"}"
                        + "}]"
                        + "}";

                try (OutputStream os = connection.getOutputStream()) {
                    byte[] input = json.getBytes(StandardCharsets.UTF_8);
                    os.write(input, 0, input.length);
                }

                int code = connection.getResponseCode();
                if (code >= 300) {
                    plugin.getLogger().warning("Discord Webhook post returned code: " + code);
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to send Discord Webhook: " + e.getMessage());
            }
        });
    }

    // ===== VPN BYPASS WHITELIST SYSTEM =====

    public List<String> getVpnBypassList() {
        return historyConfig.getStringList("vpn-whitelist");
    }

    public void addVpnBypass(String name) {
        List<String> list = new ArrayList<>(getVpnBypassList());
        if (!list.contains(name.toLowerCase())) {
            list.add(name.toLowerCase());
            historyConfig.set("vpn-whitelist", list);
            saveHistory();
        }
    }

    public void removeVpnBypass(String name) {
        List<String> list = new ArrayList<>(getVpnBypassList());
        if (list.remove(name.toLowerCase())) {
            historyConfig.set("vpn-whitelist", list);
            saveHistory();
        }
    }

    public void checkPlayerVPN(Player player) {
        if (!plugin.getConfig().getBoolean("vpn.enabled", true)) return;
        
        String name = player.getName();
        if (getVpnBypassList().contains(name.toLowerCase())) {
            return;
        }

        String ip = player.getAddress().getAddress().getHostAddress();
        // Skip local hosts
        if (ip.equals("127.0.0.1") || ip.equals("0:0:0:0:0:0:0:1")) return;

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                // Query proxycheck.io for VPN/Proxy status (free tier, very accurate)
                URL url = new URL("https://proxycheck.io/v2/" + ip + "?vpn=1");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestProperty("User-Agent", "NexaAC-AntiVPN");
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);

                java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(conn.getInputStream()));
                StringBuilder builder = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    builder.append(line);
                }
                reader.close();

                String json = builder.toString();
                // proxycheck.io returns "proxy": "yes" if it's a VPN/Proxy
                if (json.contains("\"proxy\": \"yes\"")) {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        String msg = color("&d&lNexaAC &8» &c&lVPN DETECTED\n\n&7VPN, proxy, or cloud hosting connections\n&7are blocked on this network.\n\n&8Bypass list allows whitelist exceptions.");
                        player.kickPlayer(msg);
                        plugin.getLogger().warning("[NexaAC] Blocked VPN/Proxy connection from " + name + " (" + ip + ")");
                    });
                }
            } catch (Exception e) {
                // If API fails, fail-safe to let them join
            }
        });
    }

    private String color(String msg) {
        return ChatColor.translateAlternateColorCodes('&', msg);
    }

    private static class ProtocolLibHelper {
        public static void registerSignUpdateListener(NexaAC nexaPlugin, HistoryAndFreezeManager manager) {
            com.comphenix.protocol.ProtocolLibrary.getProtocolManager().addPacketListener(
                new com.comphenix.protocol.events.PacketAdapter(
                    nexaPlugin,
                    com.comphenix.protocol.events.ListenerPriority.NORMAL,
                    com.comphenix.protocol.PacketType.Play.Client.UPDATE_SIGN
                ) {
                    @Override
                    public void onPacketReceiving(com.comphenix.protocol.events.PacketEvent event) {
                        Player player = event.getPlayer();
                        if (manager.isFrozen(player.getUniqueId())) {
                            event.setCancelled(true);
                            Bukkit.getScheduler().runTask(nexaPlugin, () -> {
                                if (manager.isFrozen(player.getUniqueId())) {
                                    openSignLock(nexaPlugin, player);
                                }
                            });
                        }
                    }
                }
            );
        }

        /**
         * Opens a sign editor for the player at a position four blocks above them.
         *
         * @param player the player for whom to open the sign editor
         */
        public static void openSignLock(NexaAC plugin, Player player) {
            try {
                Location loc = player.getLocation().clone().add(0, 4, 0);
                com.comphenix.protocol.wrappers.BlockPosition pos = new com.comphenix.protocol.wrappers.BlockPosition(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());

                com.comphenix.protocol.events.PacketContainer blockChange = com.comphenix.protocol.ProtocolLibrary.getProtocolManager()
                        .createPacket(com.comphenix.protocol.PacketType.Play.Server.BLOCK_CHANGE);
                blockChange.getBlockPositionModifier().write(0, pos);
                
                com.comphenix.protocol.wrappers.WrappedBlockData blockData = com.comphenix.protocol.wrappers.WrappedBlockData.createData(Material.OAK_SIGN);
                blockChange.getBlockData().write(0, blockData);
                com.comphenix.protocol.ProtocolLibrary.getProtocolManager().sendServerPacket(player, blockChange);

                com.comphenix.protocol.events.PacketContainer openSign = com.comphenix.protocol.ProtocolLibrary.getProtocolManager()
                        .createPacket(com.comphenix.protocol.PacketType.Play.Server.OPEN_SIGN_EDITOR);
                openSign.getBlockPositionModifier().write(0, pos);
                openSign.getBooleans().write(0, true);
                
                com.comphenix.protocol.ProtocolLibrary.getProtocolManager().sendServerPacket(player, openSign);
            } catch (Exception ignored) {}
        }
    }

    /**
     * Validates a verification code and optionally matches it to a player name.
     *
     * @param code       the verification code to validate
     * @param targetName the expected player name, or an empty value to accept any matching player
     * @return {@code true} if the code resolves to a player and matches the expected name when provided, {@code false} otherwise
     */
    public boolean verifyCode(String code, String targetName) {
        String name = plugin.getPlayerByVerificationCode(code);
        if (name == null) return false;
        if (targetName != null && !targetName.isEmpty()) {
            return name.equalsIgnoreCase(targetName);
        }
        return true;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        frozenPlayers.remove(uuid);
        manualStrictPlayers.remove(uuid);
    }
}
