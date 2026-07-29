package dev.noahcode.nexaac.checks.movement;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

/**
 * Scaffold / Tower Detection
 *
 * Hack clients' Scaffold (LiquidBounce) and Scaffold (Meteor) modules
 * allow players to place blocks at impossible angles — specifically looking
 * straight forward or even slightly upward while placing blocks BELOW them.
 *
 * Normal block placement requires the player to look at a face of a block
 * that is adjacent to where they want to place. Scaffold bypasses this by:
 * 1. Spoofing the rotation in the place packet (different yaw/pitch than visual)
 * 2. Placing multiple blocks per tick (too fast)
 * 3. Placing while in the air with no scaffold foundation
 *
 * Detection: Check placement angle vs player's current look direction,
 * and the rate of downward block placements.
 */
public class ScaffoldCheck extends Check {

    public ScaffoldCheck(NexaAC plugin) {
        super(plugin, "scaffold", "angle", "Placing blocks at impossible angles or rates");
    }

    public void handleBlockPlace(Player player, PlayerData data, Block block) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE) return;

        int maxBPS = plugin.getConfig().getInt("checks.scaffold.max-blocks-per-second", 8);
        boolean angleCheck = plugin.getConfig().getBoolean("checks.scaffold.angle-check", true);

        // 1. Blocks-per-second rate check
        long now = System.currentTimeMillis();
        data.placeTimestamps.addLast(now);
        int bps = data.getBlocksPerSecond();

        if (bps > maxBPS) {
            flag(player, data, "bps=" + bps + " max=" + maxBPS, 4);
            return;
        }

        // 2. Angle check — is player placing a block BELOW them while looking up/forward?
        if (!angleCheck) return;

        Block blockBelow = player.getLocation().getBlock().getRelative(BlockFace.DOWN);
        if (block.getLocation().equals(blockBelow.getLocation()) || block.getY() < player.getLocation().getBlockY()) {
            float pitch = player.getLocation().getPitch(); // -90 = look up, 90 = look down
            
            // If they are looking horizontal/upward (pitch < 35), it's physically impossible to target the block face below them
            if (pitch < 35.0f) {
                flag(player, data, "scaffold-pitch=" + String.format("%.1f", pitch) + " placing below (scaffold)", 12);
                return;
            }
        }

        reward(data, 1);
    }
}
