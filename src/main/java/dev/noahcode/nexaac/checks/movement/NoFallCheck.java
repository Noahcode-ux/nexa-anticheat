package dev.noahcode.nexaac.checks.movement;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/**
 * NoFall Detection
 *
 * LiquidBounce and Meteor both include NoFall modules that set the
 * client's onGround flag to TRUE just before landing after a fall,
 * tricking the server into thinking no fall damage should be applied.
 *
 * Detection: Track the server-calculated fall distance vs what
 * the player's onGround flag claims. If they claim ground after
 * significant air time but claim 0 fall damage, flag.
 *
 * Also detects the "spoofed ground" technique where a player sends
 * onGround=true while clearly not touching any solid block.
 */
public class NoFallCheck extends Check {

    public NoFallCheck(NexaAC plugin) {
        super(plugin, "nofall", "groundspoof", "Claiming ground to negate fall damage");
    }

    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.getAllowFlight()) return;
        if (data.inVehicle) return;
        if (data.isMovementRecentlyUnstable() || data.inLiquid || data.onClimbable || data.onSlimeOrHoney) {
            data.noFallBuffer = Math.max(0, data.noFallBuffer - 1);
            return;
        }

        double minFallDist = plugin.getConfig().getDouble("checks.nofall.min-fall-damage-distance", 3.5);

        // Detect Ground Spoof: client claims to be on ground, but server checks show they are in mid-air
        if (data.onGround) {
            if (!isActuallyOnGround(player)) {
                // If they are falling or moving vertically, and no blocks are below them
                // Also require them to have fallen some distance to avoid low-height false flags
                if (data.deltaY < -0.05 && data.fallDistance > minFallDist) {
                    data.noFallBuffer++;
                    if (data.noFallBuffer > 1) {
                        flag(player, data,
                                "groundspoof (mid-air) deltaY=" + String.format("%.3f", data.deltaY) +
                                " fallDist=" + String.format("%.2f", data.fallDistance), 6);
                        data.noFallBuffer = 0; // reset after flag
                    }
                }
            } else {
                data.noFallBuffer = 0;
            }
        } else {
            // Gradually reduce buffer if they are legitimately in air
            if (data.noFallBuffer > 0 && player.getTicksLived() % 5 == 0) {
                data.noFallBuffer--;
            }
        }
    }

    private boolean isActuallyOnGround(Player player) {
        Location loc = player.getLocation();
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();

        // Check if player is standing inside clutch/climbing/liquid blocks
        Material inside = loc.getBlock().getType();
        if (inside == Material.SWEET_BERRY_BUSH ||
            inside == Material.COBWEB ||
            inside == Material.POWDER_SNOW ||
            inside == Material.SCAFFOLDING ||
            loc.getBlock().isLiquid() ||
            player.isInWater()) {
            return true;
        }

        for (double dx = -0.3; dx <= 0.3; dx += 0.15) {
            for (double dz = -0.3; dz <= 0.3; dz += 0.15) {
                // Check 0.1 blocks below feet
                Location check = new Location(loc.getWorld(), x + dx, y - 0.10, z + dz);
                Material blockType = check.getBlock().getType();
                if (blockType.isSolid() ||
                    blockType == Material.SWEET_BERRY_BUSH ||
                    blockType == Material.COBWEB ||
                    blockType == Material.POWDER_SNOW ||
                    blockType == Material.SCAFFOLDING ||
                    check.getBlock().isLiquid()) {
                    return true;
                }
                // Check 0.50 blocks below feet (slabs/stairs/paths)
                Location checkLower = new Location(loc.getWorld(), x + dx, y - 0.50, z + dz);
                Material lowerType = checkLower.getBlock().getType();
                if (lowerType.isSolid() ||
                    lowerType == Material.SWEET_BERRY_BUSH ||
                    lowerType == Material.COBWEB ||
                    lowerType == Material.POWDER_SNOW ||
                    lowerType == Material.SCAFFOLDING ||
                    checkLower.getBlock().isLiquid()) {
                    return true;
                }
            }
        }
        return false;
    }
}
