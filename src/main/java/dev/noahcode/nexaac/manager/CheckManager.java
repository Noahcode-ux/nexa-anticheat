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

    public enum DetectionMode {
        NEXA_ONLY,
        GRIM_PLUS_NEXA
    }

    private final NexaAC plugin;
    private final List<Check> checks = new ArrayList<>();
    private DetectionMode detectionMode = DetectionMode.NEXA_ONLY;
    private boolean grimInstalled;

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

        refreshRuntimeSettings();
    }

    private <T extends Check> T register(T check) {
        checks.add(check);
        return check;
    }

    public void refreshRuntimeSettings() {
        this.grimInstalled = detectGrimPlugin();
        this.detectionMode = resolveDetectionMode();
    }

    private boolean detectGrimPlugin() {
        List<String> pluginNames = plugin.getConfig().getStringList("detection.grim-plugin-names");
        if (pluginNames == null || pluginNames.isEmpty()) {
            pluginNames = List.of("GrimAC", "Grim");
        }

        for (String pluginName : pluginNames) {
            if (pluginName != null && !pluginName.isBlank() && plugin.getServer().getPluginManager().isPluginEnabled(pluginName)) {
                return true;
            }
        }
        return false;
    }

    private DetectionMode resolveDetectionMode() {
        String raw = plugin.getConfig().getString("detection.mode", "NEXA_ONLY");
        DetectionMode configured;
        try {
            configured = DetectionMode.valueOf(raw == null ? "NEXA_ONLY" : raw.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            plugin.getLogger().warning("[NexaAC] Unknown detection.mode '" + raw + "'. Falling back to NEXA_ONLY.");
            configured = DetectionMode.NEXA_ONLY;
        }

        if (configured == DetectionMode.GRIM_PLUS_NEXA && !grimInstalled) {
            plugin.getLogger().warning("[NexaAC] detection.mode is GRIM_PLUS_NEXA but Grim is not installed. Falling back to NEXA_ONLY.");
            return DetectionMode.NEXA_ONLY;
        }

        if (configured == DetectionMode.GRIM_PLUS_NEXA) {
            plugin.getLogger().info("[NexaAC] Grim+Nexa mode active. Native movement/reach checks are routed to Grim.");
        }

        return configured;
    }

    public boolean shouldRunNativeMovementChecks() {
        return detectionMode != DetectionMode.GRIM_PLUS_NEXA;
    }

    public boolean shouldRunNativeReachChecks() {
        return detectionMode != DetectionMode.GRIM_PLUS_NEXA;
    }

    public boolean isCheckEnforcementEnabled(String checkName) {
        String mode = plugin.getConfig().getString("checks." + checkName.toLowerCase() + ".mode", "enforce");
        return !"alert-only".equalsIgnoreCase(mode);
    }

    public DetectionMode getDetectionMode() {
        return detectionMode;
    }

    public boolean isGrimInstalled() {
        return grimInstalled;
    }

    public int getCheckCount() { return checks.size(); }
    public List<Check> getChecks() { return checks; }
}
