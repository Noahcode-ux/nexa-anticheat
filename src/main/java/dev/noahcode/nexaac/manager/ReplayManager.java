package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records player movements and actions for in-game replay viewing.
 * Admins can review flagged players' last 30 seconds of gameplay.
 */
public class ReplayManager {

    private final NexaAC plugin;
    private final Map<UUID, ReplaySession> activeSessions = new ConcurrentHashMap<>();
    private final Map<UUID, ReplayPlayback> activePlaybacks = new ConcurrentHashMap<>();
    private BukkitTask recordTask;

    public ReplayManager(NexaAC plugin) {
        this.plugin = plugin;
    }

    public void start() {
        // Record player positions every 2 ticks (10 times per second)
        recordTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (plugin.shouldBypass(player)) continue;

                ReplaySession session = activeSessions.computeIfAbsent(
                    player.getUniqueId(),
                    uuid -> new ReplaySession(player.getUniqueId(), 30000) // 30 second buffer
                );

                session.recordFrame(
                    player.getLocation().clone(),
                    player.isSneaking(),
                    player.isSprinting(),
                    player.getInventory().getItemInMainHand().getType().name()
                );
            }
        }, 0L, 2L);
    }

    public void stop() {
        if (recordTask != null) {
            recordTask.cancel();
        }
        activeSessions.clear();
        stopAllPlaybacks();
    }

    /**
     * Start replaying a player's last 30 seconds for an admin viewer
     */
    public boolean startReplay(Player admin, UUID targetUUID) {
        if (activePlaybacks.containsKey(admin.getUniqueId())) {
            admin.sendMessage("§c§l✘ §cYou are already viewing a replay. Use §f/nac replay stop §cto exit.");
            return false;
        }

        ReplaySession session = activeSessions.get(targetUUID);
        if (session == null || session.frames.isEmpty()) {
            admin.sendMessage("§c§l✘ §cNo replay data available for that player.");
            return false;
        }

        String targetName = Bukkit.getOfflinePlayer(targetUUID).getName();
        ReplayPlayback playback = new ReplayPlayback(admin, session, targetName);
        activePlaybacks.put(admin.getUniqueId(), playback);
        playback.start();

        admin.sendMessage("§d§l▶ §fStarting replay of §e" + targetName);
        admin.sendMessage("§8[§dReplay§8] §7Use §f/nac replay stop §7to exit");
        return true;
    }

    public void stopReplay(Player admin) {
        ReplayPlayback playback = activePlaybacks.remove(admin.getUniqueId());
        if (playback != null) {
            playback.stop();
            admin.sendMessage("§8[§dReplay§8] §7Replay stopped.");
        }
    }

    private void stopAllPlaybacks() {
        for (ReplayPlayback playback : activePlaybacks.values()) {
            playback.stop();
        }
        activePlaybacks.clear();
    }

    /**
     * Stores the last 30 seconds of a player's movements
     */
    public static class ReplaySession {
        private final UUID playerUUID;
        private final long maxAge; // milliseconds
        public final Deque<ReplayFrame> frames = new ArrayDeque<>();

        public ReplaySession(UUID playerUUID, long maxAge) {
            this.playerUUID = playerUUID;
            this.maxAge = maxAge;
        }

        public void recordFrame(Location loc, boolean sneaking, boolean sprinting, String heldItem) {
            long now = System.currentTimeMillis();
            frames.addLast(new ReplayFrame(now, loc, sneaking, sprinting, heldItem));

            // Remove old frames
            while (!frames.isEmpty() && now - frames.peekFirst().timestamp > maxAge) {
                frames.pollFirst();
            }
        }
    }

    public static class ReplayFrame {
        public final long timestamp;
        public final Location location;
        public final boolean sneaking;
        public final boolean sprinting;
        public final String heldItem;

        public ReplayFrame(long timestamp, Location location, boolean sneaking, boolean sprinting, String heldItem) {
            this.timestamp = timestamp;
            this.location = location;
            this.sneaking = sneaking;
            this.sprinting = sprinting;
            this.heldItem = heldItem;
        }
    }

    /**
     * Plays back a replay for an admin
     */
    public class ReplayPlayback {
        private final Player viewer;
        private final List<ReplayFrame> frames;
        private final String targetName;
        private int currentFrame = 0;
        private BukkitTask playbackTask;
        private Location originalLocation;

        public ReplayPlayback(Player viewer, ReplaySession session, String targetName) {
            this.viewer = viewer;
            this.frames = new ArrayList<>(session.frames);
            this.targetName = targetName;
            this.originalLocation = viewer.getLocation().clone();
        }

        public void start() {
            if (frames.isEmpty()) return;

            // Teleport admin to starting position
            viewer.teleport(frames.get(0).location);

            // Play frames at 2 ticks per frame (matches recording rate)
            playbackTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
                if (currentFrame >= frames.size()) {
                    stop();
                    viewer.sendMessage("§8[§dReplay§8] §aReplay finished for §e" + targetName);
                    viewer.teleport(originalLocation);
                    return;
                }

                ReplayFrame frame = frames.get(currentFrame);
                viewer.teleport(frame.location);

                // Show action bar with replay info
                int progress = (currentFrame * 100) / frames.size();
                String bar = "§8[§d▶ Replay§8] §f" + targetName + " §8| §e" + progress + "% §8| §7" +
                             (frame.sneaking ? "§bSneaking " : "") +
                             (frame.sprinting ? "§aSprinting " : "") +
                             "§8[§f" + frame.heldItem + "§8]";
                viewer.sendActionBar(bar);

                currentFrame++;
            }, 0L, 2L);
        }

        public void stop() {
            if (playbackTask != null) {
                playbackTask.cancel();
                playbackTask = null;
            }
            activePlaybacks.remove(viewer.getUniqueId());
        }
    }
}
