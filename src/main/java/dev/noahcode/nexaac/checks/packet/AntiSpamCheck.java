package dev.noahcode.nexaac.checks.packet;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class AntiSpamCheck extends Check implements Listener {

    private final Map<UUID, Long> lastChatTime = new HashMap<>();
    private final Map<UUID, String> lastMessage = new HashMap<>();

    public AntiSpamCheck(NexaAC plugin) {
        super(plugin, "antispam", "chat", "Spamming chat too fast");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        if (!isEnabled()) return;
        Player player = event.getPlayer();
        if (plugin.shouldBypass(player)) return;

        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();
        
        // Check time between messages (less than 1.5 seconds)
        if (lastChatTime.containsKey(uuid)) {
            long diff = now - lastChatTime.get(uuid);
            long minDelay = plugin.getConfig().getLong("checks.antispam.min-chat-delay", 1500);
            if (diff < minDelay) {
                event.setCancelled(true);
                player.sendMessage("§cPlease slow down your chat messages!");
                return;
            }
        }
        
        // Check duplicate messages
        if (lastMessage.containsKey(uuid)) {
            String last = lastMessage.get(uuid);
            if (last.equalsIgnoreCase(event.getMessage())) {
                event.setCancelled(true);
                player.sendMessage("§cYou cannot send the exact same message twice!");
                return;
            }
        }

        lastChatTime.put(uuid, now);
        lastMessage.put(uuid, event.getMessage());
    }
}
