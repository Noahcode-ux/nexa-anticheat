package dev.noahcode.nexaac.checks.combat;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

/**
 * KillAura Detection — Type A: Reach
 *
 * Detects players attacking entities from beyond the vanilla reach distance.
 * Vanilla reach: 3.0 blocks (survival), 3.0 blocks (PvP)
 * Hack clients (LiquidBounce/Meteor) allow reaching 4.0-6.0 blocks.
 */
public class KillAuraReachCheck extends Check {

    public KillAuraReachCheck(NexaAC plugin) {
        super(plugin, "killaura", "reach", "Attacks entity outside vanilla reach distance");
    }

    public void handleAttack(Player player, PlayerData data, Entity entity) {
        if (!isEnabled()) return;
        if (!(entity instanceof LivingEntity)) return;

        org.bukkit.util.BoundingBox box = entity.getBoundingBox();
        org.bukkit.Location eye = player.getEyeLocation();
        
        double px = eye.getX();
        double py = eye.getY();
        double pz = eye.getZ();
        
        double closestX = Math.max(box.getMinX(), Math.min(px, box.getMaxX()));
        double closestY = Math.max(box.getMinY(), Math.min(py, box.getMaxY()));
        double closestZ = Math.max(box.getMinZ(), Math.min(pz, box.getMaxZ()));
        
        double reach = Math.sqrt(
            (px - closestX) * (px - closestX) +
            (py - closestY) * (py - closestY) +
            (pz - closestZ) * (pz - closestZ)
        );

        double maxReach = plugin.getConfig().getDouble("checks.killaura.max-reach", 3.2);
        
        if (player.getGameMode() == org.bukkit.GameMode.CREATIVE) {
            maxReach += 1.5;
        }

        // Add ping compensation (up to 0.5 block buffer based on ping)
        double pingBuffer = Math.min(0.85, (player.getPing() / 1000.0) * 1.5);
        maxReach += pingBuffer;

        if (reach > maxReach) {
            double excess = reach - maxReach;
            data.reachBuffer += 1.0 + Math.min(3.0, excess * 3.0);
            double requiredBuffer = player.getPing() > 150 ? 7.0 : 4.0;
            if (data.reachBuffer >= requiredBuffer || reach > maxReach + 1.2) {
                flag(player, data, "reach=" + String.format("%.2f", reach) + " max=" +
                        String.format("%.2f", maxReach) + " buffer=" + String.format("%.1f", data.reachBuffer), 5);
                data.reachBuffer = 1.5;
            }
        } else {
            data.reachBuffer = Math.max(0.0, data.reachBuffer - 0.75);
            reward(data, 1);
        }
    }
}
