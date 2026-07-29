package dev.noahcode.nexaac.listener;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.combat.TriggerBotCheck;
import dev.noahcode.nexaac.data.PlayerData;
import dev.noahcode.nexaac.manager.CheckManager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;

public class CombatListener implements Listener {

    private final NexaAC plugin;
    private final CheckManager checkManager;

    public CombatListener(NexaAC plugin, CheckManager checkManager) {
        this.plugin = plugin;
        this.checkManager = checkManager;
    }

    /**
     * Processes player attacks for combat validation, violation tracking, and suspicious behavior detection.
     *
     * @param event the entity damage event to process
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;

        Entity victim = event.getEntity();

        if (event.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
            return;
        }

        // 1. Post-Death Attack Check
        if (attacker.isDead()) {
            event.setCancelled(true);
            PlayerData data = plugin.getPlayerDataManager().getData(attacker);
            int newVL = data.addViolation("badpackets.deadinteraction", 15);
            plugin.getPunishmentManager().handleViolation(attacker, data, "BadPackets", "DeadInteraction", newVL, "Attacked entity while dead");
            return;
        }

        // 2. No-Cheat-Self-Damage Check
        if (attacker.getUniqueId().equals(victim.getUniqueId())) {
            event.setCancelled(true);
            PlayerData data = plugin.getPlayerDataManager().getData(attacker);
            int newVL = data.addViolation("killaura.selftarget", 20);
            plugin.getPunishmentManager().handleViolation(attacker, data, "KillAura", "SelfTarget", newVL, "Attempted to damage self");
            return;
        }

        // 3. Vanished Admin Target Protection
        if (victim instanceof Player victimPlayer) {
            if (plugin.getAdminModeManager().isInAdminMode(victimPlayer)) {
                event.setCancelled(true);
                PlayerData data = plugin.getPlayerDataManager().getData(attacker);
                int newVL = data.addViolation("killaura.admintarget", 30);
                plugin.getPunishmentManager().handleViolation(attacker, data, "KillAura", "AdminTarget", newVL, "Attacked vanished admin " + victimPlayer.getName());
                
                // Silent staff notification
                String staffMsg = org.bukkit.ChatColor.translateAlternateColorCodes('&', 
                        "&8[&d&lNexaAC Alert&8] &c" + attacker.getName() + " &7tried to hit vanished admin &e" + victimPlayer.getName() + " &8[KillAura Alert]");
                for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("nexaac.admin")) {
                        p.sendMessage(staffMsg);
                    }
                }
                return;
            }
        }

        // --- HONEYPOT CHECK: Did the player attack an invisible honeypot? ---
        if (checkManager.triggerBot.isHoneypotEntity(victim)) {
            // Cancel the actual damage (honeypots shouldn't die)
            event.setCancelled(true);
            // But record the hit for triggerbot detection
            checkManager.triggerBot.handleAttackEntity(attacker, victim);
            return;
        }

        if (plugin.shouldBypass(attacker)) return;

        PlayerData data = plugin.getPlayerDataManager().getData(attacker);
        data.attackedThisTick = true;

        data.triggerBotHits++;
        
        // TriggerBot Accuracy check (25 consecutive hits without a single swing-miss)
        if (data.triggerBotSwings >= 25) {
            if (data.triggerBotSwings == data.triggerBotHits) {
                int newVL = data.addViolation("triggerbot.accuracy", 35);
                plugin.getPunishmentManager().handleViolation(attacker, data, "TriggerBot", "Accuracy", newVL, "100% attack swing accuracy (0 misses in 25 swings)");
                data.triggerBotSwings = 0;
                data.triggerBotHits = 0;
            }
        }

        // Run all combat checks
        checkManager.killAuraReach.handleAttack(attacker, data, victim);
        checkManager.killAuraMultiTarget.handleAttack(attacker, data, victim);
        checkManager.autoClicker.handleAttack(attacker, data);
        checkManager.aimBot.handleRotation(attacker, data);

        // --- Auto-deploy triggerbot honeypot if player is suspicious ---
        // Deploy if CPS is high AND aim is suspicious (from aimbot/autoclicker VLs)
        int autoClickVL = data.getViolations("autoclicker.cps");
        int aimVL = data.getViolations("aimbot.gcd");
        int deployThreshold = plugin.getConfig().getInt("checks.triggerbot.auto-deploy-threshold", 10);

        if ((autoClickVL + aimVL) >= deployThreshold) {
            // Check if fighting player or boss
            boolean inBattle = victim instanceof Player || victim.isCustomNameVisible() || victim.getType() == org.bukkit.entity.EntityType.ENDER_DRAGON || victim.getType() == org.bukkit.entity.EntityType.WITHER;
            
            // If they are in battle but their VL is insanely high, deploy anyway!
            if (inBattle && (autoClickVL + aimVL) < (deployThreshold * 3)) {
                // Just notify admins, don't deploy honeypot
                String staffMsg = org.bukkit.ChatColor.translateAlternateColorCodes('&', 
                    "&8[&d&lNexaAC Alert&8] &c" + attacker.getName() + " &7is highly suspicious of TriggerBot/KillAura while fighting! (VL: " + (autoClickVL + aimVL) + ")");
                for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("nexaac.admin")) {
                        p.sendMessage(staffMsg);
                    }
                }
            } else if (!checkManager.triggerBot.hasActiveSession(attacker.getUniqueId())) {
                checkManager.triggerBot.deploySuspicion(attacker);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent event) {
        Player player = event.getPlayer();
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        checkManager.velocity.onVelocityApplied(data, event.getVelocity());
    }

    @EventHandler
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        data.inventoryOpen = true;
        data.lastInventoryOpenTime = System.currentTimeMillis();
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        data.inventoryOpen = false;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(org.bukkit.event.entity.EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        data.lastDamageTime = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwing(org.bukkit.event.player.PlayerAnimationEvent event) {
        if (event.getAnimationType() != org.bukkit.event.player.PlayerAnimationType.ARM_SWING) return;
        Player player = event.getPlayer();
        if (plugin.shouldBypass(player)) return;

        PlayerData data = plugin.getPlayerDataManager().getData(player);
        data.triggerBotSwings++;
        data.swungThisTick = true;
    }
}
