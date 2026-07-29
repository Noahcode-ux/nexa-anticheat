package dev.noahcode.nexaac.checks.combat;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * ESP / Wallhack Detection
 *
 * Detects players who consistently track other players through walls
 * or rotate to face players they have no line of sight to.
 *
 * How hack client ESP works:
 * - The client renders entity positions through walls (X-ray outlines)
 * - Players with ESP naturally adjust their movement/rotation toward
 *   enemies they shouldn't know about
 *
 * Detection approach:
 * 1. Track when a player rotates to face another player
 * 2. Check if there is a clear line of sight between them
 * 3. If the player consistently faces players through solid blocks
 *    (no LOS), accumulate suspicion
 * 4. Flag after sustained tracking-through-walls behavior
 */
public class ESPCheck extends Check {

    public ESPCheck(NexaAC plugin) {
        super(plugin, "esp", "tracking",
                "Consistently tracking players through solid walls (ESP/Wallhack)");
    }

    /**
     * Called every few ticks to analyze if the player is tracking
     * another player through walls.
     */
    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;

        double maxCheckDistance = plugin.getConfig().getDouble("checks.esp.max-check-distance", 30.0);
        int suspicionThreshold = plugin.getConfig().getInt("checks.esp.suspicion-threshold", 15);

        // Find the nearest player in the direction the suspect is looking
        Location eyeLoc = player.getEyeLocation();
        Vector lookDir = eyeLoc.getDirection();

        Player bestTarget = null;
        double bestAngle = Double.MAX_VALUE;

        for (Player other : player.getWorld().getPlayers()) {
            if (other.equals(player)) continue;
            if (other.getGameMode() == GameMode.SPECTATOR) continue;
            if (plugin.shouldBypass(other)) continue;

            double dist = eyeLoc.distance(other.getEyeLocation());
            if (dist > maxCheckDistance || dist < 5) continue; // Too far or too close

            // Calculate angle between look direction and direction to target
            Vector toTarget = other.getEyeLocation().toVector().subtract(eyeLoc.toVector()).normalize();
            double angle = Math.toDegrees(lookDir.angle(toTarget));

            // Player is looking within 15° of the target
            if (angle < 15 && angle < bestAngle) {
                bestAngle = angle;
                bestTarget = other;
            }
        }

        if (bestTarget == null) {
            // Not tracking anyone — decay suspicion
            data.decayViolation("esp.tracking", 1);
            return;
        }

        // Check line of sight — can the player actually SEE this target?
        boolean hasLineOfSight = hasLineOfSight(player, bestTarget);

        if (!hasLineOfSight) {
            // Player is aiming directly at someone through a wall!
            // This is suspicious but could be coincidence — accumulate
            int suspicion = data.addViolation("esp.tracking", 1);

            if (suspicion >= suspicionThreshold) {
                flag(player, data,
                        "tracking " + bestTarget.getName() + " through walls at " +
                                String.format("%.1f", eyeLoc.distance(bestTarget.getEyeLocation())) +
                                " blocks (angle=" + String.format("%.1f", bestAngle) + "°, no LOS)",
                        8);
                // Decay after flagging so it can re-trigger
                data.decayViolation("esp.tracking", suspicionThreshold / 2);
            }
        } else {
            // Player can see target — this is normal, decay suspicion
            data.decayViolation("esp.tracking", 2);
        }
    }

    /**
     * Server-side line of sight check using ray tracing.
     * Returns true if there are NO solid blocks between the two players.
     */
    private boolean hasLineOfSight(Player from, Player to) {
        Location eyeFrom = from.getEyeLocation();
        Location eyeTo = to.getEyeLocation();
        Vector direction = eyeTo.toVector().subtract(eyeFrom.toVector());
        double distance = direction.length();
        direction.normalize();

        // Ray trace through blocks — if we hit a solid block, no LOS
        RayTraceResult result = from.getWorld().rayTraceBlocks(
                eyeFrom, direction, distance,
                org.bukkit.FluidCollisionMode.NEVER, true);

        // If ray hit a block before reaching the target, no line of sight
        if (result != null && result.getHitBlock() != null) {
            double hitDist = eyeFrom.distance(result.getHitBlock().getLocation().add(0.5, 0.5, 0.5));
            return hitDist >= distance - 1.5; // Small tolerance
        }

        return true; // No blocks hit — clear line of sight
    }
}
