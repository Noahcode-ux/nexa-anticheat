package dev.noahcode.nexaac.checks.packet;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import dev.noahcode.nexaac.gui.AdminGUI;
import org.bukkit.entity.Player;

/**
 * Bad Packets Detection
 *
 * Detects malformed or impossible packet sequences that vanilla clients
 * never send. Hack clients can send packets in orders that exploit server
 * processing, e.g.:
 *
 * - Sending onGround=true in the air (NoFall assist)
 * - Sending look packets with pitch outside [-90, 90]
 * - Sending move packets with NaN/Infinity coordinates (crash exploits)
 * - Moving while inventory is claimed to be open (InvMove hack)
 */
public class BadPacketsCheck extends Check {

    public BadPacketsCheck(NexaAC plugin) {
        super(plugin, "badpackets", "invalid", "Sending impossible or malformed packet data");
    }

    public void handleRotation(Player player, PlayerData data, float yaw, float pitch) {
        if (!isEnabled()) return;

        // 1. Impossible pitch (vanilla clamps to -90..90)
        if (pitch < -90.1f || pitch > 90.1f) {
            flag(player, data, "pitch=" + pitch + " out of range [-90,90]", 10);
            return;
        }

        // 2. NaN/Infinity check
        if (Float.isNaN(yaw) || Float.isNaN(pitch) || Float.isInfinite(yaw) || Float.isInfinite(pitch)) {
            flag(player, data, "NaN/Inf rotation yaw=" + yaw + " pitch=" + pitch, 15);
        }
    }

    public void handlePosition(Player player, PlayerData data, org.bukkit.Location from, org.bukkit.Location to) {
        if (!isEnabled()) return;
        double x = to.getX();
        double y = to.getY();
        double z = to.getZ();

        // NaN/Infinity position — crash/exploit attempt
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z) ||
            Double.isInfinite(x) || Double.isInfinite(y) || Double.isInfinite(z)) {
            flag(player, data, "NaN/Inf position x=" + x + " y=" + y + " z=" + z, 15);
        }

        // Teleport more than 64 blocks in one tick without server confirmation
        if (from != null && from.getWorld() != null && to.getWorld() != null && from.getWorld().equals(to.getWorld())) {
            double dist = from.distanceSquared(to);
            if (dist > 64 * 64) {
                flag(player, data, "teleport-dist=" + String.format("%.1f", Math.sqrt(dist)) + " without TP packet", 8);
            }
        }
    }

    public void handleInventoryMove(Player player, PlayerData data) {
        if (!isEnabled()) return;
        
        // Skip check if in air, in vehicle, has elytra, or expecting velocity
        if (!data.onGround) return;
        if (data.inVehicle) return;
        if (data.hasElytra) return;
        if (data.expectingVelocity) return;

        // Ice check
        if (data.onIce) return;
        if (data.isMovementRecentlyUnstable()) return;

        // Skip check if admin has NexaAC GUI open
        try {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof AdminGUI.AdminGUIHolder) {
                return;
            }
        } catch (Exception e) {}
        // Player is moving but they have an inventory screen open (InvMove hack)
        // Skip check if the player took damage recently (e.g., from a spider or another player) to prevent false positives from knockback
        if (System.currentTimeMillis() - data.lastDamageTime < 1000L) {
            return;
        }
        // Give 250ms grace period (5 ticks) after opening inventory to allow client to stop moving on server side
        if (System.currentTimeMillis() - data.lastInventoryOpenTime < 250L) {
            return;
        }
        if (data.inventoryOpen && data.horizontalSpeed > 0.05) {
            data.inventoryMoveBuffer++;
            if (data.inventoryMoveBuffer >= 3) {
                flag(player, data, "moving while inventory open speed=" + String.format("%.3f", data.horizontalSpeed), 5);
                data.inventoryMoveBuffer = 1;
            }
        } else {
            data.inventoryMoveBuffer = Math.max(0, data.inventoryMoveBuffer - 1);
        }
    }
}
