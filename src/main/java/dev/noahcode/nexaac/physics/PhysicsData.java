package dev.noahcode.nexaac.physics;

import org.bukkit.entity.Player;

public class PhysicsData {
    public final Player player;
    
    // Position state
    public double lastX;
    public double lastY;
    public double lastZ;
    public boolean lastOnGround;
    
    // Velocity state (simulated)
    public double lastVelocityY;
    
    // Strict simulation mismatch tracker
    public int mismatchCount = 0;
    public double rollingMismatchAvg = 0.0;
    
    public PhysicsData(Player player) {
        this.player = player;
        this.lastX = player.getLocation().getX();
        this.lastY = player.getLocation().getY();
        this.lastZ = player.getLocation().getZ();
        this.lastOnGround = player.isOnGround();
        this.lastVelocityY = 0;
    }
}
