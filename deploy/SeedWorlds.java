package cn.mengxin.setup;

import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.plugin.java.JavaPlugin;

/** One-time terrain import for a new installation. Never load on an existing server. */
public final class SeedWorlds extends JavaPlugin {
  public void onEnable() {
    if (!Bukkit.getIp().equals("127.0.0.1") || !Files.exists(Path.of(".installing"))) {
      throw new IllegalStateException("Expected a fresh, local installation");
    }
    Bukkit.getScheduler().runTaskLater(this, this::seed, 5L);
  }

  private int index;
  private void seed() {
    try {
      if (!Bukkit.getOnlinePlayers().isEmpty()) throw new IllegalStateException("Server in use");
      var worlds = List.of("world", "hg1", "mengxin1", "mengxin2", "bw4a", "bw4b", "bw4c",
          "bw4d", "bw8a", "bw8b", "bw8c", "bw8d");
      if(index < worlds.size()) {
        String id = worlds.get(index++);
        World w = Bukkit.getWorld(id);
        if (w == null) {
          w = new WorldCreator(id).type(WorldType.FLAT).generateStructures(false)
              .generatorSettings("{\"biome\":\"minecraft:the_void\",\"layers\":[{\"block\":\"minecraft:air\",\"height\":1}]}")
              .createWorld();
        }
        if (w == null) throw new IllegalStateException(id);
        w.setKeepSpawnInMemory(false);
        w.setGameRule(GameRule.RANDOM_TICK_SPEED, 0);
        w.setGameRule(GameRule.DO_FIRE_TICK, false);
        w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        w.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        w.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        w.setTime(6000);
        Path path = Path.of("terrain", id + ".blocks");
        if (Files.exists(path)) {
          Map<String,BlockData> palette = new HashMap<>();
          int count = 0;
          try (var input = Files.newBufferedReader(path)) {
            String line;
            while ((line=input.readLine())!=null) {
              String[] t=line.split(" ");
              int x=Integer.parseInt(t[0]),y=Integer.parseInt(t[1]),z=Integer.parseInt(t[2]);
              if (!w.isChunkLoaded(x>>4,z>>4)) w.addPluginChunkTicket(x>>4,z>>4,this);
              w.getBlockAt(x,y,z).setBlockData(palette.computeIfAbsent(t[3],Bukkit::createBlockData),false);
              count++;
            }
          }
          getLogger().info(id + " blocks " + count);
        }
        if (id.equals("world")) w.setSpawnLocation(0,101,0);
        else if (id.equals("hg1")) w.setSpawnLocation(1020,101,1020);
        else if (id.startsWith("mengxin")) w.setSpawnLocation(0,64,0);
        else w.setSpawnLocation(240,128,0);
        w.save();
        w.removePluginChunkTickets(this);
        if (!id.equals("world") && !Bukkit.unloadWorld(w,true)) throw new IllegalStateException("Unload " + id);
        Bukkit.getScheduler().runTaskLater(this, this::seed, 2L);
        return;
      }
      Files.writeString(Path.of(".seeded"), "OK");
    } catch (Exception e) {
      getLogger().log(java.util.logging.Level.SEVERE,"Map import failed",e);
    }
    Bukkit.shutdown();
  }
}
