package dev.yourname.nexaac.checks.movement;

import dev.yourname.nexaac.NexaAC;
import dev.yourname.nexaac.checks.Check;
import dev.yourname.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

/**
 * Fly Detection — Type A: Vertical
 *
 * Detects players gaining upward velocity without a valid cause:
 * - Jump (single tick burst)
 * - Elytra
 * - Levitation/Jump Boost effects
 * - Server set velocity
 * - Creative/Spectator mode
 *
 * LiquidBounce Fly modes (Vanilla, Boost, Static) all involve sending
 * Y velocity packets above what physics allows. Some bypass by small
 * increments, so we check air ticks as well.
 */
public class FlyVerticalCheck extends Check {

    public FlyVerticalCheck(NexaAC plugin) {
        super(plugin, "fly", "vertical", "Upward movement without physical cause");
    }

    public void handleMovement(Player player, PlayerData data) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.isFlying() || player.getAllowFlight()) return;
        if (data.inVehicle) return;
        if (data.hasElytra) return;
        if (player.hasPotionEffect(PotionEffectType.LEVITATION)) return;
        if (data.expectingVelocity) return;
        if (data.isMovementRecentlyUnstable()) {
            data.flyVerticalBuffer = Math.max(0.0, data.flyVerticalBuffer - 1.0);
            return;
        }
        if (player.getLocation().getBlock().getType() == org.bukkit.Material.COBWEB) return;
        if (player.isInWater() || data.inLiquid) return;
        if (data.onClimbable || data.onSlimeOrHoney) return;

        double maxVertical = plugin.getConfig().getDouble("checks.fly.max-vertical-gain", 0.6);
        int maxAirTicks = plugin.getConfig().getInt("checks.fly.max-air-ticks", 80);
        boolean flaggedThisTick = false;

        // Check 1: Impossible upward velocity gain while in air
        if (!data.onGround && data.deltaY > maxVertical) {
            // Allow jump boost effect
            if (player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
                int level = player.getPotionEffect(PotionEffectType.JUMP_BOOST).getAmplifier() + 1;
                if (data.deltaY > maxVertical + (level * 0.1)) {
                    data.flyVerticalBuffer += 3.0 + ((data.deltaY - maxVertical) * 4.0);
                }
            } else {
                data.flyVerticalBuffer += 3.0 + ((data.deltaY - maxVertical) * 4.0);
            }

            if (data.flyVerticalBuffer >= 5.0) {
                flag(player, data, "deltaY=" + String.format("%.3f", data.deltaY) + " max=" + maxVertical +
                        " buffer=" + String.format("%.1f", data.flyVerticalBuffer), 8);
                data.flyVerticalBuffer = 2.0;
                setback(player, data);
                flaggedThisTick = true;
            }
        }

        // Check 2: Too many air ticks (player hovering / constant fly)
        if (data.airTicks > maxAirTicks && data.deltaY >= -0.05) {
            data.flyVerticalBuffer += 1.25;
            if (data.flyVerticalBuffer >= 5.0) {
                flag(player, data, "airTicks=" + data.airTicks + " max=" + maxAirTicks + " deltaY=" +
                        String.format("%.3f", data.deltaY) + " buffer=" + String.format("%.1f", data.flyVerticalBuffer), 5);
                data.flyVerticalBuffer = 2.0;
                setback(player, data);
                flaggedThisTick = true;
            }
        }

        if (!flaggedThisTick) {
            data.flyVerticalBuffer = Math.max(0.0, data.flyVerticalBuffer - 0.35);
            reward(data, 1);
        }
    }
}
