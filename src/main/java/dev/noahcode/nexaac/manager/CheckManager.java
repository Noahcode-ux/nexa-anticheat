package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.checks.combat.*;
import dev.noahcode.nexaac.checks.movement.*;
import dev.noahcode.nexaac.checks.packet.*;
import dev.noahcode.nexaac.checks.world.*;
import dev.noahcode.nexaac.listener.CombatListener;
import dev.noahcode.nexaac.listener.MovementListener;
import dev.noahcode.nexaac.listener.PacketListener;
import dev.noahcode.nexaac.listener.WorldListener;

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
    public FastUseCheck fastUse;

    // Movement
    public final FlyVerticalCheck flyVertical;
    public final SpeedCheck speed;
    public final NoFallCheck noFall;
    public final ScaffoldCheck scaffold;
    public PhaseCheck phase;
    public final JesusCheck jesus;
    public final StepCheck step;
    public final AirJumpCheck airJump;
    public final StrafeCheck strafe;

    // Packets
    public final TimerCheck timer;
    public final BadPacketsCheck badPackets;
    public AntiSpamCheck antiSpam;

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
        fastUse = register(new FastUseCheck(plugin));

        flyVertical = register(new FlyVerticalCheck(plugin));
        speed = register(new SpeedCheck(plugin));
        noFall = register(new NoFallCheck(plugin));
        scaffold = register(new ScaffoldCheck(plugin));
        phase = register(new PhaseCheck(plugin));
        jesus = register(new JesusCheck(plugin));
        step = register(new StepCheck(plugin));
        airJump = register(new AirJumpCheck(plugin));
        strafe = register(new StrafeCheck(plugin));

        timer = register(new TimerCheck(plugin));
        badPackets = register(new BadPacketsCheck(plugin));
        antiSpam = register(new AntiSpamCheck(plugin));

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
