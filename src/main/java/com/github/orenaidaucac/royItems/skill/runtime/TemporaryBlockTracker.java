package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks temporary world block changes (Prison, SetBlockType, BlockWave, etc.)
 * so they are reliably restored on expiry, reload, or plugin disable.
 */
public final class TemporaryBlockTracker {

    private final RoyItems plugin;
    private final Map<Location, BlockData> originalBlocks = new ConcurrentHashMap<>();

    public TemporaryBlockTracker(RoyItems plugin) {
        this.plugin = plugin;
    }

    public void setTemporaryBlock(Location loc, BlockData tempData, int durationTicks) {
        if (loc == null || loc.getWorld() == null || tempData == null) return;
        Location key = loc.getBlock().getLocation();
        Block block = key.getBlock();
        originalBlocks.putIfAbsent(key, block.getBlockData().clone());
        block.setBlockData(tempData, false);

        if (durationTicks > 0 && plugin != null && plugin.isEnabled()) {
            plugin.getPlatformScheduler().runLocationDelayed(key, () -> restoreBlock(key), durationTicks);
        }
    }

    public void restoreBlock(Location key) {
        if (key == null) return;
        BlockData orig = originalBlocks.remove(key);
        if (orig != null && key.getWorld() != null) {
            key.getBlock().setBlockData(orig, false);
        }
    }

    public void restoreAll() {
        for (Location key : originalBlocks.keySet().toArray(new Location[0])) {
            BlockData orig = originalBlocks.remove(key);
            if (orig != null && key.getWorld() != null) {
                try {
                    key.getBlock().setBlockData(orig, false);
                } catch (Exception ignored) {}
            }
        }
        originalBlocks.clear();
    }
}
