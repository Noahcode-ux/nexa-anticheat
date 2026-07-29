package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PlayerDataManager implements Listener {

    private final NexaAC plugin;
    private final Map<UUID, PlayerData> dataMap = new HashMap<>();
    private final Map<UUID, Map<String, Integer>> cachedViolations = new HashMap<>();

    public PlayerDataManager(NexaAC plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    public PlayerData getData(Player player) {
        return dataMap.computeIfAbsent(player.getUniqueId(), uuid -> {
            PlayerData data = new PlayerData(uuid);
            if (cachedViolations.containsKey(uuid)) {
                Map<String, Integer> savedVL = cachedViolations.get(uuid);
                for (Map.Entry<String, Integer> entry : savedVL.entrySet()) {
                    data.addViolation(entry.getKey(), entry.getValue());
                }
            }
            return data;
        });
    }

    public PlayerData getData(UUID uuid) {
        return dataMap.computeIfAbsent(uuid, k -> {
            PlayerData data = new PlayerData(k);
            if (cachedViolations.containsKey(k)) {
                Map<String, Integer> savedVL = cachedViolations.get(k);
                for (Map.Entry<String, Integer> entry : savedVL.entrySet()) {
                    data.addViolation(entry.getKey(), entry.getValue());
                }
            }
            return data;
        });
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent event) {
        getData(event.getPlayer());

        // Hide vanished admins from the joining player
        if (plugin.getAdminModeManager() != null) {
            plugin.getAdminModeManager().handlePlayerJoin(event.getPlayer());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PlayerData data = dataMap.remove(event.getPlayer().getUniqueId());
        if (data != null && data.getTotalViolations() > 0) {
            cachedViolations.put(event.getPlayer().getUniqueId(), new HashMap<>(data.violations));
        }
    }
}
