package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.wrappers.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.event.EventHandler;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.*;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ReplayManager {

    private final NexaAC plugin;
    private final Map<UUID, Queue<ReplayFrame>> playerBuffers = new ConcurrentHashMap<>();
    private final Map<UUID, PlaybackSession> activePlaybacks = new ConcurrentHashMap<>();
    private final File replaysFolder;
    private final File indexFile;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    /**
     * Initializes replay storage and starts periodic recording for eligible online players.
     *
     * @param plugin the plugin that provides configuration, player data, and task scheduling
     */
    public ReplayManager(NexaAC plugin) {
        this.plugin = plugin;
        this.replaysFolder = new File(plugin.getDataFolder(), "replays");
        if (!replaysFolder.exists()) {
            replaysFolder.mkdirs();
        }
        this.indexFile = new File(replaysFolder, "index.json");
        
        // Start global recording task (ticks once every server tick)
        new BukkitRunnable() {
            @Override
            public void run() {
                int sampleRate = plugin.getConfig().getInt("replays.sample-rate", 1);
                if (sampleRate <= 0) sampleRate = 1;
                
                long currentTick = Bukkit.getCurrentTick();
                if (currentTick % sampleRate != 0) return;

                for (Player player : Bukkit.getOnlinePlayers()) {
                    if (plugin.shouldBypass(player)) continue;
                    recordTick(player);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void recordTick(Player player) {
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        if (data == null) return;

        Queue<ReplayFrame> buffer = playerBuffers.computeIfAbsent(player.getUniqueId(), k -> new LinkedList<>());
        
        // Configurable buffer length (seconds, e.g. 30s)
        int bufferSeconds = plugin.getConfig().getInt("replays.buffer-seconds", 30);
        int sampleRate = plugin.getConfig().getInt("replays.sample-rate", 1);
        int maxFrames = (bufferSeconds * 20) / (sampleRate <= 0 ? 1 : sampleRate);

        ReplayFrame frame = new ReplayFrame();
        frame.timestamp = System.currentTimeMillis();
        Location loc = player.getLocation();
        frame.x = loc.getX();
        frame.y = loc.getY();
        frame.z = loc.getZ();
        frame.yaw = loc.getYaw();
        frame.pitch = loc.getPitch();
        
        org.bukkit.util.Vector vel = player.getVelocity();
        frame.vx = vel.getX();
        frame.vy = vel.getY();
        frame.vz = vel.getZ();
        frame.onGround = player.isOnGround();
        
        ItemStack held = player.getInventory().getItemInMainHand();
        frame.heldItem = (held != null && held.getType() != Material.AIR) ? held.getType().name() : "AIR";
        
        byte mask = 0;
        if (data.swungThisTick) mask |= 1;
        if (data.attackedThisTick) mask |= 2;
        frame.eventMask = mask;

        // Reset tick flags
        data.swungThisTick = false;
        data.attackedThisTick = false;

        // Nearby entity snapshot (at combat moments or occasionally)
        if (mask > 0) {
            frame.entities = new ArrayList<>();
            for (Entity e : player.getNearbyEntities(8, 8, 8)) {
                EntitySnapshot snap = new EntitySnapshot();
                snap.id = e.getEntityId();
                snap.type = e.getType().name();
                snap.dx = e.getLocation().getX() - frame.x;
                snap.dy = e.getLocation().getY() - frame.y;
                snap.dz = e.getLocation().getZ() - frame.z;
                frame.entities.add(snap);
            }
        }

        buffer.offer(frame);
        while (buffer.size() > maxFrames) {
            buffer.poll();
        }
    }

    /**
     * Clears the recorded replay buffer for a player.
     *
     * @param uuid the UUID of the player whose buffer should be cleared
     */
    public void clearBuffer(UUID uuid) {
        playerBuffers.remove(uuid);
    }

    /**
     * Saves the player's buffered replay frames and records metadata in the replay index.
     *
     * @param player the player whose replay buffer is saved
     * @param check the check associated with the replay
     * @param vl the violation level associated with the replay
     * @return the generated replay identifier, or {@code null} if no frames are available or the replay cannot be written
     */
    public synchronized String saveReplay(Player player, String check, int vl) {
        Queue<ReplayFrame> buffer = playerBuffers.get(player.getUniqueId());
        if (buffer == null || buffer.isEmpty()) return null;

        // Clone current buffer
        List<ReplayFrame> frames = new ArrayList<>(buffer);
        String flagId = generateSecureId();
        File file = new File(replaysFolder, flagId + ".bin");

        // Write frames to binary file
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)))) {
            out.writeInt(frames.size());
            for (ReplayFrame frame : frames) {
                frame.write(out);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to save replay binary data: " + e.getMessage());
            return null;
        }

        // Save metadata to JSON index
        try {
            JsonArray index = new JsonArray();
            if (indexFile.exists()) {
                String existing = new String(Files.readAllBytes(indexFile.toPath()), "UTF-8");
                if (!existing.trim().isEmpty()) {
                    index = JsonParser.parseString(existing).getAsJsonArray();
                }
            }

            JsonObject entry = new JsonObject();
            entry.addProperty("flagId", flagId);
            entry.addProperty("player", player.getName());
            entry.addProperty("uuid", player.getUniqueId().toString());
            entry.addProperty("check", check);
            entry.addProperty("timestamp", System.currentTimeMillis());
            entry.addProperty("vl", vl);
            
            // guilt confidence percentage 0-100
            int confidence = 50;
            if (check.toLowerCase().contains("triggerbot") || check.toLowerCase().contains("autoclicker")) {
                confidence = 99;
            } else if (vl > 100) {
                confidence = 95;
            } else if (vl > 50) {
                confidence = 85;
            } else if (vl > 30) {
                confidence = 70;
            }
            entry.addProperty("confidence", confidence);
            entry.addProperty("filePath", "replays/" + flagId + ".bin");

            index.add(entry);
            try (FileWriter writer = new FileWriter(indexFile)) {
                gson.toJson(index, writer);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to save replay metadata to index: " + e.getMessage());
        }

        return flagId;
    }

    /**
     * Loads the recorded frames for a saved replay.
     *
     * @param flagId the identifier of the replay file
     * @return the replay frames, or {@code null} if the file is missing or cannot be read
     */
    public List<ReplayFrame> loadReplayFrames(String flagId) {
        File file = new File(replaysFolder, flagId + ".bin");
        if (!file.exists()) return null;

        List<ReplayFrame> frames = new ArrayList<>();
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            int size = in.readInt();
            for (int i = 0; i < size; i++) {
                frames.add(ReplayFrame.read(in));
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to load replay binary data: " + e.getMessage());
            return null;
        }
        return frames;
    }

    /**
     * Loads the metadata for saved replays.
     *
     * @return the saved replay metadata, or an empty array if the index file is unavailable or invalid
     */
    public JsonArray getReplaysList() {
        if (!indexFile.exists()) return new JsonArray();
        try {
            String content = new String(Files.readAllBytes(indexFile.toPath()), "UTF-8");
            return JsonParser.parseString(content).getAsJsonArray();
        } catch (Exception e) {
            return new JsonArray();
        }
    }

    /**
     * Generates an eight-character alphanumeric identifier.
     *
     * @return a randomly generated alphanumeric identifier
     */
    private String generateSecureId() {
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        SecureRandom rnd = new SecureRandom();
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /**
     * Starts replay playback for a staff player using a saved replay ID or an online player's recording buffer.
     *
     * @param staff    the player who will view the replay
     * @param idOrName a saved replay ID or the name of an online player
     * @return {@code true} if playback starts successfully, {@code false} if replay data is unavailable
     */
    public boolean startPlayback(Player staff, String idOrName) {
        List<ReplayFrame> frames = null;
        String name = idOrName;
        
        // Check if idOrName is a flag ID
        File file = new File(replaysFolder, idOrName + ".bin");
        if (file.exists()) {
            frames = loadReplayFrames(idOrName);
            // Find player name from index
            JsonArray list = getReplaysList();
            for (int i = 0; i < list.size(); i++) {
                JsonObject obj = list.get(i).getAsJsonObject();
                if (obj.get("flagId").getAsString().equalsIgnoreCase(idOrName)) {
                    name = obj.get("player").getAsString();
                    break;
                }
            }
        } else {
            // Check if player is online and has active recording buffer
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().equalsIgnoreCase(idOrName)) {
                    Queue<ReplayFrame> buffer = playerBuffers.get(p.getUniqueId());
                    if (buffer != null && !buffer.isEmpty()) {
                        frames = new ArrayList<>(buffer);
                        name = p.getName();
                    }
                    break;
                }
            }
        }

        if (frames == null || frames.isEmpty()) {
            staff.sendMessage(ChatColor.RED + "Replay data not found for: " + idOrName);
            return false;
        }

        stopPlayback(staff);

        // Put staff into Spectator mode and teleport them near the replay start location
        staff.setGameMode(org.bukkit.GameMode.SPECTATOR);
        ReplayFrame first = frames.get(0);
        Location startLoc = new Location(staff.getWorld(), first.x, first.y + 1.0, first.z);
        staff.teleport(startLoc);

        PlaybackSession session = new PlaybackSession(staff, frames, name);
        activePlaybacks.put(staff.getUniqueId(), session);
        session.start();
        return true;
    }

    /**
     * Stops the active replay playback for a staff player.
     *
     * @param staff the staff player whose playback should be stopped
     */
    public void stopPlayback(Player staff) {
        PlaybackSession session = activePlaybacks.remove(staff.getUniqueId());
        if (session != null) {
            session.stop();
        }
    }

    /**
     * Retrieves the active replay playback session for a staff player.
     *
     * @param staff the staff player whose playback session is requested
     * @return the active playback session, or {@code null} if none exists
     */
    public PlaybackSession getPlaybackSession(Player staff) {
        return activePlaybacks.get(staff.getUniqueId());
    }

    public static class ReplayFrame {
        public long timestamp;
        public double x, y, z;
        public float yaw, pitch;
        public double vx, vy, vz;
        public boolean onGround;
        public String heldItem;
        public byte eventMask; // bit 0: swing, bit 1: attack
        public List<EntitySnapshot> entities;

        /**
         * Writes this replay frame to a binary output stream.
         *
         * @param out the stream to receive the frame data
         * @throws IOException if the frame cannot be written
         */
        public void write(DataOutputStream out) throws IOException {
            out.writeLong(timestamp);
            out.writeDouble(x);
            out.writeDouble(y);
            out.writeDouble(z);
            out.writeFloat(yaw);
            out.writeFloat(pitch);
            out.writeDouble(vx);
            out.writeDouble(vy);
            out.writeDouble(vz);
            out.writeBoolean(onGround);
            out.writeUTF(heldItem != null ? heldItem : "AIR");
            out.writeByte(eventMask);
            if (entities == null) {
                out.writeInt(0);
            } else {
                out.writeInt(entities.size());
                for (EntitySnapshot e : entities) {
                    out.writeInt(e.id);
                    out.writeUTF(e.type);
                    out.writeDouble(e.dx);
                    out.writeDouble(e.dy);
                    out.writeDouble(e.dz);
                }
            }
        }

        /**
         * Reads a replay frame and its entity snapshots from a binary input stream.
         *
         * @param in the stream containing the serialized replay frame
         * @return the reconstructed replay frame
         * @throws IOException if the frame cannot be read
         */
        public static ReplayFrame read(DataInputStream in) throws IOException {
            ReplayFrame f = new ReplayFrame();
            f.timestamp = in.readLong();
            f.x = in.readDouble();
            f.y = in.readDouble();
            f.z = in.readDouble();
            f.yaw = in.readFloat();
            f.pitch = in.readFloat();
            f.vx = in.readDouble();
            f.vy = in.readDouble();
            f.vz = in.readDouble();
            f.onGround = in.readBoolean();
            f.heldItem = in.readUTF();
            f.eventMask = in.readByte();
            int count = in.readInt();
            if (count > 0) {
                f.entities = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    EntitySnapshot snap = new EntitySnapshot();
                    snap.id = in.readInt();
                    snap.type = in.readUTF();
                    snap.dx = in.readDouble();
                    snap.dy = in.readDouble();
                    snap.dz = in.readDouble();
                    f.entities.add(snap);
                }
            }
            return f;
        }
    }

    public static class EntitySnapshot {
        public int id;
        public String type;
        public double dx, dy, dz;
    }

    public class PlaybackSession {
        private final Player staff;
        private final List<ReplayFrame> frames;
        private final String suspectName;
        private final int entityId;
        private final UUID npcUuid;
        private int currentIndex = 0;
        private boolean paused = false;
        private double speedMultiplier = 1.0;
        private BukkitRunnable runTask;

        /**
         * Creates a playback session for displaying recorded frames to a staff player.
         *
         * @param staff       the player who will view the playback
         * @param frames      the recorded frames to play
         * @param suspectName the name associated with the recorded player
         */
        public PlaybackSession(Player staff, List<ReplayFrame> frames, String suspectName) {
            this.staff = staff;
            this.frames = frames;
            this.suspectName = suspectName;
            this.entityId = 300000 + new SecureRandom().nextInt(50000);
            this.npcUuid = UUID.randomUUID();
        }

        /**
         * Starts playback by spawning the replay NPC and scheduling frame updates for the staff player.
         */
        public void start() {
            // 1. Send Player Info Add packet
            sendPlayerInfo(com.comphenix.protocol.wrappers.EnumWrappers.PlayerInfoAction.ADD_PLAYER);

            // 2. Spawn NPC
            spawnNPC();

            // Run playback tick task
            runTask = new BukkitRunnable() {
                private double accum = 0.0;
                @Override
                public void run() {
                    if (paused || !staff.isOnline()) return;

                    accum += speedMultiplier;
                    int ticksToAdvance = (int) accum;
                    accum -= ticksToAdvance;

                    for (int i = 0; i < ticksToAdvance; i++) {
                        if (currentIndex >= frames.size()) {
                            staff.sendMessage(ChatColor.GREEN + "Replay finished.");
                            stopPlayback(staff);
                            cancel();
                            return;
                        }
                        ReplayFrame frame = frames.get(currentIndex);
                        playFrame(frame);
                        currentIndex++;
                    }
                }
            };
            runTask.runTaskTimer(plugin, 1L, 1L);
        }

        /**
         * Updates the replay NPC to match a recorded frame and displays any recorded main-hand swing.
         *
         * @param frame the recorded frame to display
         */
        private void playFrame(ReplayFrame frame) {
            try {
                // Rel move look / teleport packet
                PacketContainer teleport = new PacketContainer(PacketType.Play.Server.ENTITY_TELEPORT);
                teleport.getIntegers().write(0, entityId);
                teleport.getDoubles().write(0, frame.x);
                teleport.getDoubles().write(1, frame.y);
                teleport.getDoubles().write(2, frame.z);
                teleport.getBytes().write(0, (byte) (frame.yaw * 256.0F / 360.0F));
                teleport.getBytes().write(1, (byte) (frame.pitch * 256.0F / 360.0F));
                teleport.getBooleans().write(0, frame.onGround);
                com.comphenix.protocol.ProtocolLibrary.getProtocolManager().sendServerPacket(staff, teleport);

                // Arm swing / attack events
                if ((frame.eventMask & 1) != 0) {
                    PacketContainer swing = new PacketContainer(PacketType.Play.Server.ANIMATION);
                    swing.getIntegers().write(0, entityId);
                    swing.getIntegers().write(1, 0); // 0 = main hand swing
                    com.comphenix.protocol.ProtocolLibrary.getProtocolManager().sendServerPacket(staff, swing);
                }
            } catch (Exception ignored) {}
        }

        /**
         * Spawns the replay NPC at the current frame's recorded position and orientation.
         */
        private void spawnNPC() {
            try {
                ReplayFrame first = frames.get(currentIndex);
                PacketContainer spawn = new PacketContainer(PacketType.Play.Server.SPAWN_ENTITY);
                spawn.getIntegers().write(0, entityId);
                spawn.getUUIDs().write(0, npcUuid);
                spawn.getEntityTypeModifier().write(0, org.bukkit.entity.EntityType.PLAYER);
                spawn.getDoubles().write(0, first.x);
                spawn.getDoubles().write(1, first.y);
                spawn.getDoubles().write(2, first.z);
                spawn.getBytes().write(0, (byte) (first.yaw * 256.0F / 360.0F));
                spawn.getBytes().write(1, (byte) (first.pitch * 256.0F / 360.0F));
                com.comphenix.protocol.ProtocolLibrary.getProtocolManager().sendServerPacket(staff, spawn);
            } catch (Exception ignored) {}
        }

        /**
         * Sends a player information packet for the replay NPC to the staff player.
         *
         * @param action the player information action to apply
         */
        private void sendPlayerInfo(com.comphenix.protocol.wrappers.EnumWrappers.PlayerInfoAction action) {
            try {
                PacketContainer info = new PacketContainer(PacketType.Play.Server.PLAYER_INFO);
                info.getPlayerInfoActions().write(0, EnumSet.of(action));
                
                WrappedGameProfile profile = new WrappedGameProfile(npcUuid, suspectName);
                Player suspect = Bukkit.getPlayer(suspectName);
                if (suspect != null) {
                    WrappedGameProfile suspectProfile = WrappedGameProfile.fromPlayer(suspect);
                    if (suspectProfile != null && suspectProfile.getProperties().containsKey("textures")) {
                        profile.getProperties().putAll(suspectProfile.getProperties());
                    }
                }
                
                PlayerInfoData infoData = new PlayerInfoData(
                    npcUuid,
                    0,
                    false,
                    com.comphenix.protocol.wrappers.EnumWrappers.NativeGameMode.SURVIVAL,
                    profile,
                    WrappedChatComponent.fromText(suspectName)
                );
                info.getPlayerInfoDataLists().write(1, Collections.singletonList(infoData));
                com.comphenix.protocol.ProtocolLibrary.getProtocolManager().sendServerPacket(staff, info);
            } catch (Exception ignored) {}
        }

        /**
         * Stops playback and removes the replay NPC from the staff player's client.
         */
        public void stop() {
            if (runTask != null) runTask.cancel();
            
            // Destroy entity
            try {
                PacketContainer destroy = new PacketContainer(PacketType.Play.Server.ENTITY_DESTROY);
                destroy.getIntLists().write(0, Collections.singletonList(entityId));
                com.comphenix.protocol.ProtocolLibrary.getProtocolManager().sendServerPacket(staff, destroy);
            } catch (Exception ignored) {}

            // Remove from player info list
            sendPlayerInfo(com.comphenix.protocol.wrappers.EnumWrappers.PlayerInfoAction.REMOVE_PLAYER);
        }

        /**
         * Pauses replay playback and notifies the staff player.
         */
        public void pause() {
            this.paused = true;
            staff.sendMessage(ChatColor.YELLOW + "Replay paused.");
        }

        /**
         * Resumes playback for the staff player.
         */
        public void resume() {
            this.paused = false;
            staff.sendMessage(ChatColor.GREEN + "Replay resumed.");
        }

        /**
         * Sets the playback speed multiplier.
         *
         * @param multiplier the requested playback speed, clamped between 0.1x and 5.0x
         */
        public void setSpeed(double multiplier) {
            this.speedMultiplier = Math.max(0.1, Math.min(5.0, multiplier));
            staff.sendMessage(ChatColor.GREEN + "Playback speed set to: " + speedMultiplier + "x");
        }

        /**
         * Moves playback to the specified elapsed time.
         *
         * @param seconds the target playback position in seconds
         */
        public void seek(int seconds) {
            int frameIndex = (seconds * 20) / plugin.getConfig().getInt("replays.sample-rate", 1);
            this.currentIndex = Math.max(0, Math.min(frames.size() - 1, frameIndex));
            staff.sendMessage(ChatColor.GREEN + "Seeked to " + seconds + " seconds.");
        }
    }

    /**
     * Releases replay data and playback resources when a player leaves the server.
     *
     * @param event the player quit event
     */
    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        clearBuffer(uuid);
        stopPlayback(event.getPlayer());
    }
}
