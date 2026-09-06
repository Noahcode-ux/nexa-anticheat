package dev.noahcode.nexaac.data;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.*;

/**
 * Stores per-player tracking data for all anticheat checks.
 * This is the heart of the detection system — every data point
 * needed by any check is stored here.
 */
public class PlayerData {

    private final UUID uuid;

    // --- Movement tracking ---
    public Location lastLocation;
    public Location lastGroundLocation;
    public double lastDeltaX, lastDeltaY, lastDeltaZ;
    public double deltaX, deltaY, deltaZ;
    public boolean onGround;
    public boolean lastOnGround;
    public int airTicks = 0;           // consecutive ticks in air
    public int groundTicks = 0;        // consecutive ticks on ground
    public double fallDistance = 0.0;  // server-calculated fall distance
    public int noFallBuffer = 0;
    public long lastMoveTime = 0;
    public long lastTeleportTime = 0L;
    public boolean onIce = false;
    public boolean inLiquid = false;
    public boolean onClimbable = false;
    public boolean onSlimeOrHoney = false;
    public long lastLagSpikeTime = 0L;
    public long lastWorldChangeTime = 0L;

    // --- Speed tracking ---
    public double horizontalSpeed = 0.0;
    public final Deque<Double> speedHistory = new ArrayDeque<>();
    public double flyVerticalBuffer = 0.0;

    // --- New movement check tracking ---
    public double jesusBuffer = 0.0;          // JesusCheck buffer
    public double stepBuffer = 0.0;           // StepCheck buffer
    public double jumpHeightTracker = 0.0;    // StepCheck: max Y during current jump
    public double airJumpBuffer = 0.0;        // AirJumpCheck buffer
    public long lastSlimeBounceTime = 0L;     // AirJumpCheck: slime block interaction
    public double strafeBuffer = 0.0;         // StrafeCheck buffer
    public double lastAirMovementAngle = 0.0; // StrafeCheck: last movement direction angle

    // --- Timer/Packet tracking ---
    public long lastPacketTime = System.currentTimeMillis();
    public int packetCount = 0;
    public final Deque<Long> packetTimestamps = new ArrayDeque<>();
    public double timerBalance = 0.0;   // accumulates excess ticks
    public int lastTimerTick = -1;
    public long lastTimerMoveTime = 0L;

    // --- Combat tracking ---
    public long lastAttackTime = 0;
    public int attackCount = 0;
    public final Deque<Long> attackTimestamps = new ArrayDeque<>();  // CPS window
    public UUID lastAttackedEntity = null;
    public int multiTargetCount = 0;
    public long lastMultiTargetReset = 0;
    
    // FastUse tracking
    public long lastItemUseStart = 0;

    // TriggerBot tracking
    public int triggerBotHits = 0;
    public int triggerBotSwings = 0;
    public boolean swungThisTick = false;
    public boolean attackedThisTick = false;

    // --- Rotation tracking ---
    public float lastYaw = 0f;
    public float lastPitch = 0f;
    public float yaw = 0f;
    public float pitch = 0f;
    public float deltaYaw = 0f;
    public float deltaPitch = 0f;
    public final Deque<Float> yawHistory = new ArrayDeque<>();
    public final Deque<Float> pitchHistory = new ArrayDeque<>();
    // GCD (Greatest Common Divisor) analysis for aimbot detection
    public long gcdYaw = 0L;
    public long gcdPitch = 0L;
    public int gcdSampleCount = 0;

    // --- Velocity / Knockback tracking ---
    public boolean expectingVelocity = false;
    public double expectedVelX = 0, expectedVelY = 0, expectedVelZ = 0;
    public long velocityTime = 0;
    public int velocityBuffer = 0;
    public double reachBuffer = 0.0;
    public int autoClickerConsistencyBuffer = 0;
    public int timerFastSamples = 0;
    public int inventoryMoveBuffer = 0;

