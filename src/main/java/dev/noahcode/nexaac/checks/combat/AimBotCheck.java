package dev.noahcode.nexaac.checks.combat;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Player;

/**
 * AimBot Detection — GCD (Greatest Common Divisor) Analysis
 *
 * LiquidBounce and Meteor's aimbot works by computing yaw/pitch to a target
 * and sending those rotations. However, Minecraft's sensitivity system means
 * human mouse movement produces rotation deltas that share a GCD tied to their
 * sensitivity setting. Bots that set exact angles break this GCD pattern.
 *
 * Additionally, snap-aimbot causes instant 90°+ rotation in a single tick,
 * which is physically impossible with a mouse at normal gaming speeds.
 */
public class AimBotCheck extends Check {

    public AimBotCheck(NexaAC plugin) {
        super(plugin, "aimbot", "gcd", "Inhuman rotation patterns consistent with aimbot");
    }

    public void handleRotation(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (data.isMovementRecentlyUnstable()) return;

        float snapThreshold = (float) plugin.getConfig().getDouble("checks.aimbot.snap-threshold", 90.0);

        // 1. Snap check: single-tick rotation beyond human mouse capability
        if (data.deltaYaw > snapThreshold || data.deltaPitch > snapThreshold) {
            flag(player, data, "snap-yaw=" + String.format("%.1f", data.deltaYaw) +
                    " snap-pitch=" + String.format("%.1f", data.deltaPitch), 6);
            return;
        }

        // 2. GCD check — only after we have enough samples
        if (!plugin.getConfig().getBoolean("checks.aimbot.gcd-check", true)) return;

        if (data.yawHistory.size() >= 20 && data.deltaPitch > 0.001f && data.deltaYaw > 0.001f) {
            long yawLong = (long)(data.deltaYaw * 1000);
            long pitchLong = (long)(data.deltaPitch * 1000);

            if (data.gcdSampleCount == 0) {
                data.gcdYaw = yawLong;
                data.gcdPitch = pitchLong;
            } else {
                data.gcdYaw = gcd(data.gcdYaw, yawLong);
                data.gcdPitch = gcd(data.gcdPitch, pitchLong);
            }
            data.gcdSampleCount++;

            // After 30 samples, if GCD is extremely small (< 5), it indicates raw angle setting (aimbot)
            if (data.gcdSampleCount > 30 && data.gcdYaw < 5L && data.gcdPitch < 5L) {
                flag(player, data, "gcd=" + data.gcdYaw + " (exact angle injection, no sensitivity modulation)", 5);
                data.gcdSampleCount = 0;
            } else if (data.gcdSampleCount > 30) {
                reward(data, 1);
                data.gcdSampleCount = 0;
            }
        }
    }

    private long gcd(long a, long b) {
        while (b != 0) {
            long t = b;
            b = a % b;
            a = t;
        }
        return a;
    }
}
