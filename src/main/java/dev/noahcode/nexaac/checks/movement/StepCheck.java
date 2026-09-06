package dev.noahcode.nexaac.checks.movement;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

/**
 * Step/HighJump Detection
 *
 * Detects players moving upward more than vanilla Minecraft allows in a single tick.
 * Vanilla allows stepping up to 1 block (0.6ish), but some hacked clients
 * allow "step" or "high jump" modules that teleport the player upward.
 *
 * Also detects the "High Jump" hack which allows jumping higher than
 * the vanilla jump boost cap (Jump Boost III max = 1.752 blocks).
 */
public class StepCheck extends Check {

    public StepCheck(NexaAC plugin) {
        super(plugin, "step", "highjump", "Vertical movement exceeds vanilla step limits");
    }

    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.isFlying() || player.getAllowFlight()) return;
        if (player.getVehicle() != null) return;
        if (data.inVehicle) return;
        if (data.expectingVelocity) return;
        if (data.inLiquid || data.onClimbable) {
            data.stepBuffer = Math.max(0, data.stepBuffer - 1);
            return;
        }
        if (data.isMovementRecentlyUnstable()) {
            data.stepBuffer = Math.max(0, data.stepBuffer - 2);
            return;
        }

        // Get current and last locations
        Location current = player.getLocation();
        Location last = data.lastLocation;
        if (last == null) return;

        double dy = current.getY() - last.getY();

        // Ignore downward movement
        if (dy <= 0) {
            data.stepBuffer = Math.max(0, data.stepBuffer - 0.5);
            return;
        }

        // Vanilla allows stepping up ~0.6 blocks (1/2 block step up)
        // With horse/vine, more is possible but we focus on the hack
        double maxStep = 0.7; // Conservative step threshold

        // Jump boost compensation
        if (player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
            int level = player.getPotionEffect(PotionEffectType.JUMP_BOOST).getAmplifier() + 1;
            // Max jump boost III = level 3 = ~1.5 extra height on jump
            // But for step (walking up blocks), only slightly more
            maxStep += level * 0.15;
        }

        // If player is actually in air (not stepping), this is a jump
        boolean wasAirborne = !data.lastOnGround;
        boolean isAirborne = !data.onGround;

        // Detect High Jump: positive Y while airborne above normal jump height
        if (isAirborne && !wasAirborne && data.airTicks <= 2) {
            // This is a jump start - check initial velocity
            // We'll track this via the deltaY
        }

        // High jump detection: if player jumps higher than vanilla allows
        // Vanilla Jump Boost III max jump = ~1.5 - 1.75 blocks
        // Hacked clients can go 2+ blocks easily
        double maxJumpHeight = 1.6; // Jump boost III cap is around 1.6-1.75

        if (player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
            int level = player.getPotionEffect(PotionEffectType.JUMP_BOOST).getAmplifier() + 1;
            maxJumpHeight += level * 0.25;
        }

        // Check for step up (on ground moving to higher ground)
        if (data.onGround && data.lastOnGround) {
            if (dy > maxStep) {
                // Check if there's actually a block to step onto
                Block currentBlock = current.getBlock();
                Block lastBlock = last.getBlock();

                boolean hasStepBlock = false;
                // Check blocks between last and current position
                double checkY = last.getY() + 0.5;
                while (checkY < current.getY()) {
                    Block check = current.getWorld().getBlockAt(
                            (int) Math.floor(current.getX()),
                            (int) Math.floor(checkY),
                            (int) Math.floor(current.getZ()));
                    if (check.getType().isSolid()) {
                        hasStepBlock = true;
                        break;
                    }
                    checkY += 0.5;
                }

                // If no block to step onto, it's a hack
                if (!hasStepBlock) {
                    data.stepBuffer += (dy - maxStep) * 5.0;

                    if (data.stepBuffer >= 5.0) {
                        flag(player, data,
                                "dy=" + String.format("%.3f", dy) +
                                " maxStep=" + maxStep +
                                " buffer=" + String.format("%.1f", data.stepBuffer), 4);
                        data.stepBuffer = 2.0;
                        setback(player, data);
                    }
                } else {
                    // Valid step - small buffer increase then decay
                    data.stepBuffer = Math.max(0, data.stepBuffer - 0.5);
                }
            } else {
                data.stepBuffer = Math.max(0, data.stepBuffer - 0.5);
            }
        }

        // High jump detection: airborne movement exceeding physics
        // Track max height reached during a jump
        if (isAirborne && dy > 0.1) {
            // This is rising during a jump - track potential high jump
            // We track this separately in player data
            if (data.jumpHeightTracker < dy) {
                data.jumpHeightTracker = dy;
            }
        }

        // When landing, check the jump height
        if (!isAirborne && data.lastOnGround) {
            if (data.jumpHeightTracker > maxJumpHeight) {
                data.stepBuffer += (data.jumpHeightTracker - maxJumpHeight) * 3.0;

                if (data.stepBuffer >= 5.0) {
                    flag(player, data,
                            "jumpHeight=" + String.format("%.3f", data.jumpHeightTracker) +
                            " max=" + maxJumpHeight +
                            " buffer=" + String.format("%.1f", data.stepBuffer), 6);
                    data.stepBuffer = 2.0;
                }
            }
            // Reset jump tracker
            data.jumpHeightTracker = 0.0;
        }

        if (data.stepBuffer > 0 && data.stepBuffer < 5.0) {
            reward(data, 1);
        }
    }
}