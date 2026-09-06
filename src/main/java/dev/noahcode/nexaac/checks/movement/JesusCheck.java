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
 * Jesus/WaterWalk Detection
 *
 * Detects players walking on the surface of water without using
 * soul sand, ice, or other valid means. Many hacked clients
 * include "Jesus" or "WaterWalk" modules that spoof the server
 * into thinking the player is on a solid block when they're actually
 * standing on water.
 *
 * Detection: Track if player is visibly on water surface with no
 * ice/soul sand beneath, and not using a boat/vehicle.
 */
public class JesusCheck extends Check {

    public JesusCheck(NexaAC plugin) {
        super(plugin, "jesus", "waterwalk", "Walking on water without valid cause");
    }

    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.isFlying() || player.getAllowFlight()) return;
        if (player.getVehicle() != null) return;
        if (data.inVehicle) return;
        if (data.inLiquid) return; // Already swimming/liquid
        if (data.expectingVelocity) return;
        if (data.isMovementRecentlyUnstable()) {
            data.jesusBuffer = Math.max(0, data.jesusBuffer - 2);
            return;
        }

        // Allow dolphins grace - it gives water walking effect
        if (player.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) {
            data.jesusBuffer = Math.max(0, data.jesusBuffer - 1);
            return;
        }

        // Only check when player claims to be on ground
        if (!data.onGround) {
            data.jesusBuffer = Math.max(0, data.jesusBuffer - 0.5);
            return;
        }

        Location loc = player.getLocation();
        Block feet = loc.getBlock();
        Block below = feet.getRelative(BlockFace.DOWN);

        // Check if feet are in water
        boolean feetInWater = feet.getType() == Material.WATER ||
                              feet.getType() == Material.BUBBLE_COLUMN;

        // Check what's below the player
        boolean belowIsWater = below.getType() == Material.WATER ||
                               below.getType() == Material.BUBBLE_COLUMN;
        boolean belowIsSolid = below.getType().isSolid();
        boolean belowIsIce = below.getType() == Material.ICE ||
                             below.getType() == Material.PACKED_ICE ||
                             below.getType() == Material.BLUE_ICE ||
                             below.getType() == Material.SOUL_SAND ||
                             below.getType() == Material.SCAFFOLDING;

        // If player is standing on water (not solid, not ice)
        if (feetInWater || (belowIsWater && !belowIsSolid && !belowIsIce)) {
            // They could be on soul sand or scaffolding - let's be thorough
            Block checkBelow = player.getLocation().subtract(0, 0.1, 0).getBlock();
            if (checkBelow.getType() == Material.SOUL_SAND ||
                checkBelow.getType() == Material.SCAFFOLDING) {
                data.jesusBuffer = Math.max(0, data.jesusBuffer - 1);
                return;
            }

            // Not on valid ground - Jesus hack detected
            data.jesusBuffer += 2.0;

            if (data.jesusBuffer >= 6.0) {
                flag(player, data,
                        "feetWater=" + feetInWater +
                        " belowWater=" + belowIsWater +
                        " buffer=" + String.format("%.1f", data.jesusBuffer), 5);
                data.jesusBuffer = 2.0;
                setback(player, data);
            }
        } else {
            // Decay buffer when not suspicious
            data.jesusBuffer = Math.max(0, data.jesusBuffer - 0.75);
            reward(data, 1);
        }
    }
}