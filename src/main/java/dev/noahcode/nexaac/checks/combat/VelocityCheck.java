package dev.noahcode.nexaac.checks.combat;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * Velocity / Anti-Knockback Detection
 *
 * LiquidBounce's Velocity module (modes: Strafe, Jump, NoSlide) and
 * Meteor's Velocity module reduce the knockback applied to the player
 * by modifying the velocity vector the client sends back to the server.
 *
 * Detection: We track when we send a velocity packet (knockback) to the player
 * and compare the resulting actual movement to what it should have been.
 * If the player absorbs less than the configured threshold, flag them.
 */
public class VelocityCheck extends Check {

    public VelocityCheck(NexaAC plugin) {
        super(plugin, "velocity", "anti-kb", "Player absorbing less knockback than expected");
    }

    /**
     * Called when we apply knockback to the player.
     * Store what velocity we sent so we can compare after their next move.
     */
    public void onVelocityApplied(PlayerData data, Vector velocity) {
        data.expectingVelocity = true;
        data.expectedVelX = velocity.getX();
        data.expectedVelY = velocity.getY();
        data.expectedVelZ = velocity.getZ();
        data.velocityTime = System.currentTimeMillis();
    }

    /**
     * Called on next movement packet after velocity was sent.
     * Compare actual delta vs expected velocity.
     */
    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (!data.expectingVelocity) return;
        if (data.inLiquid || data.onClimbable || data.onSlimeOrHoney || data.isMovementRecentlyUnstable()) {
            data.expectingVelocity = false;
            return;
        }

        // Only check within 500ms of the velocity being sent
        if (System.currentTimeMillis() - data.velocityTime > 500) {
            data.expectingVelocity = false;
            return;
        }

        double minPercent = plugin.getConfig().getDouble("checks.velocity.min-kb-percent", 50) / 100.0;

        // Bypass check if player jump-resets (vertical ascension on velocity tick)
        if (data.deltaY > 0.35 || (!data.onGround && data.deltaY > 0.1)) {
            data.expectingVelocity = false;
            return;
        }

        double expectedH = Math.sqrt(data.expectedVelX * data.expectedVelX + data.expectedVelZ * data.expectedVelZ);
        double actualH = data.horizontalSpeed;

        if (expectedH > 0.05) {
            double ratio = actualH / expectedH;
            if (ratio < minPercent) {
                data.velocityBuffer++;
                if (data.velocityBuffer >= 2) {
                    flag(player, data,
                            "kb-taken=" + String.format("%.0f", ratio * 100) + "% expected>=" +
                                    (int)(minPercent * 100) + "%", 6);
                    data.velocityBuffer = 0;
                }
            } else {
                data.velocityBuffer = Math.max(0, data.velocityBuffer - 1);
            }
        }
        data.expectingVelocity = false;
    }
}
