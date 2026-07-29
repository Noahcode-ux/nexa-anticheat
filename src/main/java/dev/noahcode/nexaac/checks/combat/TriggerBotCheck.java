package dev.noahcode.nexaac.checks.combat;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.wrappers.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TriggerBot Honeypot Detection
 *
 * Spawns invisible server-side entities. If ProtocolLib is enabled, packet-spoofs them
 * to appear as actual Player entities on the client. Otherwise, falls back to armoured,
 * fireproof zombies wearing the suspect's player skull.
 */
public class TriggerBotCheck extends Check {

    public static final String HONEYPOT_TAG = "nexaac_honeypot";
    private final Map<UUID, HoneypotSession> activeSessions = new ConcurrentHashMap<>();

    // Track entity IDs and owner suspect UUID
    private final Map<Integer, UUID> honeypotEntityIds = new ConcurrentHashMap<>();
    private boolean protocolLibEnabled = false;

    public TriggerBotCheck(NexaAC plugin) {
        super(plugin, "triggerbot", "honeypot",
                "Attacks invisible honeypot fake players (triggerbot detection)");

        try {
            if (Bukkit.getPluginManager().isPluginEnabled("ProtocolLib")) {
                ProtocolLibHelper.registerPacketListener(plugin, honeypotEntityIds);
                protocolLibEnabled = true;
                plugin.getLogger().info("ProtocolLib detected! Triggerbot honeypots will render as client-side Player entities.");
            } else {
                plugin.getLogger().warning("ProtocolLib is not enabled. Falling back to armored fireproof zombie honeypots.");
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("Could not hook ProtocolLib: " + t.getMessage() + ". Falling back to armored fireproof zombie honeypots.");
        }
    }

    public void deploySuspicion(Player suspect) {
        if (!isEnabled()) return;
        if (activeSessions.containsKey(suspect.getUniqueId())) return;

        int entityCount = plugin.getConfig().getInt("checks.triggerbot.honeypot-count", 5);
        double radius = plugin.getConfig().getDouble("checks.triggerbot.honeypot-radius", 3.5);
        int durationTicks = plugin.getConfig().getInt("checks.triggerbot.duration-seconds", 5) * 20;
        int hitThreshold = plugin.getConfig().getInt("checks.triggerbot.hit-threshold", 3);

        HoneypotSession session = new HoneypotSession(suspect.getUniqueId(), hitThreshold);
        activeSessions.put(suspect.getUniqueId(), session);

        Location center = suspect.getLocation();
        World world = center.getWorld();

        for (int i = 0; i < entityCount; i++) {
            double angle = (2 * Math.PI * i) / entityCount;
            double x = center.getX() + radius * Math.cos(angle);
            double z = center.getZ() + radius * Math.sin(angle);
            Location spawnLoc = new Location(world, x, center.getY() + 0.5, z);

            Zombie honeypot = (Zombie) world.spawnEntity(spawnLoc, EntityType.ZOMBIE);
            honeypot.setAI(false);
            honeypot.setSilent(true);
            honeypot.setCollidable(false);
            honeypot.setInvulnerable(false);
            honeypot.setCanPickupItems(false);
            honeypot.setBaby(false);
            honeypot.setRemoveWhenFarAway(false);

            // Clear equipment so no floating armor is visible
            honeypot.getEquipment().clear();

            // Full Invisibility + Fire Resistance
            honeypot.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, Integer.MAX_VALUE, 0, false, false, false));
            honeypot.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, Integer.MAX_VALUE, 0, false, false, false));

            // Tag as honeypot
            honeypot.setMetadata(HONEYPOT_TAG, new FixedMetadataValue(plugin, suspect.getUniqueId().toString()));
            honeypot.setCustomNameVisible(false);

            honeypotEntityIds.put(honeypot.getEntityId(), suspect.getUniqueId());
            session.entities.add(honeypot);
        }

        new BukkitRunnable() {
            int ticksAlive = 0;

            @Override
            public void run() {
                try {
                    ticksAlive++;

                    if (!suspect.isOnline() || ticksAlive > durationTicks) {
                        cleanupSession(suspect.getUniqueId());
                        cancel();
                        return;
                    }

                    Location playerLoc = suspect.getLocation();
                    List<Entity> entities = session.entities;
                    for (int i = 0; i < entities.size(); i++) {
                        Entity e = entities.get(i);
                        if (e == null || !e.isValid() || e.isDead()) continue;

                        double radiusVal = 1.1; // Spawn closer (1.1 blocks)
                        Vector baseDir = new Vector(1, 0, 0); // start direction vector
                        double angleDegrees = (360.0 * i) / Math.max(1, entities.size());
                        double sway = 25.0 * Math.sin(ticksAlive * 0.08); // dynamic rotation sway
                        Vector offsetDir = rotateVectorY(baseDir, angleDegrees + sway).normalize().multiply(radiusVal);
                        double yOffset = 0.2 + (0.6 * (i % 3)); // 3 height layers (feet, torso, eye)
                        Location target = playerLoc.clone().add(offsetDir).add(0, yOffset, 0);

                        Vector dir = target.toVector().subtract(e.getLocation().toVector());
                        if (dir.lengthSquared() > 0.01) {
                            e.teleport(target);
                        }

                        // Particle tracers for admins
                        org.bukkit.Particle.DustOptions dust = new org.bukkit.Particle.DustOptions(org.bukkit.Color.RED, 1.2f);
                        for (Player online : Bukkit.getOnlinePlayers()) {
                            if (online.hasPermission("nexaac.admin")) {
                                online.spawnParticle(org.bukkit.Particle.DUST, e.getLocation().add(0, 1, 0), 2, 0.1, 0.3, 0.1, 0.0, dust);
                            }
                        }
                    }
                } catch (Exception err) {
                    plugin.getLogger().severe("Error in TriggerBot honeypot task: " + err.getMessage());
                    cleanupSession(suspect.getUniqueId());
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 5L);
    }

    public void handleAttackEntity(Player attacker, Entity entity) {
        if (!isEnabled()) return;
        if (!entity.hasMetadata(HONEYPOT_TAG)) return;

        String ownerUuid = entity.getMetadata(HONEYPOT_TAG).get(0).asString();
        if (!ownerUuid.equals(attacker.getUniqueId().toString())) return;

        HoneypotSession session = activeSessions.get(attacker.getUniqueId());
        if (session == null) return;

        session.hits++;

        if (session.hits >= session.hitThreshold) {
            PlayerData data = plugin.getPlayerDataManager().getData(attacker);
            flag(attacker, data,
                    "hit " + session.hits + " invisible honeypot fake players in " +
                            plugin.getConfig().getInt("checks.triggerbot.duration-seconds", 5) + "s" +
                            (protocolLibEnabled ? " (detected via client-side player spoofing)" : " (detected via armored honeypot)"), 25);
            cleanupSession(attacker.getUniqueId());
        }
    }

    public boolean isHoneypotEntity(Entity entity) {
        return entity.hasMetadata(HONEYPOT_TAG);
    }

    private void cleanupSession(UUID playerUuid) {
        HoneypotSession session = activeSessions.remove(playerUuid);
        if (session == null) return;
        for (Entity e : session.entities) {
            if (e != null) {
                honeypotEntityIds.remove(e.getEntityId());
                if (!e.isDead()) {
                    e.remove();
                }
            }
        }
    }

    public void cleanupAll() {
        for (UUID uuid : new HashSet<>(activeSessions.keySet())) {
            cleanupSession(uuid);
        }
    }

    public boolean hasActiveSession(UUID uuid) {
        return activeSessions.containsKey(uuid);
    }

    private static class HoneypotSession {
        final UUID targetUuid;
        final int hitThreshold;
        int hits = 0;
        final List<Entity> entities = new ArrayList<>();

        HoneypotSession(UUID targetUuid, int hitThreshold) {
            this.targetUuid = targetUuid;
            this.hitThreshold = hitThreshold;
        }
    }

    private Vector rotateVectorY(Vector v, double angleDegrees) {
        double angleRad = Math.toRadians(angleDegrees);
        double cos = Math.cos(angleRad);
        double sin = Math.sin(angleRad);
        double x = v.getX() * cos - v.getZ() * sin;
        double z = v.getX() * sin + v.getZ() * cos;
        return new Vector(x, v.getY(), z);
    }

    /**
     * Isolated ProtocolLib helper class to prevent ClassNotFoundExceptions if ProtocolLib fails to load.
     */
    private static class ProtocolLibHelper {
        public static void registerPacketListener(NexaAC plugin, Map<Integer, UUID> honeypotEntityIds) {
            com.comphenix.protocol.ProtocolLibrary.getProtocolManager().addPacketListener(
                    new com.comphenix.protocol.events.PacketAdapter(
                            plugin,
                            com.comphenix.protocol.events.ListenerPriority.NORMAL,
                            PacketType.Play.Server.SPAWN_ENTITY
                    ) {
                        @Override
                        public void onPacketSending(com.comphenix.protocol.events.PacketEvent event) {
                            PacketContainer packet = event.getPacket();
                            int entityId = packet.getIntegers().read(0);

                            if (honeypotEntityIds.containsKey(entityId)) {
                                UUID suspectUuid = honeypotEntityIds.get(entityId);
                                Player suspect = Bukkit.getPlayer(suspectUuid);
                                if (suspect == null || !suspect.isOnline()) return;

                                // Send Player Info first
                                sendPlayerInfo(suspect, packet.getUUIDs().read(0));

                                // Rewrite type to PLAYER
                                packet.getEntityTypeModifier().write(0, EntityType.PLAYER);
                            }
                        }
                    }
            );
        }

        private static void sendPlayerInfo(Player suspect, UUID uuid) {
            try {
                PacketContainer infoPacket = new PacketContainer(PacketType.Play.Server.PLAYER_INFO);
                infoPacket.getPlayerInfoActions().write(0, EnumSet.of(com.comphenix.protocol.wrappers.EnumWrappers.PlayerInfoAction.ADD_PLAYER));

                com.comphenix.protocol.wrappers.WrappedGameProfile profile = new com.comphenix.protocol.wrappers.WrappedGameProfile(uuid, "FakePlayer");
                com.comphenix.protocol.wrappers.WrappedGameProfile suspectProfile = com.comphenix.protocol.wrappers.WrappedGameProfile.fromPlayer(suspect);
                if (suspectProfile != null && suspectProfile.getProperties().containsKey("textures")) {
                    profile.getProperties().putAll(suspectProfile.getProperties());
                }

                com.comphenix.protocol.wrappers.PlayerInfoData infoData = new com.comphenix.protocol.wrappers.PlayerInfoData(
                        uuid,
                        10,
                        false,
                        com.comphenix.protocol.wrappers.EnumWrappers.NativeGameMode.SURVIVAL,
                        profile,
                        com.comphenix.protocol.wrappers.WrappedChatComponent.fromText("FakePlayer")
                );

                infoPacket.getPlayerInfoDataLists().write(1, Collections.singletonList(infoData));
                com.comphenix.protocol.ProtocolLibrary.getProtocolManager().sendServerPacket(suspect, infoPacket);
            } catch (Exception ignored) {}
        }
    }
}
