package dev.noahcode.nexaac.checks.movement;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

/**
 * Speed Detection
 *
 * Detects horizontal movement above the vanilla sprint cap.
 * Vanilla max sprint speed: ~0.2873 blocks/tick (~5.75 m/s)
 * With Speed II: ~0.361 b/t, Speed III: ~0.434 b/t
 *
 * LiquidBounce Speed modes (Vanilla, Strafe, Boost, Custom) all manipulate
 * horizontal velocity packets. Meteor Speed does the same. We track a
 * rolling 20-tick average to avoid false flags from jump boosts or
 * server-side velocity events.
 */
public class SpeedCheck extends Check {

    public SpeedCheck(NexaAC plugin) {
        super(plugin, "speed", "horizontal", "Horizontal movement exceeds vanilla physics limits");
    }

    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.isFlying() || player.getAllowFlight()) return;
        if (data.inVehicle) return;
        if (data.expectingVelocity) return;

        // Skip check for 1.5 seconds after taking damage (jump resets/kb boosts)
        if (System.currentTimeMillis() - data.lastDamageTime < 1500L || data.isMovementRecentlyUnstable()) {
            data.speedBuffer = Math.max(0, data.speedBuffer - 0.5);
            return;
        }

        double baseMax = 0.2873; // Vanilla sprint max
        double multiplier = plugin.getConfig().getDouble("checks.speed.max-speed-multiplier", 1.35);

        // Ice compensation
        if (data.onIce) {
            baseMax += 0.35;
        }

        // Apply Speed effect compensation (+20% speed per level)
        if (player.hasPotionEffect(PotionEffectType.SPEED)) {
            int level = player.getPotionEffect(PotionEffectType.SPEED).getAmplifier() + 1;
            baseMax *= (1.0 + 0.20 * level);
        }

        // Apply Jump Boost effect compensation
        if (player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
            baseMax += 0.05;
        }

        // Apply Dolphin's Grace compensation
        if (player.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) {
            baseMax += 0.3; // Dolphins grace provides a huge boost
        }

        // Swimming / Depth Strider compensation
        if (player.isSwimming() || player.isInWater() || data.inLiquid) {
            // Give extra leeway for depth strider and general water mechanics
            baseMax += 0.35;
        }

        if (data.onClimbable || data.onSlimeOrHoney) {
            data.speedBuffer = Math.max(0, data.speedBuffer - 0.5);
            return;
        }

        // Ice compensation (needs to check blocks underneath, simpler way is to just let buffer decay handles it or increase slightly)
        // If we really want, we could check data.lastGroundLocation.getBlock() for ICE

        // Allowed speed limits
        double allowedMaxOnGround = baseMax * multiplier;
        double allowedMaxAir = baseMax * multiplier * 1.3; // Allow a bit more in the air (sprint jumps)

        double speed = data.horizontalSpeed;

        if (data.onGround) {
            if (speed > allowedMaxOnGround) {
                // Buffer tracks how much they exceed the threshold
                data.speedBuffer += (speed - allowedMaxOnGround) * 10;
            } else {
                data.speedBuffer = Math.max(0, data.speedBuffer - 0.4);
            }
        } else {
            if (speed > allowedMaxAir) {
                data.speedBuffer += (speed - allowedMaxAir) * 10;
            } else {
                data.speedBuffer = Math.max(0, data.speedBuffer - 0.3);
            }
        }

        // Only flag if the buffer builds up (avoids single tick/sprint-jump false flags)
        double flagBuffer = player.getPing() > 150 ? 16.0 : 11.0;
        if (data.speedBuffer > flagBuffer) {
            int vlPenalty = 4;
            // High-speed spikes still go through normal violation flow.
            if (speed > 2.0) {
                vlPenalty = Math.max(4, plugin.getConfig().getInt("checks.speed.high-speed-vl-weight", 8));
            }
            
            flag(player, data,
                    "speed=" + String.format("%.4f", speed) +
                    " max=" + String.format("%.4f", data.onGround ? allowedMaxOnGround : allowedMaxAir) +
                    " buffer=" + String.format("%.1f", data.speedBuffer), vlPenalty);
            // Lower buffer slightly after flagging so it doesn't instantly flag again
            data.speedBuffer = 6.0;
            setback(player, data);
        }
    }
}
