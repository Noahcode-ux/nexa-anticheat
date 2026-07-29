package dev.noahcode.nexaac.checks.world;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

public class AntiXrayCheck extends Check {

    private static final EnumSet<Material> NATURAL_MINING_BLOCKS = EnumSet.of(
            Material.STONE, Material.DEEPSLATE, Material.TUFF,
            Material.GRANITE, Material.DIORITE, Material.ANDESITE,
            Material.CALCITE, Material.DRIPSTONE_BLOCK, Material.NETHERRACK,
            Material.BASALT, Material.BLACKSTONE, Material.END_STONE
    );

    private static final EnumSet<Material> VALUABLE_ORES = EnumSet.of(
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE,
            Material.ANCIENT_DEBRIS
    );

    private static final EnumSet<Material> DIAMOND_ORES = EnumSet.of(
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE
    );

    private static final BlockFace[] FACES = {
            BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private final Set<BlockKey> playerPlacedValuables = new HashSet<>();

    public AntiXrayCheck(NexaAC plugin) {
        super(plugin, "xray", "mining", "Suspicious hidden ore mining pattern");
    }

    public void handleBlockPlace(Block block) {
        if (VALUABLE_ORES.contains(block.getType())) {
            playerPlacedValuables.add(BlockKey.from(block));
        }
    }

    public void handleBlockBreak(Player player, PlayerData data, Block block) {
        if (!isEnabled()) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (plugin.shouldBypass(player)) return;

        Material type = block.getType();
        BlockKey key = BlockKey.from(block);
        boolean playerPlaced = playerPlacedValuables.remove(key);

        if (NATURAL_MINING_BLOCKS.contains(type)) {
            data.xrayMinedNatural++;
            updateTunnelPattern(data, block);
            decay(data);
            return;
        }

        if (!VALUABLE_ORES.contains(type) || playerPlaced) {
            return;
        }

        boolean hidden = isHidden(block);
        data.xrayValuableOres++;
        if (DIAMOND_ORES.contains(type)) {
            data.xrayDiamondOres++;
        }
        if (hidden) {
            data.xrayHiddenValuableOres++;
            if (block.getY() <= plugin.getConfig().getInt("checks.xray.deep-y-level", 20)) {
                data.xrayDeepHiddenValuableOres++;
            }
        }

        double valuableRatio = ratio(data.xrayValuableOres, data.xrayMinedNatural);
        double hiddenRatio = ratio(data.xrayHiddenValuableOres, data.xrayValuableOres);
        double tunnelBonus = data.xrayStraightTunnelBlocks >= 28 ? 1.5 : 0.0;

        if (hidden) {
            data.xrayBuffer += 1.0 + (valuableRatio * 22.0) + (hiddenRatio * 2.0) + tunnelBonus;
        } else {
            data.xrayBuffer += Math.max(0.2, valuableRatio * 8.0);
        }

        int minNatural = plugin.getConfig().getInt("checks.xray.min-natural-blocks", 80);
        int minHidden = plugin.getConfig().getInt("checks.xray.min-hidden-ores", 5);
        double flagBuffer = plugin.getConfig().getDouble("checks.xray.flag-buffer", 18.0);

        if (data.xrayMinedNatural >= minNatural &&
                data.xrayHiddenValuableOres >= minHidden &&
                data.xrayBuffer >= flagBuffer) {
            flag(player, data, "hiddenOres=" + data.xrayHiddenValuableOres +
                    " valuable=" + data.xrayValuableOres +
                    " natural=" + data.xrayMinedNatural +
                    " oreRatio=" + String.format("%.2f%%", valuableRatio * 100.0) +
                    " hiddenRatio=" + String.format("%.0f%%", hiddenRatio * 100.0) +
                    " tunnel=" + data.xrayStraightTunnelBlocks +
                    " buffer=" + String.format("%.1f", data.xrayBuffer), 8);
            data.xrayBuffer = Math.max(6.0, data.xrayBuffer * 0.45);
        }
    }

    public String buildReport(PlayerData data) {
        long minutes = Math.max(1L, (System.currentTimeMillis() - data.xraySessionStart) / 60000L);
        double valuableRatio = ratio(data.xrayValuableOres, data.xrayMinedNatural);
        double hiddenRatio = ratio(data.xrayHiddenValuableOres, data.xrayValuableOres);
        return "Session " + minutes + "m | natural=" + data.xrayMinedNatural +
                " valuable=" + data.xrayValuableOres +
                " diamonds=" + data.xrayDiamondOres +
                " hidden=" + data.xrayHiddenValuableOres +
                " deepHidden=" + data.xrayDeepHiddenValuableOres +
                " oreRatio=" + String.format("%.2f%%", valuableRatio * 100.0) +
                " hiddenRatio=" + String.format("%.0f%%", hiddenRatio * 100.0) +
                " tunnel=" + data.xrayStraightTunnelBlocks +
                " buffer=" + String.format("%.1f", data.xrayBuffer);
    }

    private void decay(PlayerData data) {
        if (data.xrayMinedNatural % 20 == 0) {
            data.xrayBuffer = Math.max(0.0, data.xrayBuffer - 0.75);
        }
    }

    private void updateTunnelPattern(PlayerData data, Block block) {
        int x = block.getX();
        int y = block.getY();
        int z = block.getZ();
        int dx = Integer.compare(x - data.xrayLastBreakX, 0);
        int dz = Integer.compare(z - data.xrayLastBreakZ, 0);
        boolean adjacent = data.xrayLastBreakX != Integer.MIN_VALUE &&
                Math.abs(x - data.xrayLastBreakX) + Math.abs(y - data.xrayLastBreakY) + Math.abs(z - data.xrayLastBreakZ) <= 2;

        if (adjacent && y == data.xrayLastBreakY && (dx != 0 || dz != 0) &&
                dx == data.xrayTunnelDirectionX && dz == data.xrayTunnelDirectionZ) {
            data.xrayStraightTunnelBlocks++;
        } else if (adjacent && y == data.xrayLastBreakY && (dx != 0 || dz != 0)) {
            data.xrayStraightTunnelBlocks = Math.max(1, data.xrayStraightTunnelBlocks / 2);
            data.xrayTunnelDirectionX = dx;
            data.xrayTunnelDirectionZ = dz;
        } else {
            data.xrayStraightTunnelBlocks = Math.max(0, data.xrayStraightTunnelBlocks - 1);
        }

        data.xrayLastBreakX = x;
        data.xrayLastBreakY = y;
        data.xrayLastBreakZ = z;
    }

    private boolean isHidden(Block block) {
        for (BlockFace face : FACES) {
            Block relative = block.getRelative(face);
            if (!relative.getType().isOccluding()) {
                return false;
            }
        }
        return true;
    }

    private double ratio(int value, int total) {
        return total <= 0 ? 0.0 : (double) value / (double) total;
    }

    private record BlockKey(String world, int x, int y, int z) {
        static BlockKey from(Block block) {
            return new BlockKey(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        }
    }
}
