package dev.yourname.nexaac.checks.combat;

import dev.yourname.nexaac.NexaAC;
import dev.yourname.nexaac.checks.Check;
import dev.yourname.nexaac.data.PlayerData;
import org.bukkit.entity.Player;

/**
 * AutoClicker / KillAura CPS Detection
 *
 * Tracks clicks-per-second and flags abnormally high or statistically
 * impossible click patterns. Both LiquidBounce and Meteor have AutoClicker
 * modules that click at configurable CPS (up to 30+).
 *
 * Also detects click consistency — a bot clicks at near-perfect intervals
 * (consistency ratio > 0.9), while a human has variance.
 */
public class AutoClickerCheck extends Check {

    public AutoClickerCheck(NexaAC plugin) {
        super(plugin, "autoclicker", "cps", "Abnormal click rate or bot-like click consistency");
    }

    public void handleAttack(Player player, PlayerData data) {
        if (!isEnabled()) return;

        int maxCPS = plugin.getConfig().getInt("checks.autoclicker.max-cps", 22);
        double consistencyThreshold = plugin.getConfig().getDouble("checks.autoclicker.consistency-threshold", 0.92);

        int cps = data.recordAttack();
        if (player.getPing() > 220) {
            data.autoClickerConsistencyBuffer = Math.max(0, data.autoClickerConsistencyBuffer - 1);
            return;
        }

        // 1. Raw CPS check
        if (cps > maxCPS) {
            flag(player, data, "cps=" + cps + " max=" + maxCPS, 4);
            return;
        }

        // 2. Consistency check (coefficient of variation of inter-click intervals)
        if (data.attackTimestamps.size() >= 10) {
            Long[] times = data.attackTimestamps.toArray(new Long[0]);
            double[] intervals = new double[times.length - 1];
            for (int i = 1; i < times.length; i++) {
                intervals[i - 1] = times[i] - times[i - 1];
            }
            double mean = 0;
            for (double v : intervals) mean += v;
            mean /= intervals.length;

            double variance = 0;
            for (double v : intervals) variance += (v - mean) * (v - mean);
            variance /= intervals.length;
            double stdDev = Math.sqrt(variance);
            double cv = (mean > 0) ? stdDev / mean : 0; // coefficient of variation

            // Low CV = very consistent = bot-like
            if (cv < (1.0 - consistencyThreshold) && cps > 15) {
                data.autoClickerConsistencyBuffer++;
                if (data.autoClickerConsistencyBuffer >= 3) {
                    flag(player, data, "click-cv=" + String.format("%.3f", cv) + " cps=" + cps + " (too consistent)", 3);
                    data.autoClickerConsistencyBuffer = 1;
                }
            } else {
                data.autoClickerConsistencyBuffer = Math.max(0, data.autoClickerConsistencyBuffer - 1);
                reward(data, 1);
            }
        }
    }
}