    // --- XRay / Freecam tracking ---
    public long xraySessionStart = System.currentTimeMillis();
    public int xrayMinedNatural = 0;
    public int xrayValuableOres = 0;
    public int xrayDiamondOres = 0;
    public int xrayHiddenValuableOres = 0;
    public int xrayDeepHiddenValuableOres = 0;
    public int xrayStraightTunnelBlocks = 0;
    public int xrayLastBreakX = Integer.MIN_VALUE;
    public int xrayLastBreakY = Integer.MIN_VALUE;
    public int xrayLastBreakZ = Integer.MIN_VALUE;
    public int xrayTunnelDirectionX = 0;
    public int xrayTunnelDirectionZ = 0;
    public double xrayBuffer = 0.0;
    public int freecamBlockedInteractions = 0;
    public long lastFreecamInteractionTime = 0L;
    public String lastFreecamDetail = "No blocked interactions recorded.";

    // --- Scaffold / placement tracking ---
    public long lastPlaceTime = 0;
    public int placeCount = 0;
    public final Deque<Long> placeTimestamps = new ArrayDeque<>();

    // --- Violation levels (per check) ---
    public final Map<String, Integer> violations = new HashMap<>();

    // --- ESP check throttle ---
    public int espTickCounter = 0;

    // --- Speed & damage compensation ---
    public long lastDamageTime = 0L;
    public double speedBuffer = 0.0;

    // --- Flags ---
    public boolean hasSlownessEffect = false;
    public boolean hasSpeedEffect = false;
    public boolean hasJumpBoostEffect = false;
    public boolean isFlying = false;
    public boolean hasElytra = false;
    public boolean inVehicle = false;
    public boolean isUnderBlock = false;
    public boolean inventoryOpen = false;
    public long lastInventoryOpenTime = 0L;

    public PlayerData(UUID uuid) {
        this.uuid = uuid;
    }

    public UUID getUuid() { return uuid; }

    public int getViolations(String check) {
        return violations.getOrDefault(check, 0);
    }

    public int addViolation(String check, int amount) {
        int newVL = violations.getOrDefault(check, 0) + amount;
        violations.put(check, newVL);
        return newVL;
    }

    public void resetViolations(String check) {
        violations.put(check, 0);
    }

    public int getTotalViolations() {
        int total = 0;
        for (int vl : violations.values()) {
            total += vl;
        }
        return total;
    }

    public void clearAllViolations() {
        violations.clear();
    }

    public int decayViolation(String check, int amount) {
        int vl = Math.max(0, getViolations(check) - amount);
        violations.put(check, vl);
        return vl;
    }

    /** Called every move packet — updates delta tracking. */
    public void updateMovement(Location newLoc, boolean ground) {
        long now = System.currentTimeMillis();
        if (lastLocation != null) {
            long moveDelta = now - lastMoveTime;
            if (moveDelta > 150L && lastMoveTime > 0L) {
                lastLagSpikeTime = now;
            }
            if (lastLocation.getWorld() != null && newLoc.getWorld() != null &&
                    !lastLocation.getWorld().equals(newLoc.getWorld())) {
                lastWorldChangeTime = now;
            }

            deltaX = newLoc.getX() - lastLocation.getX();
            deltaY = newLoc.getY() - lastLocation.getY();
            deltaZ = newLoc.getZ() - lastLocation.getZ();
            horizontalSpeed = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
            // Track speed history (last 20 ticks)
            if (speedHistory.size() >= 20) speedHistory.pollFirst();
            speedHistory.addLast(horizontalSpeed);

            // Ice checking only on block coordinate change to save massive CPU resources
            if (lastLocation.getBlockX() != newLoc.getBlockX() || lastLocation.getBlockY() != newLoc.getBlockY() || lastLocation.getBlockZ() != newLoc.getBlockZ()) {
                boolean ice = false;
                try {
                    org.bukkit.block.Block blockUnder = newLoc.getBlock().getRelative(org.bukkit.block.BlockFace.DOWN);
                    org.bukkit.Material type = blockUnder.getType();
                    if (type == org.bukkit.Material.ICE || type == org.bukkit.Material.PACKED_ICE || type == org.bukkit.Material.BLUE_ICE) {
                        ice = true;
                    } else {
                        org.bukkit.block.Block blockAt = newLoc.getBlock();
                        org.bukkit.Material typeAt = blockAt.getType();
                        if (typeAt == org.bukkit.Material.ICE || typeAt == org.bukkit.Material.PACKED_ICE || typeAt == org.bukkit.Material.BLUE_ICE) {
                            ice = true;
                        }
                    }
                } catch (Throwable ignored) {}
                this.onIce = ice;
            }
        } else {
            // First movement packet: check block type
            boolean ice = false;
            try {
                org.bukkit.block.Block blockAt = newLoc.getBlock();
                org.bukkit.Material typeAt = blockAt.getType();
                if (typeAt == org.bukkit.Material.ICE || typeAt == org.bukkit.Material.PACKED_ICE || typeAt == org.bukkit.Material.BLUE_ICE) {
                    ice = true;
                }
            } catch (Throwable ignored) {}
            this.onIce = ice;
        }
        updateEnvironment(newLoc);
        lastLocation = newLoc;
        lastOnGround = onGround;
        onGround = ground;
        if (ground) {
            lastGroundLocation = newLoc.clone();
            airTicks = 0;
            groundTicks++;
            if (deltaY < 0) fallDistance += Math.abs(deltaY);
            else fallDistance = 0;
        } else {
            airTicks++;
            groundTicks = 0;
            if (deltaY < 0) fallDistance += Math.abs(deltaY);
        }
        lastMoveTime = now;
    }

