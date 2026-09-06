package dev.noahcode.nexaac.checks.movement;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

/**
 * AirJump Detection
 *
 * Detects players jumping while airborne without a valid cause.
 * Vanilla Minecraft only allows jumping from the ground (or from certain
 * blocks like slime blocks with proper timing). Hacked clients with "AirJump"
 * modules can initiate a jump mid-air, defying physics.
 *
 * Detection: Track when player's vertical velocity suddenly changes from
 * negative (falling) to positive (jumping) without ground contact.
 */
public class AirJumpCheck extends Check {

    public AirJumpCheck(NexaAC plugin) {
        super(plugin, "airjump", "midair", "Jumping while airborne without valid cause");
    }

    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.isFlying() || player.getAllowFlight()) return;
        if (player.getVehicle() != null) return;
        if (data.inVehicle) return;
        if (data.expectingVelocity) return;
        if (data.inLiquid || data.onClimbable || data.onSlimeOrHoney) {
            data.airJumpBuffer = Math.max(0, data.airJumpBuffer - 1);
            return;
        }
        if (data.isMovementRecentlyUnstable()) {
            data.airJumpBuffer = Math.max(0, data.airJumpBuffer - 2);
            return;
        }

        // Elytra allows mid-air movement changes
        if (data.hasElytra) return;

        // Check for slime block bounce (recent negative Y followed by positive)
        long timeSinceSlimeBounce = System.currentTimeMillis() - data.lastSlimeBounceTime;
        if (timeSinceSlimeBounce < 500) {
            data.airJumpBuffer = Math.max(0, data.airJumpBuffer - 1);
            return;
        }

        // Detect sudden velocity reversal: falling -> rising
        boolean wasFalling = data.lastDeltaY < -0.1;
        boolean nowRising = data.deltaY > 0.35; // Jump impulse is ~0.42
        boolean inAir = !data.onGround && data.airTicks > 5;

        if (inAir && wasFalling && nowRising) {
            // This is suspicious - player reversed velocity mid-air
            data.airJumpBuffer += 3.0;

            if (data.airJumpBuffer >= 6.0) {
                flag(player, data,
                        "lastDeltaY=" + String.format("%.3f", data.lastDeltaY) +
                        " deltaY=" + String.format("%.3f", data.deltaY) +
                        " airTicks=" + data.airTicks +
                        " buffer=" + String.format("%.1f", data.airJumpBuffer), 5);
                data.airJumpBuffer = 3.0;
                setback(player, data);
            }
        } else {
            // Decay buffer when not suspicious
            data.airJumpBuffer = Math.max(0, data.airJumpBuffer - 0.5);
            reward(data, 1);
        }

        // Also detect: jumping from a position where there's no solid ground
        // (player claims onGround but server sees no ground blocks)
        if (data.onGround && data.airTicks > 2) {
            Location loc = player.getLocation();
            boolean hasGroundBeneath = false;

            // Check for solid blocks within reach
            for (double y = loc.getY() - 0.1; y >= loc.getY() - 1.5; y -= 0.1) {
                Material type = new Location(loc.getWorld(), loc.getX(), y, loc.getZ()).getBlock().getType();
                if (type.isSolid() ||
                    type == Material.SCAFFOLDING ||
                    type == Material.SWEET_BERRY_BUSH ||
                    type == Material.COBWEB ||
                    type == Material.POWDER_SNOW) {
                    hasGroundBeneath = true;
                    break;
                }
            }

            if (!hasGroundBeneath) {
                data.airJumpBuffer += 1.5;

                if (data.airJumpBuffer >= 6.0) {
                    flag(player, data,
                            "spoofedGround=true airTicks=" + data.airTicks +
                            " buffer=" + String.format("%.1f", data.airJumpBuffer), 4);
                    data.airJumpBuffer = 3.0;
                }
            }
        }
    }
}