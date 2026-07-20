package dev.yourname.nexaac.checks.world;

import dev.yourname.nexaac.NexaAC;
import dev.yourname.nexaac.checks.Check;
import dev.yourname.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.FluidCollisionMode;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

public class AntiFreecamCheck extends Check {

    public AntiFreecamCheck(NexaAC plugin) {
        super(plugin, "freecam", "interaction", "Interacting through solid blocks or beyond physical line of sight");
    }

    public void handleBlockInteraction(Player player, PlayerData data, Block block, String action) {
        if (!shouldCheck(player, data) || block == null) return;

        Location target = block.getBoundingBox().getCenter().toLocation(block.getWorld());
        checkSight(player, data, target, block, action + " " + block.getType(), 5.6);
    }

    public void handleEntityInteraction(Player player, PlayerData data, Entity entity) {
        if (!shouldCheck(player, data) || entity == null) return;

        Location target = entity.getBoundingBox().getCenter().toLocation(entity.getWorld());
        checkSight(player, data, target, null, "entity " + entity.getType(), 5.4);
    }

    public String buildReport(PlayerData data) {
        long secondsAgo = data.lastFreecamInteractionTime == 0L
                ? -1L
                : Math.max(0L, (System.currentTimeMillis() - data.lastFreecamInteractionTime) / 1000L);
        String when = secondsAgo < 0 ? "never" : secondsAgo + "s ago";
        return "blockedInteractions=" + data.freecamBlockedInteractions +
                " last=" + when +
                " detail=" + data.lastFreecamDetail;
    }

    private boolean shouldCheck(Player player, PlayerData data) {
        if (!isEnabled()) return false;
        if (plugin.shouldBypass(player)) return false;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return false;
        if (data.isMovementRecentlyUnstable()) return false;
        return true;
    }

    private void checkSight(Player player, PlayerData data, Location target, Block allowedTargetBlock, String action, double maxReach) {
        Location eye = player.getEyeLocation();
        if (!eye.getWorld().equals(target.getWorld())) return;

        double distance = eye.distance(target);
        if (distance > maxReach + pingReachBuffer(player)) {
            record(player, data, action, "distance=" + String.format("%.2f", distance), 2);
            return;
        }

        Vector direction = target.toVector().subtract(eye.toVector());
        double rayDistance = direction.length();
        if (rayDistance < 0.01) return;

        RayTraceResult hit = eye.getWorld().rayTraceBlocks(
                eye,
                direction.normalize(),
                rayDistance,
                FluidCollisionMode.NEVER,
                true
        );

        if (hit != null && hit.getHitBlock() != null) {
            if (allowedTargetBlock != null && hit.getHitBlock().getLocation().equals(allowedTargetBlock.getLocation())) {
                data.freecamBlockedInteractions = Math.max(0, data.freecamBlockedInteractions - 1);
                return;
            }
            double blockedAt = hit.getHitPosition().distance(eye.toVector());
            if (blockedAt + 0.12 < rayDistance) {
                record(player, data, action,
                        "blockedBy=" + hit.getHitBlock().getType() +
                                " dist=" + String.format("%.2f", distance), 1);
            }
        } else {
            data.freecamBlockedInteractions = Math.max(0, data.freecamBlockedInteractions - 1);
        }
    }

    private void record(Player player, PlayerData data, String action, String detail, int amount) {
        data.freecamBlockedInteractions += amount;
        data.lastFreecamInteractionTime = System.currentTimeMillis();
        data.lastFreecamDetail = action + " " + detail;

        int threshold = player.getPing() > 160 ? 4 : 3;
        if (data.freecamBlockedInteractions >= threshold) {
            flag(player, data, data.lastFreecamDetail + " buffer=" + data.freecamBlockedInteractions, 6);
            data.freecamBlockedInteractions = 1;
        }
    }

    private double pingReachBuffer(Player player) {
        return Math.min(0.45, player.getPing() / 1000.0);
    }
}
