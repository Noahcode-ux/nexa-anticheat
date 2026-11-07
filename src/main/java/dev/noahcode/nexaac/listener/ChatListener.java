package dev.noahcode.nexaac.listener;

import dev.noahcode.nexaac.NexaAC;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

public class ChatListener implements Listener {
    private final NexaAC plugin;

    // Compile regex patterns for filtering
    private static final Pattern PHONE_PATTERN = Pattern.compile("\\b(?:\\+?\\d{1,3}[-.\\s]?)?\\(?\\d{3}\\)?[-.\\s]?\\d{3}[-.\\s]?\\d{4}\\b");
    private static final Pattern DISCORD_LINK_PATTERN = Pattern.compile("(?i)discord(?:\\.gg|\\.com/invite|app\\.com/invite)/[a-zA-Z0-9]+");
    private static final Pattern EXTERNAL_USER_PATTERN = Pattern.compile("(?i)\\b(?:snap|insta|ig|snapchat|tiktok|tt|roblox|twitter|x)\\b[:\\s]+@?[a-zA-Z0-9_.-]+");

    // Track violations per player (UUID -> violation count)
    private final Map<UUID, Integer> chatViolations = new HashMap<>();

    public ChatListener(NexaAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerChatFilter(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        
        // Block chat for players undergoing ban animation
        if (plugin.getPunishmentManager().isUndergoingBanAnimation(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        UUID uuid = player.getUniqueId();
        String message = event.getMessage();
        String rawMessageLower = message.toLowerCase();
        
        // 1. Extreme Hate Speech Check (n-word in any variant/leetspeak)
        if (containsNWord(rawMessageLower)) {
            event.setCancelled(true);
            
            // Log & Alert
            String alertMsg = "🚨 **[Hate Speech]** Player `" + player.getName() + "` said a banned racial slur and was instantly banned for 1 Year.";
            plugin.sendDiscordWebhook(alertMsg);
            
            Bukkit.getScheduler().runTask(plugin, () -> {
                plugin.getPunishmentManager().executeBan(player, "Hate Speech Slur", "365d", "Console");
            });
            return;
        }

        // 2. Toxic / Advertising Checks
        boolean flagged = false;
        String reason = "";

        // Check for F-word
        if (rawMessageLower.contains("fuck") || rawMessageLower.contains("fck")) {
            flagged = true;
            reason = "Swearing (F-word)";
        }
        // Check for phone number
        else if (PHONE_PATTERN.matcher(message).find()) {
            flagged = true;
            reason = "Sharing Phone Number";
        }
        // Check for Discord link
        else if (DISCORD_LINK_PATTERN.matcher(message).find()) {
            flagged = true;
            reason = "Advertising Discord Link";
        }
        // Check for external socials/usernames
        else if (EXTERNAL_USER_PATTERN.matcher(message).find()) {
            flagged = true;
            reason = "Sharing External Username";
        }

        if (flagged) {
            event.setCancelled(true);
            
            int violations = chatViolations.getOrDefault(uuid, 0) + 1;
            chatViolations.put(uuid, violations);

            player.sendMessage(ChatColor.RED + "❌ Your message was blocked: " + reason);

            // Alert Staff if they hit threshold (e.g. 3 violations)
            if (violations >= 3) {
                String staffAlert = "⚠️ **[Chat Violation Limit]** Player `" + player.getName() + "` flagged chat filter 3 times (" + reason + "). Executing 3-Month ban.";
                plugin.sendDiscordWebhook(staffAlert);

                // Notify online staff in-game
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("nexaac.alerts")) {
                        p.sendMessage(ChatColor.RED + " [NexaAC Chat] " + player.getName() + " reached chat violation limit and was banned.");
                    }
                }

                // Ban for 3 months
                final String finalReason = reason;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    plugin.getPunishmentManager().executeBan(player, "Chat Violations Limit (" + finalReason + ")", "90d", "Console");
                });
            } else {
                // Notify online staff in-game about the single flag
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("nexaac.alerts")) {
                        p.sendMessage(ChatColor.YELLOW + "⚠ [NexaAC Chat] " + player.getName() + " flagged: " + reason + " (" + violations + "/3)");
                    }
                }
                plugin.sendDiscordWebhook("⚠ **[Chat Flag]** `" + player.getName() + "` flagged: " + reason + " (" + violations + "/3)");
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChatBridge(AsyncPlayerChatEvent event) {
        if (!plugin.getConfig().getBoolean("discord.chat-bridge.enabled", false)) {
            return;
        }

        String playerName = event.getPlayer().getName();
        String message = event.getMessage()
            .replace("@everyone", "everyone")
            .replace("@here", "here");
        plugin.sendDiscordWebhook("**[MC] " + playerName + "**: " + message);
    }

    private boolean containsNWord(String input) {
        // Normalize common leetspeak substitutions to prevent bypasses
        String normalized = input
            .replace("1", "i")
            .replace("!", "i")
            .replace("3", "e")
            .replace("4", "a")
            .replace("@", "a")
            .replace("0", "o")
            .replace("5", "s")
            .replace("$", "s");

        // Basic match patterns for variants of the slur
        return normalized.contains("nigger") || normalized.contains("nigga") || 
               normalized.contains("n1gger") || normalized.contains("n1gga") ||
               normalized.contains("nigg3r") || normalized.contains("nigg4h") ||
               normalized.contains("niggr")  || normalized.contains("neger");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommandPreprocess(org.bukkit.event.player.PlayerCommandPreprocessEvent event) {
        if (plugin.getPunishmentManager().isUndergoingBanAnimation(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }
}
