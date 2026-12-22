package cn.mengxin.arcade;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.generator.*;

final class Scenes extends ChunkGenerator {
  static final String WORLD = "mx_arcade_v1";

  private record Tile(int x, int y, int z, BlockData block) {}

  private final Map<Long, List<Tile>> chunks = new HashMap<>();
  private final Map<String, BlockData> palette = new HashMap<>();
  final List<Location> academy = new ArrayList<>(), mall = new ArrayList<>();

  private long index(int cx, int cz) {
    return ((long) cx << 32) ^ (cz & 0xffffffffL);
  }

  Scenes(Arcade plugin) throws IOException {
    load(plugin, "pillars", 0);
    load(plugin, "colors", 256);
    load(plugin, "tag", 512);
    load(plugin, "academy", 768);
    load(plugin, "mall", 1024);
    load(plugin, "build", 1280);
    // All eight courtyards share immutable chunk templates.
    var original = new HashMap<>(chunks);
    original.forEach(
        (k, v) -> {
          int cx = (int) (k >> 32);
          if (cx >= 76) for (int i = 1; i < 8; i++) chunks.put(index(cx + 16 * i, k.intValue()), v);
        });
  }

  private void load(Arcade p, String name, int offset) throws IOException {
    try (var stream = new GZIPInputStream(Objects.requireNonNull(p.getResource(name + ".gz")));
        var in = new BufferedReader(new InputStreamReader(stream))) {
      for (String s; (s = in.readLine()) != null; ) {
        String[] row = s.split(" ", 4);
        int x = offset + Integer.parseInt(row[0]),
            y = Integer.parseInt(row[1]),
            z = Integer.parseInt(row[2]);
        BlockData block =
            palette.computeIfAbsent(row[3], b -> Bukkit.createBlockData("minecraft:" + b));
        chunks
            .computeIfAbsent(index(x >> 4, z >> 4), k -> new ArrayList<>())
            .add(new Tile(x & 15, y, z & 15, block));
      }
    }
  }

  @Override
  public void generateNoise(WorldInfo info, Random random, int x, int z, ChunkData chunk) {
    for (var t : chunks.getOrDefault(index(x, z), List.of()))
      chunk.setBlock(t.x, t.y, t.z, t.block);
  }

  @Override
  public Location getFixedSpawnLocation(World world, Random rng) {
    return new Location(world, 256.5, 69, .5);
  }

  private void points(Arcade p, String name, int offset, List<Location> out) throws IOException {
    try (var in =
        new BufferedReader(
            new InputStreamReader(Objects.requireNonNull(p.getResource(name + ".txt"))))) {
      for (String s; (s = in.readLine()) != null; ) {
        var a = s.split(" ");
        out.add(
            new Location(
                p.world,
                Integer.parseInt(a[0]) + offset + .5,
                Integer.parseInt(a[1]) + .12,
                Integer.parseInt(a[2]) + .5,
                Float.parseFloat(a[3]),
                0));
      }
    }
  }

  void start(Arcade p) throws IOException {
    Path dir = Bukkit.getWorldContainer().toPath().resolve(WORLD);
    // Only this dedicated, disposable terrain belongs to the generator.
    // Skip arbitrary files, worlds without our marker and symbolic links.
    Path marker = dir.resolve(".mengxin-arcade");
    if (Bukkit.getWorld(WORLD) != null || Files.isSymbolicLink(dir))
      throw new IOException("World name in use");
    if (Files.exists(dir)) {
      if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
          || !Files.readString(marker).equals("generated-1"))
        throw new IOException("Refusing to touch existing world " + dir);
      for (String sub : List.of("region", "entities", "poi")) {
        Path folder = dir.resolve(sub);
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) continue;
        try (var files = Files.newDirectoryStream(folder, "r.*.*.mca")) {
          for (Path f : files)
            if (Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)
                && f.getFileName().toString().matches("r[.]-?[0-9]+[.]-?[0-9]+[.]mca"))
              Files.delete(f);
        }
      }
    } else {
      Files.createDirectory(dir);
      Files.writeString(marker, "generated-1", StandardOpenOption.CREATE_NEW);
    }
    World w =
        new WorldCreator(WORLD)
            .generator(this)
            .type(WorldType.FLAT)
            .generatorSettings(
                "{\"biome\":\"minecraft:the_void\",\"layers\":[{\"block\":\"minecraft:air\",\"height\":1}]}")
            .generateStructures(false)
            .createWorld();
    p.world = Objects.requireNonNull(w);
    w.setKeepSpawnInMemory(false);
    w.setAutoSave(false);
    w.setDifficulty(Difficulty.NORMAL);
    w.setPVP(true);
    w.setTime(3000);
    w.setStorm(false);
    w.setThundering(false);
    w.setGameRule(GameRule.RANDOM_TICK_SPEED, 0);
    for (var rule :
        List.of(
            GameRule.DO_DAYLIGHT_CYCLE,
            GameRule.DO_WEATHER_CYCLE,
            GameRule.DO_FIRE_TICK,
            GameRule.DO_MOB_SPAWNING,
            GameRule.MOB_GRIEFING,
            GameRule.DO_TILE_DROPS,
            GameRule.DO_PATROL_SPAWNING,
            GameRule.DO_TRADER_SPAWNING,
            GameRule.ANNOUNCE_ADVANCEMENTS)) w.setGameRule(rule, false);
    points(p, "academy", 768, academy);
    points(p, "mall", 1024, mall);
    p.getLogger()
        .info(
            "Arcade ready, "
                + chunks.size()
                + " terrain chunks, "
                + palette.size()
                + " block states.");
  }
}
