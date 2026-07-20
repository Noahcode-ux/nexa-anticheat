package dev.yourname.nexaac.manager;

import dev.yourname.nexaac.NexaAC;
import dev.yourname.nexaac.checks.Check;
import dev.yourname.nexaac.checks.combat.*;
import dev.yourname.nexaac.checks.movement.*;
import dev.yourname.nexaac.checks.packet.*;
import dev.yourname.nexaac.checks.world.*;
import dev.yourname.nexaac.listener.CombatListener;
import dev.yourname.nexaac.listener.MovementListener;
import dev.yourname.nexaac.listener.PacketListener;
import dev.yourname.nexaac.listener.WorldListener;

import java.util.ArrayList;
import java.util.List;

/**
 * Central check registry and listener bootstrapper.
 */
public class CheckManager {

    private final NexaAC plugin;
    private final List<Check> checks = new ArrayList<>();

    // Combat
    public final KillAuraReachCheck killAuraReach;
    public final KillAuraMultiTargetCheck killAuraMultiTarget;
    public final AutoClickerCheck autoClicker;
    public final AimBotCheck aimBot;
    public final VelocityCheck velocity;
    public final TriggerBotCheck triggerBot;
    public final ESPCheck esp;
    public dev.yourname.nexaac.checks.combat.FastUseCheck fastUse;

    // Movement
    public final FlyVerticalCheck flyVertical;
    public final SpeedCheck speed;
    public final NoFallCheck noFall;
    public final ScaffoldCheck scaffold;
    public dev.yourname.nexaac.checks.movement.PhaseCheck phase;

    // Packets
    public final TimerCheck timer;
    public final BadPacketsCheck badPackets;
    public dev.yourname.nexaac.checks.packet.AntiSpamCheck antiSpam;

    // World
    public final AntiXrayCheck antiXray;
    public final AntiFreecamCheck antiFreecam;

    public CheckManager(NexaAC plugin) {
        this.plugin = plugin;

        // Instantiate all checks
        killAuraReach = register(new KillAuraReachCheck(plugin));
        killAuraMultiTarget = register(new KillAuraMultiTargetCheck(plugin));
        autoClicker = register(new AutoClickerCheck(plugin));
        aimBot = register(new AimBotCheck(plugin));
        velocity = register(new VelocityCheck(plugin));
        triggerBot = register(new TriggerBotCheck(plugin));
        esp = register(new ESPCheck(plugin));
        fastUse = register(new dev.yourname.nexaac.checks.combat.FastUseCheck(plugin));

        flyVertical = register(new FlyVerticalCheck(plugin));
        speed = register(new SpeedCheck(plugin));
        noFall = register(new NoFallCheck(plugin));
        scaffold = register(new ScaffoldCheck(plugin));
        phase = register(new dev.yourname.nexaac.checks.movement.PhaseCheck(plugin));

        timer = register(new TimerCheck(plugin));
        badPackets = register(new BadPacketsCheck(plugin));
        antiSpam = register(new dev.yourname.nexaac.checks.packet.AntiSpamCheck(plugin));

        antiXray = register(new AntiXrayCheck(plugin));
        antiFreecam = register(new AntiFreecamCheck(plugin));

        // Register Bukkit listeners
        plugin.getServer().getPluginManager().registerEvents(new CombatListener(plugin, this), plugin);
        plugin.getServer().getPluginManager().registerEvents(new MovementListener(plugin, this), plugin);
        plugin.getServer().getPluginManager().registerEvents(new PacketListener(plugin, this), plugin);
        plugin.getServer().getPluginManager().registerEvents(new WorldListener(plugin, this), plugin);
    }

    private <T extends Check> T register(T check) {
        checks.add(check);
        return check;
    }

    public int getCheckCount() { return checks.size(); }
    public List<Check> getChecks() { return checks; }
}
