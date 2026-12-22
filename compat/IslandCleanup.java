package cn.mengxin.compat;

import com.iridium.iridiumskyblock.IridiumSkyblock;
import com.iridium.iridiumskyblock.database.Island;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.inventory.InventoryHolder;

// Read existing chunks asynchronously. Modify only this island's blocks, always on the server
// thread.
public final class IslandCleanup implements Runnable {
  private final World world;
  private final Island island;
  private final IridiumSkyblock plugin = IridiumSkyblock.getInstance();
  private final CompletableFuture<Void> done = new CompletableFuture<>();
  private final ArrayDeque<CompletableFuture<Chunk>> queue = new ArrayDeque<>();
  private int x0, x1, z0, z1;
  private boolean started;

  private IslandCleanup(Island i, World w) {
    island = i;
    world = w;
  }

  public static CompletableFuture<Void> clear(Island island, World world) {
    if (world == null) return CompletableFuture.completedFuture(null);
    IslandCleanup job = new IslandCleanup(island, world);
    Bukkit.getScheduler().runTaskLater(job.plugin, job, 1L);
    return job.done;
  }

  public void run() {
    try {
      if (!started) {
        Location lo = island.getMaximumPosition1(world), hi = island.getMaximumPosition2(world);
        x0 = lo.getBlockX();
        x1 = hi.getBlockX();
        z0 = lo.getBlockZ();
        z1 = hi.getBlockZ();
        if (x1 < x0 || z1 < z0) throw new IllegalStateException("Bad island bounds");
        for (int x = x0 >> 4; x <= x1 >> 4; x++)
          for (int z = z0 >> 4; z <= z1 >> 4; z++) queue.add(world.getChunkAtAsync(x, z, false));
        started = true;
      }
      long until = System.nanoTime() + 5500000L;
      while (!queue.isEmpty() && queue.peek().isDone() && System.nanoTime() < until) {
        Chunk c = queue.remove().join();
        if (c == null) continue;
        if (!c.isLoaded()) {
          queue.add(world.getChunkAtAsync(c.getX(), c.getZ(), false));
          continue;
        }
        int sx = c.getX() << 4, sz = c.getZ() << 4;
        for (int x = Math.max(x0, sx); x <= Math.min(x1, sx + 15); x++)
          for (int z = Math.max(z0, sz); z <= Math.min(z1, sz + 15); z++) {
            int top = world.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE);
            for (int y = top; y >= world.getMinHeight(); y--) {
              Block b = world.getBlockAt(x, y, z);
              if (b.getType().isAir()) continue;
              if (b.getState() instanceof InventoryHolder holder) holder.getInventory().clear();
              b.setType(Material.AIR, false);
            }
          }
      }
      if (queue.isEmpty()) done.complete(null);
      else Bukkit.getScheduler().runTaskLater(plugin, this, 1L);
    } catch (Throwable e) {
      done.completeExceptionally(e);
      plugin.getLogger().severe("Island cleanup failed: " + e);
    }
  }
}
