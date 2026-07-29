package dev.noahcode.nexaac;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class NexaACTest {

    @Test
    public void testVersionParsing() {
        // Test our version comparison logic matching UpdateManager's implementation
        assertTrue(isNewerVersion("1.0.0", "1.1.0"));
        assertTrue(isNewerVersion("1.0.0", "2.0.0"));
        assertTrue(isNewerVersion("1.1.5", "1.2.0"));
        assertFalse(isNewerVersion("1.2.0", "1.1.5"));
        assertFalse(isNewerVersion("1.0.0", "1.0.0"));
        assertTrue(isNewerVersion("1.0", "1.0.1"));
    }

    @Test
    public void testReachMath() {
        // Test Euclidean distance for reach check calculations
        double x1 = 10.0, y1 = 64.0, z1 = 10.0;
        double x2 = 12.0, y2 = 64.0, z2 = 12.0;
        
        double deltaX = x1 - x2;
        double deltaY = y1 - y2;
        double deltaZ = z1 - z2;
        
        double distanceSquared = deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ;
        double distance = Math.sqrt(distanceSquared);
        
        assertEquals(2.8284271247461903, distance, 0.0001);
    }

    @Test
    public void testSpeedMultiplierMath() {
        // Test threshold logic used in movement speed multiplier checks
        double baseSpeed = 0.28;
        double speedMultiplier = 1.35;
        double maxExpectedSpeed = baseSpeed * speedMultiplier;
        
        assertEquals(0.378, maxExpectedSpeed, 0.0001);
        
        double actualSpeed = 0.35;
        assertTrue(actualSpeed <= maxExpectedSpeed);
        
        double cheatingSpeed = 0.42;
        assertTrue(cheatingSpeed > maxExpectedSpeed);
    }

    private boolean isNewerVersion(String current, String latest) {
        try {
            String[] currParts = current.split("\\.");
            String[] lateParts = latest.split("\\.");
            int length = Math.max(currParts.length, lateParts.length);
            for (int i = 0; i < length; i++) {
                int currVer = i < currParts.length ? Integer.parseInt(currParts[i].replaceAll("[^0-9]", "")) : 0;
                int lateVer = i < lateParts.length ? Integer.parseInt(lateParts[i].replaceAll("[^0-9]", "")) : 0;
                if (currVer < lateVer) return true;
                if (currVer > lateVer) return false;
            }
        } catch (Exception e) {
            return !current.equals(latest);
        }
        return false;
    }
}
