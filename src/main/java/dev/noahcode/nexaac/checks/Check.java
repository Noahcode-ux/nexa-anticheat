package dev.noahcode.nexaac.checks;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Player;

/**
 * Base class for all NexaAC checks.
 * Each check extends this and overrides the relevant handle*() methods.
 */
public abstract class Check {

    protected final NexaAC plugin;
    protected final String checkName;
    protected final String checkType;
    protected final String description;

    public Check(NexaAC plugin, String checkName, String checkType, String description) {
        this.plugin = plugin;
        this.checkName = checkName;
        this.checkType = checkType;
        this.description = description;
    }

    /**
     * Flag a player with a certain violation weight.
     * Broadcasts alert to staff with nexaac.alerts permission.
     */
    protected void flag(Player player, PlayerData data, String detail, int weight) {
        // 1. If player has high ping, reduce violation weight to prevent lag false flags
        int ping = player.getPing();
        if (ping > 180) {
            weight = Math.max(1, weight / 3);
            detail = "§7[Lagging: " + ping + "ms]§r " + detail;
        }

        // 2. If player is in strict mode (3+ past bans), make VL accumulate twice as fast
        if (plugin.getHistoryAndFreezeManager().isStrictMode(player.getUniqueId())) {
            weight *= 2;
            detail = "§d[Strict]§r " + detail;
        }

        boolean enforcementEnabled = isEnforcementEnabled();
        if (!enforcementEnabled) {
            detail = "§b[AlertOnly]§r " + detail;
        }
        int vl = data.addViolation(checkName + "." + checkType, weight);
        plugin.getPunishmentManager().handleViolation(player, data, checkName, checkType, vl, detail, enforcementEnabled);
    }

    /** Reward/decay — called when player passes a check tick. */
    protected void reward(PlayerData data, int amount) {
        // Average 1 decay per second (20 ticks) to prevent fast decay exploits
        if (Math.random() < 0.05) {
            Player player = org.bukkit.Bukkit.getPlayer(data.getUuid());
            if (player != null && player.isOnline() && player.getPing() > 150) {
                amount *= 2;
            }
            data.decayViolation(checkName + "." + checkType, amount);
        }
    }

    public String getCheckName() { return checkName; }
    public String getCheckType() { return checkType; }

    protected void setback(Player player, PlayerData data) {
        org.bukkit.Location target = data.lastGroundLocation;
        if (target == null) {
            target = data.lastLocation;
        }
        if (target != null) {
            org.bukkit.Location finalTarget = target.clone();
            org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> {
                player.teleport(finalTarget);
                // Reset movement states to prevent immediately flagging again
                data.deltaX = 0;
                data.deltaY = 0;
                data.deltaZ = 0;
                data.speedBuffer = 0;
            });
        }
    }
    public String getDescription() { return description; }
    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("checks." + checkName.toLowerCase() + ".enabled", true);
    }

    protected boolean isEnforcementEnabled() {
        if (plugin.getCheckManager() == null) {
            return true;
        }
        return plugin.getCheckManager().isCheckEnforcementEnabled(checkName);
    }
}
