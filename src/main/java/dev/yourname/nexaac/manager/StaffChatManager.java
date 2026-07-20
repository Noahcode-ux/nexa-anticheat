package dev.yourname.nexaac.manager;

import dev.yourname.nexaac.NexaAC;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.ChatColor;

public class StaffChatManager implements Listener {

    private final NexaAC plugin;
    private final Set<UUID> toggledStaff = new HashSet<>();

    public StaffChatManager(NexaAC plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    public boolean toggle(Player player) {
        if (toggledStaff.contains(player.getUniqueId())) {
            toggledStaff.remove(player.getUniqueId());
            return false; // Disabled
        } else {
            toggledStaff.add(player.getUniqueId());
            return true; // Enabled
        }
    }

    public void handleChat(AsyncPlayerChatEvent event) {
        if (toggledStaff.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            
            Player sender = event.getPlayer();
            String prefix = ChatColor.translateAlternateColorCodes('&', "&8[&b&lStaff&8] &3" + sender.getName() + " &8» &f");
            String message = prefix + event.getMessage();

            // Create hover component
            net.md_5.bungee.api.chat.TextComponent component = new net.md_5.bungee.api.chat.TextComponent(message);
            
            String hoverText = ChatColor.AQUA + "Server Info:\n" +
                               ChatColor.GRAY + "World: " + ChatColor.WHITE + sender.getWorld().getName() + "\n" +
                               ChatColor.GRAY + "Ping: " + ChatColor.WHITE + sender.getPing() + "ms\n" +
                               ChatColor.GRAY + "Gamemode: " + ChatColor.WHITE + sender.getGameMode().name();
            
            component.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT, 
                new net.md_5.bungee.api.chat.hover.content.Text(hoverText)
            ));

            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.hasPermission("nexaac.staffchat")) {
                    p.spigot().sendMessage(component);
                }
            }
            
            // Console log
            plugin.getLogger().info("[StaffChat] " + sender.getName() + ": " + event.getMessage());
        }
    }

    public void broadcast(String senderName, String message) {
        String hoverText = ChatColor.GOLD + "Sent via Command\n" +
                           ChatColor.GRAY + "Server: " + ChatColor.WHITE + "Proxy/Command\n" +
                           ChatColor.GRAY + "Sender: " + ChatColor.WHITE + senderName;
        
        net.md_5.bungee.api.chat.TextComponent component = new net.md_5.bungee.api.chat.TextComponent(
            ChatColor.translateAlternateColorCodes('&', "&8[&cSC&8] &d" + senderName + "&8: &f" + message)
        );
        
        component.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
            net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT, 
            new net.md_5.bungee.api.chat.hover.content.Text(hoverText)
        ));

        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("nexaac.staffchat")) {
                p.spigot().sendMessage(component);
            }
        }
        
        plugin.getLogger().info("[StaffChat] " + senderName + ": " + message);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        handleChat(event);
    }
}
