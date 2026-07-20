package dev.yourname.nexaac.checks.combat;

import dev.yourname.nexaac.NexaAC;
import dev.yourname.nexaac.checks.Check;
import dev.yourname.nexaac.data.PlayerData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * KillAura Detection — Type B: Multi-Target
 *
 * Detects players attacking multiple distinct entities within a single game tick.
 * Vanilla players physically cannot click fast enough to hit 2+ entities per tick.
 * LiquidBounce KillAura cycles through targets in a single tick rotation.
 */
public class KillAuraMultiTargetCheck extends Check {

    public KillAuraMultiTargetCheck(NexaAC plugin) {
        super(plugin, "killaura", "multitarget", "Hit multiple distinct entities in the same tick");
    }

    public void handleAttack(Player player, PlayerData data, Entity target) {
        if (!isEnabled()) return;
        if (!plugin.getConfig().getBoolean("checks.killaura.multi-target", true)) return;

        long now = System.currentTimeMillis();
        // Reset counter every 100ms (2 ticks)
        if (now - data.lastMultiTargetReset > 100) {
            data.multiTargetCount = 0;
            data.lastAttackedEntity = null;
            data.lastMultiTargetReset = now;
        }

        if (data.lastAttackedEntity != null && !data.lastAttackedEntity.equals(target.getUniqueId())) {
            data.multiTargetCount++;
            if (data.multiTargetCount >= 2) {
                flag(player, data, "targets=" + data.multiTargetCount + " in 100ms", 8);
                data.multiTargetCount = 0;
            }
        }
        data.lastAttackedEntity = target.getUniqueId();
    }
}