    /** Called on rotation update. */
    public void updateRotation(float newYaw, float newPitch) {
        lastYaw = yaw;
        lastPitch = pitch;
        yaw = newYaw;
        pitch = newPitch;
        float rawDiff = Math.abs(newYaw - lastYaw) % 360.0f;
        if (rawDiff > 180.0f) {
            rawDiff = 360.0f - rawDiff;
        }
        deltaYaw = rawDiff;
        deltaPitch = Math.abs(newPitch - lastPitch);

        if (yawHistory.size() >= 40) yawHistory.pollFirst();
        if (pitchHistory.size() >= 40) pitchHistory.pollFirst();
        yawHistory.addLast(newYaw);
        pitchHistory.addLast(newPitch);
    }

    /** Returns CPS in the last 1000ms window. */
    public int getCPS() {
        long now = System.currentTimeMillis();
        attackTimestamps.removeIf(t -> now - t > 1000);
        return attackTimestamps.size();
    }

    /** Returns blocks placed per second. */
    public int getBlocksPerSecond() {
        long now = System.currentTimeMillis();
        placeTimestamps.removeIf(t -> now - t > 1000);
        return placeTimestamps.size();
    }

    /** Records an attack. Returns current CPS. */
    public int recordAttack() {
        long now = System.currentTimeMillis();
        attackTimestamps.addLast(now);
        return getCPS();
    }

    public boolean isMovementRecentlyUnstable() {
        long now = System.currentTimeMillis();
        return now - lastLagSpikeTime < 1000L || now - lastTeleportTime < 750L || now - lastWorldChangeTime < 1000L;
    }

    private void updateEnvironment(Location loc) {
        try {
            org.bukkit.block.Block feet = loc.getBlock();
            org.bukkit.block.Block below = feet.getRelative(org.bukkit.block.BlockFace.DOWN);
            org.bukkit.block.Block head = feet.getRelative(org.bukkit.block.BlockFace.UP);
            org.bukkit.Material feetType = feet.getType();
            org.bukkit.Material belowType = below.getType();
            org.bukkit.Material headType = head.getType();

            inLiquid = feet.isLiquid() || below.isLiquid() || head.isLiquid();
            onClimbable = isClimbable(feetType) || isClimbable(belowType);
            onSlimeOrHoney = belowType == org.bukkit.Material.SLIME_BLOCK ||
                    belowType == org.bukkit.Material.HONEY_BLOCK ||
                    feetType == org.bukkit.Material.SLIME_BLOCK ||
                    feetType == org.bukkit.Material.HONEY_BLOCK;
        } catch (Throwable ignored) {
            inLiquid = false;
            onClimbable = false;
            onSlimeOrHoney = false;
        }
    }

    private boolean isClimbable(org.bukkit.Material material) {
        return material == org.bukkit.Material.LADDER ||
                material == org.bukkit.Material.VINE ||
                material == org.bukkit.Material.WEEPING_VINES ||
                material == org.bukkit.Material.WEEPING_VINES_PLANT ||
                material == org.bukkit.Material.TWISTING_VINES ||
                material == org.bukkit.Material.TWISTING_VINES_PLANT ||
                material == org.bukkit.Material.SCAFFOLDING;
    }
}
