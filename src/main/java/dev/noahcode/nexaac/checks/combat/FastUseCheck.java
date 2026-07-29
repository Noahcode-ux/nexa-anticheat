package dev.noahcode.nexaac.checks.combat;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;

public class FastUseCheck extends Check implements Listener {

    public FastUseCheck(NexaAC plugin) {
        super(plugin, "fastuse", "speed", "Consuming items too fast");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (!isEnabled()) return;
        if (!event.getAction().isRightClick()) return;
        
        Player player = event.getPlayer();
        if (player.getInventory().getItemInMainHand().getType().isEdible() || 
            player.getInventory().getItemInOffHand().getType().isEdible() ||
            player.getInventory().getItemInMainHand().getType() == Material.BOW ||
            player.getInventory().getItemInOffHand().getType() == Material.BOW) {
            
            PlayerData data = plugin.getPlayerDataManager().getData(player);
            // Record when they started using the item
            if (System.currentTimeMillis() - data.lastItemUseStart > 1000) {
                data.lastItemUseStart = System.currentTimeMillis();
            }
        }
    }

    @EventHandler
    public void onConsume(PlayerItemConsumeEvent event) {
        if (!isEnabled()) return;
        
        Player player = event.getPlayer();
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        
        long timeTaken = System.currentTimeMillis() - data.lastItemUseStart;
        
        // Vanilla eating takes about 1.6 seconds (32 ticks)
        // Let's flag if they eat it in less than 1.2 seconds (1200ms)
        long minTime = plugin.getConfig().getLong("checks.fastuse.min-consume-time", 1200);
        if (timeTaken < minTime) {
            int vlWeight = plugin.getConfig().getInt("checks.fastuse.vl-weight", 5);
            flag(player, data, "time=" + timeTaken + "ms expected>=" + minTime, vlWeight);
            event.setCancelled(true);
            player.sendMessage("§cYou are eating too fast!");
        }
        
        data.lastItemUseStart = 0;
    }
}
