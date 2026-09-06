package dev.noahcode.nexaac.checks.movement;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

/**
 * Strafe/OmniDirectional Detection
 *
 * Detects impossible directional changes while airborne or sprinting.
 * Vanilla Minecraft has strict physics on air movement - players cannot
 * drastically change direction mid-air without external forces.
 *
 * LiquidBounce/Meteor "Strafe" modules allow full mid-air control,
 * enabling players to change direction instantly while falling or jumping.
 *
 * Detection: Calculate the angular velocity change between movement vectors
 * and flag when changes exceed vanilla physics limits.
 */
public class StrafeCheck extends Check {

    public StrafeCheck(NexaAC plugin) {
        super(plugin, "strafe", "direction", "Impossible mid-air directional changes");
    }

    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.isFlying() || player.getAllowFlight()) return;
        if (player.getVehicle() != null) return;
        if (data.inVehicle) return;
        if (data.expectingVelocity) return;
        if (data.inLiquid || data.onClimbable || data.onSlimeOrHoney) {
            data.strafeBuffer = Math.max(0, data.strafeBuffer - 1);
            return;
        }
        if (data.isMovementRecentlyUnstable()) {
            data.strafeBuffer = Math.max(0, data.strafeBuffer - 2);
            return;
        }

        // Elytra and riptide allow mid-air control
        if (data.hasElytra || player.isRiptiding()) {
            data.strafeBuffer = Math.max(0, data.strafeBuffer - 1);
            return;
        }

        // Only check when airborne (strafe hacks primarily work in air)
        if (data.onGround) {
            data.strafeBuffer = Math.max(0, data.strafeBuffer - 0.3);
            data.lastAirMovementAngle = 0.0;
            return;
        }

        // Need minimum air ticks to avoid false flags from jump start
        if (data.airTicks < 3) {
            return;
        }

        // Calculate movement direction vectors
        double dx = data.deltaX;
        double dz = data.deltaZ;
        double lastDx = data.lastDeltaX;
        double lastDz = data.lastDeltaZ;

        // Calculate horizontal speed (avoid division by zero)
        double speed = Math.sqrt(dx * dx + dz * dz);
        double lastSpeed = Math.sqrt(lastDx * lastDx + lastDz * lastDz);

        if (speed < 0.01 || lastSpeed < 0.01) {
            // Not moving enough to determine direction
            return;
        }

        // Calculate angle between current and last movement direction
        // Dot product: dx*lastDx + dz*lastDz = |v1|*|v2|*cos(theta)
        double dotProduct = (dx * lastDx) + (dz * lastDz);
        double cosAngle = dotProduct / (speed * lastSpeed);

        // Clamp cosAngle to valid range
        cosAngle = Math.max(-1.0, Math.min(1.0, cosAngle));

        // Get angle in degrees
        double angleDegrees = Math.toDegrees(Math.acos(cosAngle));

        // Vanilla allows small direction changes in air (~15-20 degrees max per tick)
        // Strafe hacks can do 90+ degree instant changes
        double maxAngle = plugin.getConfig().getDouble("checks.strafe.max-angle-change", 25.0);

        // Increase threshold slightly for players with speed effect
        if (player.hasPotionEffect(PotionEffectType.SPEED)) {
            maxAngle += 5.0;
        }

        // High ping compensation
        if (player.getPing() > 150) {
            maxAngle += 10.0;
        }

        if (angleDegrees > maxAngle) {
            // Calculate severity based on angle difference
            double severity = (angleDegrees - maxAngle) / 10.0;
            data.strafeBuffer += severity;

            if (data.strafeBuffer >= 5.0) {
                flag(player, data,
                        "angle=" + String.format("%.1f°", angleDegrees) +
                        " max=" + String.format("%.1f°", maxAngle) +
                        " airTicks=" + data.airTicks +
                        " buffer=" + String.format("%.1f", data.strafeBuffer), 4);
                data.strafeBuffer = 2.5;
            }
        } else {
            // Decay buffer
            data.strafeBuffer = Math.max(0, data.strafeBuffer - 0.4);
            reward(data, 1);
        }

        // Store for next tick
        data.lastAirMovementAngle = angleDegrees;
    }
}