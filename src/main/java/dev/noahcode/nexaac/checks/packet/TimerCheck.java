package dev.noahcode.nexaac.checks.packet;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Player;

/**
 * Timer / Tick Manipulation Detection
 *
 * LiquidBounce's Timer module and Meteor's Timer module speed up the
 * Minecraft client's tick rate, causing the client to send movement
 * packets faster than the vanilla 20 ticks/second.
 *
 * This makes the player appear to move faster on the server without
 * a Speed hack being detected (since per-packet speed may be normal,
 * but packet frequency is boosted).
 *
 * Detection: Count how many movement packets arrive in a 1-second window.
 * Vanilla = 20 packets/second. Timer 2.0 = 40 packets/second.
 * We use a balance system to handle brief spikes from lag recovery.
 */
public class TimerCheck extends Check {

    private static final long WINDOW_MS = 1000; // 1 second

    public TimerCheck(NexaAC plugin) {
        super(plugin, "timer", "speed", "Sending movement packets faster than vanilla tick rate");
    }

    public void handlePacket(Player player, PlayerData data, org.bukkit.Location from, org.bukkit.Location to) {
        if (!isEnabled()) return;

        // Skip if rotation-only
        if (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ()) {
            return;
        }

        int currentTick = player.getServer().getCurrentTick();
        if (currentTick == data.lastTimerTick) {
            return; // Already processed movement in this tick, ignore packet bundling / mouse look desync
        }
        data.lastTimerTick = currentTick;

        long now = System.currentTimeMillis();
        if (data.lastTimerMoveTime == 0L) {
            data.lastTimerMoveTime = now;
            return;
        }

        long deltaReal = now - data.lastTimerMoveTime;
        data.lastTimerMoveTime = now;

        // If deltaReal is huge, they were lagging or just spawned/joined. Reset balance.
        if (deltaReal > 250L || data.isMovementRecentlyUnstable()) {
            data.timerBalance = 0.0;
            data.timerFastSamples = 0;
            return;
        }

        // A single tick is expected to take 50ms of real time.
        double timeDifference = 50.0 - deltaReal;
        data.timerBalance += timeDifference;
        if (deltaReal < 45L) {
            data.timerFastSamples++;
        } else {
            data.timerFastSamples = Math.max(0, data.timerFastSamples - 1);
        }

        // Cap minimum balance to prevent storing unlimited buffer (e.g. standing still)
        data.timerBalance = Math.max(-150.0, data.timerBalance);

        // Threshold of 200ms is about 4 extra packets.
        double baseThreshold = plugin.getConfig().getDouble("checks.timer.balance-threshold", 220.0);
        double threshold = player.getPing() > 150 ? baseThreshold + 130.0 : baseThreshold;
        int baseSamples = plugin.getConfig().getInt("checks.timer.sample-threshold", 5);
        int sampleThreshold = player.getPing() > 150 ? baseSamples + 3 : baseSamples;
        if (data.timerBalance > threshold && data.timerFastSamples >= sampleThreshold) {
            int vlWeight = plugin.getConfig().getInt("checks.timer.vl-weight", 8);
            flag(player, data, "balance=" + String.format("%.1f", data.timerBalance) + "ms deltaReal=" + deltaReal + "ms", vlWeight);
            setback(player, data);
            data.timerBalance = 0.0; // Reset balance after flag to avoid machine-gun alerts
            data.timerFastSamples = 0;
        }
    }
}
