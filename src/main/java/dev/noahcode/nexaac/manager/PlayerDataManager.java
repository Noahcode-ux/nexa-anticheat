package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class PlayerDataManager implements Listener {

    private final NexaAC plugin;
    private final Map<UUID, PlayerData> dataMap = new ConcurrentHashMap<>();
    private final Map<UUID, ViolationCacheEntry> cachedViolations = new ConcurrentHashMap<>();

    public PlayerDataManager(NexaAC plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, this::purgeExpiredCacheEntries, 20L * 60L, 20L * 60L);
    }

    public PlayerData getData(Player player) {
        return getOrCreate(player.getUniqueId());
    }

    public PlayerData getOrCreate(UUID uuid) {
        purgeExpiredCacheEntry(uuid);
        return dataMap.computeIfAbsent(uuid, id -> {
            PlayerData data = new PlayerData(id);
            ViolationCacheEntry cacheEntry = cachedViolations.get(id);
            if (cacheEntry != null) {
                long offlineMinutes = Math.max(0L, (System.currentTimeMillis() - cacheEntry.cachedAtMillis) / 60000L);
                int decayPerMinute = Math.max(0, plugin.getConfig().getInt("violations.offline-decay-per-minute", 1));
                int decayAmount = Math.toIntExact(Math.min(Integer.MAX_VALUE, offlineMinutes * decayPerMinute));
                for (Map.Entry<String, Integer> entry : cacheEntry.violations.entrySet()) {
                    int decayed = Math.max(0, entry.getValue() - decayAmount);
                    if (decayed <= 0) continue;
                    data.addViolation(entry.getKey(), decayed);
                }
            }
            return data;
        });
    }

    public PlayerData getDataIfPresent(UUID uuid) {
        purgeExpiredCacheEntry(uuid);
        PlayerData live = dataMap.get(uuid);
        if (live != null) {
            return live;
        }
        ViolationCacheEntry cacheEntry = cachedViolations.get(uuid);
        if (cacheEntry == null) {
            return null;
        }
        PlayerData data = new PlayerData(uuid);
        long offlineMinutes = Math.max(0L, (System.currentTimeMillis() - cacheEntry.cachedAtMillis) / 60000L);
        int decayPerMinute = Math.max(0, plugin.getConfig().getInt("violations.offline-decay-per-minute", 1));
        int decayAmount = Math.toIntExact(Math.min(Integer.MAX_VALUE, offlineMinutes * decayPerMinute));
        for (Map.Entry<String, Integer> entry : cacheEntry.violations.entrySet()) {
            int decayed = Math.max(0, entry.getValue() - decayAmount);
            if (decayed <= 0) continue;
            data.addViolation(entry.getKey(), decayed);
        }
        return data;
    }

    private void purgeExpiredCacheEntry(UUID uuid) {
        ViolationCacheEntry entry = cachedViolations.get(uuid);
        if (entry == null) return;
        int cacheMinutes = Math.max(1, plugin.getConfig().getInt("violations.cache-minutes", 30));
        long ttlMs = cacheMinutes * 60_000L;
        if (System.currentTimeMillis() - entry.cachedAtMillis > ttlMs) {
            cachedViolations.remove(uuid);
        }
    }

    private void purgeExpiredCacheEntries() {
        int cacheMinutes = Math.max(1, plugin.getConfig().getInt("violations.cache-minutes", 30));
        long ttlMs = cacheMinutes * 60_000L;
        long now = System.currentTimeMillis();
        cachedViolations.entrySet().removeIf(entry -> now - entry.getValue().cachedAtMillis > ttlMs);
    }

    @Deprecated(forRemoval = false)
    public PlayerData getData(UUID uuid) {
        return getOrCreate(uuid);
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
            cachedViolations.put(event.getPlayer().getUniqueId(), new ViolationCacheEntry(
                    new ConcurrentHashMap<>(data.violations),
                    System.currentTimeMillis()
            ));
        } else {
            cachedViolations.remove(event.getPlayer().getUniqueId());
        }
    }

    private static final class ViolationCacheEntry {
        private final Map<String, Integer> violations;
        private final long cachedAtMillis;

        private ViolationCacheEntry(Map<String, Integer> violations, long cachedAtMillis) {
            this.violations = violations;
            this.cachedAtMillis = cachedAtMillis;
        }
    }
}
