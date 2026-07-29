package dev.noahcode.nexaac.listener;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import dev.noahcode.nexaac.manager.CheckManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

public class PacketListener implements Listener {

    private final NexaAC plugin;
    private final CheckManager checkManager;

    public PacketListener(NexaAC plugin, CheckManager checkManager) {
        this.plugin = plugin;
        this.checkManager = checkManager;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (plugin.shouldBypass(player)) return;

        PlayerData data = plugin.getPlayerDataManager().getData(player);

        // Timer check — track packet arrival rate
        if (event.getTo() != null) {
            checkManager.timer.handlePacket(player, data, event.getFrom(), event.getTo());
        }

        // BadPackets position check
        if (event.getTo() != null) {
            checkManager.badPackets.handlePosition(player, data, event.getFrom(), event.getTo());
        }
    }
}
