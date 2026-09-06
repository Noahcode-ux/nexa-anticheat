package dev.noahcode.nexaac.checks.world;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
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

        // Skip check for respawn anchors and crying obsidian (common in safe anchor PvP)
        // These are often interacted with rapidly and can cause false positives
        if (block.getType().name().contains("RESPAWN_ANCHOR") ||
            block.getType().name().contains("CRYING_OBSIDIAN")) {
            data.freecamBlockedInteractions = Math.max(0, data.freecamBlockedInteractions - 1);
            return;
        }

        // Skip for beds in the nether (common PvP tactic, explosion interactions)
        if (block.getType().name().contains("BED")) {
            data.freecamBlockedInteractions = Math.max(0, data.freecamBlockedInteractions - 1);
            return;
        }

        Location target = block.getBoundingBox().getCenter().toLocation(block.getWorld());
        double blockReach = plugin.getConfig().getDouble("checks.freecam.block-reach", 5.6);
        checkSight(player, data, target, block, action + " " + block.getType(), blockReach);
    }

    public void handleEntityInteraction(Player player, PlayerData data, Entity entity) {
        if (!shouldCheck(player, data) || entity == null) return;

        Location target = entity.getBoundingBox().getCenter().toLocation(entity.getWorld());
        double entityReach = plugin.getConfig().getDouble("checks.freecam.entity-reach", 5.4);
        checkSight(player, data, target, null, "entity " + entity.getType(), entityReach);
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

        // Grace period after block placement (common in PvP - placing anchors/crystals)
        // This prevents false flags when rapidly placing and interacting
        if (System.currentTimeMillis() - data.lastPlaceTime < 500L) {
            data.freecamBlockedInteractions = Math.max(0, data.freecamBlockedInteractions - 1);
            return;
        }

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
            int vlWeight = plugin.getConfig().getInt("checks.freecam.vl-weight", 6);
            flag(player, data, data.lastFreecamDetail + " buffer=" + data.freecamBlockedInteractions, vlWeight);
            data.freecamBlockedInteractions = 1;
        }
    }

    private double pingReachBuffer(Player player) {
        return Math.min(0.45, player.getPing() / 1000.0);
    }
}
