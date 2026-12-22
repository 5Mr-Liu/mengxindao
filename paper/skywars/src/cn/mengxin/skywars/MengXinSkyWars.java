package cn.mengxin.skywars;

import cn.mengxin.ui.GameUi;
import cn.mengxin.ui.Stats;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.WorldCreator;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.block.data.BlockData;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Egg;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/** SkyWars islands with loot refills and snapshot resets. */
public class MengXinSkyWars extends JavaPlugin implements Listener, CommandExecutor {

  public enum State {
    WAITING,
    STARTING,
    RUNNING,
    ENDING
  }

  public static class Arena {
    public String id;
    public String mapName;
    public String worldName;
    public Location pos1;
    public Location pos2;
    public final List<Location> spawns = new ArrayList<>();
    public boolean enabled;
    public State state = State.WAITING;

    public final Set<UUID> players = new LinkedHashSet<>();
    public final Set<UUID> spectators = new LinkedHashSet<>();
    public BukkitTask countdownTask;
    public BukkitTask resetTask;
    public int countdown;
    public int elapsed;
    final Map<UUID, Integer> seats = new LinkedHashMap<>();
    final Map<UUID, Contact> hits = new HashMap<>();
    final Map<UUID, Long> nudged = new HashMap<>();
    final Map<Location, BlockData> glass = new LinkedHashMap<>();
    WorldBorder border;
    BukkitTask matchTask;
    final List<org.bukkit.entity.ArmorStand> labels = new ArrayList<>();

    public BossBar bossBar;
    public int startCount;
    public final Map<UUID, Integer> matchKills = new HashMap<>();
    int teamSize = 1;
    String source;
    final Map<UUID, Integer> sides = new LinkedHashMap<>();
    final Map<UUID, String> roster = new LinkedHashMap<>();
    final Map<UUID, Integer> fallenStreak = new HashMap<>();
    final Set<Location> placed = new LinkedHashSet<>();
    final Map<String, BlockData> palette = new HashMap<>();
    int supplyRule; // 0 balanced, 1 arrows, 2 rush

    boolean duo() {
      return teamSize == 2;
    }

    public final List<BlockSnap> snapshot = new ArrayList<>();
    public final List<Location> chests = new ArrayList<>();

    public boolean inRegion(Block b) {
      if (pos1 == null || pos2 == null || b == null) return false;
      int x1 = Math.min(pos1.getBlockX(), pos2.getBlockX());
      int x2 = Math.max(pos1.getBlockX(), pos2.getBlockX());
      int y1 = Math.min(pos1.getBlockY(), pos2.getBlockY());
      int y2 = Math.max(pos1.getBlockY(), pos2.getBlockY());
      int z1 = Math.min(pos1.getBlockZ(), pos2.getBlockZ());
      int z2 = Math.max(pos1.getBlockZ(), pos2.getBlockZ());
      int x = b.getX(), y = b.getY(), z = b.getZ();
      return x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2;
    }

    public boolean inRegion(Location l) {
      return l != null && inRegion(l.getBlock());
    }

    public boolean has(Player p) {
      return players.contains(p.getUniqueId());
    }

    public double killY() {
      double min = Double.MAX_VALUE;
      for (Location s : spawns) min = Math.min(min, s.getY());
      if (min == Double.MAX_VALUE) min = 130.0;
      return min - 25.0;
    }
  }

  public static class BlockSnap {
    public final int x, y, z;
    public final String data;

    public BlockSnap(int x, int y, int z, String data) {
      this.x = x;
      this.y = y;
      this.z = z;
      this.data = data;
    }
  }

  public static class VoidGenerator extends ChunkGenerator {
    @Override
    @SuppressWarnings("deprecation")
    public ChunkData generateChunkData(
        World world, Random random, int chunkX, int chunkZ, BiomeGrid biome) {
      return createChunkData(world);
    }

    @Override
    public boolean shouldGenerateNoise() {
      return false;
    }

    @Override
    public boolean shouldGenerateSurface() {
      return false;
    }

    @Override
    public boolean shouldGenerateCaves() {
      return false;
    }

    @Override
    public boolean shouldGenerateDecorations() {
      return false;
    }

    @Override
    public boolean shouldGenerateMobs() {
      return false;
    }

    @Override
    public boolean shouldGenerateStructures() {
      return false;
    }

    @Override
    public Location getFixedSpawnLocation(World world, Random random) {
      return new Location(world, 0.5, 130.0, 0.5);
    }
  }

  private final Map<String, Arena> arenas = new LinkedHashMap<>();
  private final AttributeModifier rushSpeed =
      new AttributeModifier(
          UUID.fromString("913981e1-a249-4d92-8c88-f0cfa88b9ace"),
          "mxsw-quick-strikes",
          16,
          AttributeModifier.Operation.ADD_NUMBER);
  private int refillAt, secondAt, shrinkAt, finishAt;

  private record Contact(UUID source, long time) {}

  private final Random random = new Random();

  private File arenaFile;
  private File configFile;
  private YamlConfiguration arenaCfg;

  private Location lobby;
  private int countdownSeconds = 15;
  private int minPlayers = 2;
  private int maxPlayers = 16;
  private String voidWorldName = "sw1";
  private double voidFallDistance = 25.0;

  private Stats stats;
  private File kitsFile;
  private final Map<UUID, String> kits = new HashMap<>();
  private static final String KIT_TITLE = "&8空岛战争  &7/  &8选择职业";
  private static final String TEAM_TITLE = "&8双人空岛  &7/  &8选择队伍";
  private static final int[] TEAM_SLOT = {10, 11, 12, 14, 15, 16};
  private static final String[] TEAM_NAME = {"&c红队", "&9蓝队", "&a绿队", "&e黄队", "&d粉队", "&b青队"};
  private static final Material[] TEAM_WOOL = {
    Material.RED_WOOL,
    Material.BLUE_WOOL,
    Material.LIME_WOOL,
    Material.YELLOW_WOOL,
    Material.PINK_WOOL,
    Material.CYAN_WOOL
  };
  private static final String[] RULES = {"均衡探险", "弓箭对决", "搭桥突袭"};

  private static final String P = "&6&l空岛 &8» &f";
  private static final String UI_KEY = "mxsw";

  @Override
  public void onEnable() {
    getDataFolder().mkdirs();
    configFile = new File(getDataFolder(), "config.yml");
    arenaFile = new File(getDataFolder(), "arenas.yml");
    saveDefaultConfig();
    loadConfig();
    stats = new Stats(new File(getDataFolder(), "stats.yml"));
    loadKits();
    ensureVoidWorld();
    loadArenas();
    getServer().getPluginManager().registerEvents(this, this);
    if (getCommand("skywars") != null) {
      getCommand("skywars").setExecutor(this);
    }
    Bukkit.getScheduler().runTaskTimer(this, this::updateUi, 20L, 10L);
    getLogger().info("萌新空岛战争已加载，竞技场数量: " + arenas.size());
  }

  @Override
  public void onDisable() {
    for (Arena a : arenas.values()) {
      cancelTasks(a);
      if (a.bossBar != null) a.bossBar.removeAll();
      clearSpectators(a);
      clearStage(a);
      for (UUID id : new ArrayList<>(a.players)) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
          resetPlayer(p);
          teleportLobby(p);
        }
      }
      a.players.clear();
    }
  }

  private void ensureVoidWorld() {
    ensureWorld(voidWorldName);
  }

  /** Load the arena world or create an empty one. */
  private void ensureWorld(String name) {
    World w = Bukkit.getWorld(name);
    if (w == null) {
      try {
        WorldCreator wc = new WorldCreator(name);
        wc.keepSpawnLoaded(net.kyori.adventure.util.TriState.FALSE);
        wc.generator(new VoidGenerator());
        wc.generateStructures(false);
        wc.environment(World.Environment.NORMAL);
        w = wc.createWorld();
        if (w != null) {
          w.setSpawnLocation(0, 130, 0);
          w.setKeepSpawnInMemory(false);
          getLogger().info("已创建虚空世界 " + name);
        }
      } catch (Throwable t) {
        getLogger().warning("创建虚空世界失败 " + name + ": " + t.getMessage());
      }
    }
  }

  private void cancelTasks(Arena a) {
    if (a.matchTask != null) {
      a.matchTask.cancel();
      a.matchTask = null;
    }
    if (a.countdownTask != null) {
      try {
        a.countdownTask.cancel();
      } catch (Throwable ignored) {
      }
      a.countdownTask = null;
    }
    if (a.resetTask != null) {
      try {
        a.resetTask.cancel();
      } catch (Throwable ignored) {
      }
      a.resetTask = null;
    }
  }

  private void loadConfig() {
    if (!configFile.exists()) saveResource("config.yml", false);
    YamlConfiguration c = YamlConfiguration.loadConfiguration(configFile);
    countdownSeconds = Math.max(3, c.getInt("countdown-seconds", 15));
    minPlayers = Math.max(1, c.getInt("min-players", 2));
    maxPlayers = Math.max(minPlayers, c.getInt("max-players", 16));
    voidWorldName = c.getString("void-world", "sw1");
    voidFallDistance = Math.max(8, c.getDouble("void-fall-distance", 25.0));
    refillAt = Math.max(5, c.getInt("first-refill", 60));
    secondAt = Math.max(refillAt + 5, c.getInt("second-refill", 120));
    shrinkAt = Math.max(secondAt + 5, c.getInt("border-start", 150));
    finishAt = Math.max(shrinkAt + 15, c.getInt("match-limit", 240));
    lobby = readLoc(c.getConfigurationSection("lobby"));
    if (lobby == null) {
      World w = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
      if (w != null) lobby = new Location(w, 0.5, 101.0, 0.5, 0f, 0f);
    }
  }

  private void loadArenas() {
    arenas.clear();
    arenaCfg = new YamlConfiguration();
    if (arenaFile.exists()) {
      try {
        arenaCfg = YamlConfiguration.loadConfiguration(arenaFile);
      } catch (Throwable t) {
        getLogger().warning("读取 arenas.yml 失败: " + t.getMessage());
      }
    }
    for (String id : arenaCfg.getKeys(false)) {
      ConfigurationSection s = arenaCfg.getConfigurationSection(id);
      if (s == null) continue;
      Arena a = new Arena();
      a.id = id.toLowerCase();
      a.mapName = s.getString("map-name", id);
      a.worldName = s.getString("world", voidWorldName);
      a.teamSize = s.getInt("team-size", 1) == 2 ? 2 : 1;
      a.source = s.getString("source", "");
      a.supplyRule = Math.max(0, Math.min(2, s.getInt("supply-rule", 0)));
      ensureWorld(a.worldName);
      World w = Bukkit.getWorld(a.worldName);
      if (w == null) {
        getLogger().warning("竞技场 " + id + " 所在世界不存在: " + a.worldName);
        continue;
      }
      if (a.worldName.matches("sw[1-8]")) {
        w.setGameRule(org.bukkit.GameRule.ANNOUNCE_ADVANCEMENTS, false);
        w.setGameRule(org.bukkit.GameRule.DO_WEATHER_CYCLE, false);
        w.setGameRule(org.bukkit.GameRule.DO_MOB_SPAWNING, false);
        w.setGameRule(org.bukkit.GameRule.DO_FIRE_TICK, false);
        w.setGameRule(org.bukkit.GameRule.DO_DAYLIGHT_CYCLE, false);
        w.setGameRule(org.bukkit.GameRule.RANDOM_TICK_SPEED, 0);
        w.setGameRule(org.bukkit.GameRule.DO_PATROL_SPAWNING, false);
        w.setGameRule(org.bukkit.GameRule.DO_TRADER_SPAWNING, false);
        w.setTime(6000);
        w.setStorm(false);
        w.setThundering(false);
      }
      a.pos1 = readLoc(s.getConfigurationSection("pos1"));
      a.pos2 = readLoc(s.getConfigurationSection("pos2"));
      if (a.pos1 != null) a.pos1.setWorld(w);
      if (a.pos2 != null) a.pos2.setWorld(w);
      List<String> sp = s.getStringList("spawns");
      for (String str : sp) {
        Location l = parseLoc(w, str);
        if (l != null) a.spawns.add(l);
      }
      a.enabled = s.getBoolean("enabled", false);
      if (a.pos1 == null
          || a.pos2 == null
          || a.spawns.isEmpty()
          || (a.duo() && a.spawns.size() != 12)) {
        getLogger().warning("竞技场 " + id + " 配置不完整，已跳过加载");
        continue;
      }
      loadSnapshot(a);
      if (a.enabled && !a.snapshot.isEmpty()) {
        restoreArena(a, true);
        a.state = State.WAITING;
      } else {
        a.enabled = false;
        a.state = State.WAITING;
        getLogger().warning("竞技场 " + id + " 未启用或缺少地形快照，暂不可用");
      }
      arenas.put(a.id, a);
    }
  }

  private void saveArenas() {
    arenaCfg = new YamlConfiguration();
    for (Arena a : arenas.values()) {
      String base = a.id;
      arenaCfg.set(base + ".map-name", a.mapName);
      arenaCfg.set(base + ".world", a.worldName);
      arenaCfg.set(base + ".enabled", a.enabled);
      arenaCfg.set(base + ".team-size", a.teamSize);
      arenaCfg.set(base + ".source", a.source);
      arenaCfg.set(base + ".supply-rule", a.supplyRule);
      writeLoc(arenaCfg, base + ".pos1", a.pos1);
      writeLoc(arenaCfg, base + ".pos2", a.pos2);
      List<String> sp = new ArrayList<>();
      for (Location l : a.spawns) sp.add(serializeLoc(l));
      arenaCfg.set(base + ".spawns", sp);
    }
    try {
      arenaCfg.save(arenaFile);
    } catch (Throwable t) {
      getLogger().warning("保存 arenas.yml 失败: " + t.getMessage());
    }
  }

  private Location readLoc(ConfigurationSection s) {
    if (s == null) return null;
    World w = Bukkit.getWorld(s.getString("world", "world"));
    if (w == null) return null;
    return new Location(
        w,
        s.getDouble("x"),
        s.getDouble("y"),
        s.getDouble("z"),
        (float) s.getDouble("yaw", 0),
        (float) s.getDouble("pitch", 0));
  }

  private void writeLoc(YamlConfiguration cfg, String path, Location loc) {
    if (loc == null) return;
    cfg.set(path + ".world", loc.getWorld() != null ? loc.getWorld().getName() : "world");
    cfg.set(path + ".x", loc.getX());
    cfg.set(path + ".y", loc.getY());
    cfg.set(path + ".z", loc.getZ());
    cfg.set(path + ".yaw", (double) loc.getYaw());
    cfg.set(path + ".pitch", (double) loc.getPitch());
  }

  private String serializeLoc(Location l) {
    return l.getWorld().getName()
        + ","
        + l.getX()
        + ","
        + l.getY()
        + ","
        + l.getZ()
        + ","
        + l.getYaw()
        + ","
        + l.getPitch();
  }

  private Location parseLoc(World w, String s) {
    try {
      String[] p = s.split(",");
      if (p.length < 4) return null;
      double x = Double.parseDouble(p[1]),
          y = Double.parseDouble(p[2]),
          z = Double.parseDouble(p[3]);
      float yaw = p.length > 4 ? Float.parseFloat(p[4]) : 0f;
      float pitch = p.length > 5 ? Float.parseFloat(p[5]) : 0f;
      return new Location(w, x, y, z, yaw, pitch);
    } catch (Throwable t) {
      return null;
    }
  }

  // Arena snapshots
  private File snapshotFile(String id) {
    File dir = new File(getDataFolder(), "arenas");
    if (!dir.exists()) dir.mkdirs();
    return new File(dir, id + ".blocks");
  }

  private void loadSnapshot(Arena a) {
    a.snapshot.clear();
    a.chests.clear();
    File f = snapshotFile(a.id);
    if (!f.exists()) return;
    try (BufferedReader r =
        new BufferedReader(
            new InputStreamReader(Files.newInputStream(f.toPath()), StandardCharsets.UTF_8))) {
      String line;
      while ((line = r.readLine()) != null) {
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#")) continue;
        String[] p = line.split("\\s+", 4);
        if (p.length < 4) continue;
        BlockSnap b =
            new BlockSnap(
                Integer.parseInt(p[0]),
                Integer.parseInt(p[1]),
                Integer.parseInt(p[2]),
                p[3].intern());
        a.snapshot.add(b);
        if (b.data.matches("(?:minecraft:)?chest(?:\\[.*\\])?")) {
          a.chests.add(new Location(Bukkit.getWorld(a.worldName), b.x, b.y, b.z));
        }
      }
    } catch (Throwable t) {
      a.snapshot.clear();
      a.chests.clear();
      getLogger().warning("读取场景快照失败 " + a.id + ": " + t.getMessage());
    }
  }

  private void saveSnapshot(Arena a) {
    a.snapshot.clear();
    a.chests.clear();
    World w = a.pos1.getWorld();
    int x1 = Math.min(a.pos1.getBlockX(), a.pos2.getBlockX());
    int x2 = Math.max(a.pos1.getBlockX(), a.pos2.getBlockX());
    int y1 = Math.min(a.pos1.getBlockY(), a.pos2.getBlockY());
    int y2 = Math.max(a.pos1.getBlockY(), a.pos2.getBlockY());
    int z1 = Math.min(a.pos1.getBlockZ(), a.pos2.getBlockZ());
    int z2 = Math.max(a.pos1.getBlockZ(), a.pos2.getBlockZ());
    long volume = (long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1);
    if (volume > 600000) {
      throw new IllegalArgumentException("选区过大(" + volume + " 方块)，请控制在 60 万以内");
    }
    for (int x = x1; x <= x2; x++) {
      for (int y = y1; y <= y2; y++) {
        for (int z = z1; z <= z2; z++) {
          Block b = w.getBlockAt(x, y, z);
          if (b.getType().isAir()) continue;
          String data = b.getBlockData().getAsString();
          BlockSnap snap = new BlockSnap(x, y, z, data);
          a.snapshot.add(snap);
          if (b.getType() == Material.CHEST) a.chests.add(new Location(w, x, y, z));
        }
      }
    }
    try (BufferedWriter bw =
        new BufferedWriter(
            new OutputStreamWriter(
                Files.newOutputStream(snapshotFile(a.id).toPath()), StandardCharsets.UTF_8))) {
      bw.write("# 萌新空岛战争场景快照\n");
      for (BlockSnap b : a.snapshot) {
        bw.write(b.x + " " + b.y + " " + b.z + " " + b.data + "\n");
      }
    } catch (Throwable t) {
      getLogger().warning("保存场景快照失败 " + a.id + ": " + t.getMessage());
    }
  }

  private File dirty(Arena a) {
    return new File(getDataFolder(), "arenas/" + a.id + ".dirty");
  }

  private void restoreArena(Arena a) {
    restoreArena(a, false);
  }

  private void restoreArena(Arena a, boolean startup) {
    World w = Bukkit.getWorld(a.worldName);
    if (w == null || a.snapshot.isEmpty()) return;
    // Only a crash or an interrupted game requires scanning an entire imported world.
    // Normal resets remove player placements and replay the non-air palette.
    if (startup && (dirty(a).exists() || a.source.isBlank())) {
      int x1 = Math.min(a.pos1.getBlockX(), a.pos2.getBlockX()),
          x2 = Math.max(a.pos1.getBlockX(), a.pos2.getBlockX());
      int y1 = Math.min(a.pos1.getBlockY(), a.pos2.getBlockY()),
          y2 = Math.max(a.pos1.getBlockY(), a.pos2.getBlockY());
      int z1 = Math.min(a.pos1.getBlockZ(), a.pos2.getBlockZ()),
          z2 = Math.max(a.pos1.getBlockZ(), a.pos2.getBlockZ());
      for (int cx = x1 >> 4; cx <= x2 >> 4; cx++)
        for (int cz = z1 >> 4; cz <= z2 >> 4; cz++) {
          if (!w.isChunkGenerated(cx, cz)) continue;
          var chunk = w.getChunkAt(cx, cz);
          var base = chunk.getChunkSnapshot(false, false, false);
          for (int x = Math.max(cx * 16, x1); x <= Math.min(cx * 16 + 15, x2); x++)
            for (int z = Math.max(cz * 16, z1); z <= Math.min(cz * 16 + 15, z2); z++)
              for (int y = y1; y <= y2; y++)
                if (!base.getBlockType(x & 15, y, z & 15).isAir())
                  w.getBlockAt(x, y, z).setType(Material.AIR, false);
        }
    }
    for (Location loc : a.placed) loc.getBlock().setType(Material.AIR, false);
    a.placed.clear();
    // Resolve every state once. Do not silently discard unknown blocks.
    for (BlockSnap b : a.snapshot) {
      BlockData data =
          a.palette.computeIfAbsent(
              b.data,
              key -> {
                try {
                  return Bukkit.createBlockData(key);
                } catch (IllegalArgumentException invalid) {
                  Material m = Material.matchMaterial(key.split("\\[", 2)[0]);
                  getLogger().warning("空岛 " + a.id + " 方块属性无效 " + key + "，已使用默认方块");
                  return m == null || !m.isBlock()
                      ? Material.STONE.createBlockData()
                      : m.createBlockData();
                }
              });
      Block block = w.getBlockAt(b.x, b.y, b.z);
      if (!block.getBlockData().equals(data)) block.setBlockData(data, false);
    }
    for (BlockSnap b : a.snapshot) {
      Material type = a.palette.get(b.data).getMaterial();
      if (type == Material.CHEST || type == Material.FURNACE || type == Material.BARREL) {
        var state = w.getBlockAt(b.x, b.y, b.z).getState();
        if (state instanceof org.bukkit.block.Furnace furnace) {
          furnace.setBurnTime((short) 0);
          furnace.setCookTime((short) 0);
          furnace.update(true, false);
        }
        if (state instanceof org.bukkit.block.Container container) container.getInventory().clear();
      }
    }
    try {
      Files.deleteIfExists(dirty(a).toPath());
    } catch (java.io.IOException ex) {
      getLogger().warning("重置标记保留 " + a.id + " " + ex.getMessage());
    }
    getLogger()
        .info(
            "恢复空岛 "
                + a.id
                + " "
                + a.snapshot.size()
                + " 方块，"
                + a.chests.size()
                + " 箱，"
                + a.spawns.size()
                + " 出生点");
  }

  public String lobbyStatus(String id) {
    Arena a = arenas.get(id);
    return a == null || !a.enabled
        ? ""
        : a.state.name() + "|" + a.players.size() + "|" + Math.min(maxPlayers, a.spawns.size());
  }

  private static boolean preparing(Arena a) {
    return a != null && (a.state == State.STARTING || a.state == State.WAITING);
  }

  private static boolean allies(Arena a, UUID p, UUID other) {
    return a.duo() && a.sides.containsKey(p) && a.sides.get(p).equals(a.sides.get(other));
  }

  private static int countTeam(Arena a, int side) {
    int n = 0;
    for (UUID id : a.players) if (a.sides.getOrDefault(id, -1) == side) n++;
    return n;
  }

  private static int teamCount(Arena a) {
    return (int)
        a.players.stream().map(a.sides::get).filter(java.util.Objects::nonNull).distinct().count();
  }

  // Duos use adjacent seats defined by the importer's minimum-distance pairing.
  // Place the first two opponents apart, then fill both teams before opening the next pair.
  static int freeSeat(Arena a, int side) {
    if (side >= 0) {
      for (int i = side * a.teamSize; i < (side + 1) * a.teamSize; i++)
        if (i < a.spawns.size() && !a.seats.containsValue(i)) return i;
      return -1;
    }
    if (a.duo() && teamCount(a) >= 2) {
      for (int i = 0; i < 6; i++) if (countTeam(a, i) == 1) return freeSeat(a, i);
    }
    int choice = -1;
    double best = -1;
    for (int i = 0; i < a.spawns.size(); i++) {
      if (a.seats.containsValue(i)) continue;
      if (a.duo() && countTeam(a, i / 2) > 0) continue;
      double nearest = Double.POSITIVE_INFINITY;
      for (int other : a.seats.values())
        nearest = Math.min(nearest, a.spawns.get(i).distanceSquared(a.spawns.get(other)));
      if (nearest > best) {
        choice = i;
        best = nearest;
      }
    }
    return choice;
  }

  private void unstage(Arena a, UUID id) {
    Integer choice = a.seats.remove(id);
    if (choice == null) return;
    a.sides.remove(id);
    Location base = a.spawns.get(choice).getBlock().getLocation().add(0, 3, 0);
    for (int dx = -1; dx <= 1; dx++)
      for (int dz = -1; dz <= 1; dz++)
        for (int h = 0; h <= 3; h++) {
          Location loc = base.clone().add(dx, h, dz);
          BlockData data = a.glass.remove(loc);
          if (data != null) loc.getBlock().setBlockData(data, false);
        }
  }

  private void stage(Arena a, Player p, int choice) {
    if (choice < 0 || choice >= a.spawns.size())
      throw new IllegalArgumentException("无可用出生点 " + a.id);
    int side = choice / a.teamSize;
    a.seats.put(p.getUniqueId(), choice);
    a.sides.put(p.getUniqueId(), side);
    Location base = a.spawns.get(choice).getBlock().getLocation().add(0, 3, 0);
    Material[] colours = {
      Material.RED_STAINED_GLASS,
      Material.BLUE_STAINED_GLASS,
      Material.LIME_STAINED_GLASS,
      Material.YELLOW_STAINED_GLASS,
      Material.PINK_STAINED_GLASS,
      Material.CYAN_STAINED_GLASS
    };
    for (int dx = -1; dx <= 1; dx++)
      for (int dz = -1; dz <= 1; dz++)
        for (int h = 0; h <= 3; h++) {
          Block block = base.clone().add(dx, h, dz).getBlock();
          a.glass.putIfAbsent(block.getLocation(), block.getBlockData());
          block.setType(
              (dx == 0 && dz == 0 && (h == 1 || h == 2))
                  ? Material.AIR
                  : (h == 0 || h == 3 || dx * dz != 0)
                      ? colours[side % colours.length]
                      : Material.GLASS,
              false);
        }
    Location seat = a.spawns.get(choice).clone().add(0, 4, 0);
    seat.setPitch(18);
    p.teleport(seat);
    p.setGameMode(GameMode.ADVENTURE);
    p.getInventory().setItem(0, named(Material.NETHER_STAR, "&e&l选择职业 &7· 右键"));
    p.getInventory().setHeldItemSlot(0);
    if (a.duo()) {
      p.getInventory().setItem(4, named(TEAM_WOOL[side], TEAM_NAME[side] + " &f· 右键选择队伍"));
      msg(p, P + "你在 " + TEAM_NAME[side] + " &f· 右键羊毛或 &e/sw team &f换队");
    }
    for (Player viewer : viewers(a)) {
      if (viewer.getOpenInventory().getTitle().equals(color(TEAM_TITLE)))
        fillTeams(a, viewer, viewer.getOpenInventory().getTopInventory());
    }
  }

  private void fillTeams(Arena a, Player viewer, Inventory inv) {
    inv.setItem(4, named(Material.NAME_TAG, "&b" + a.mapName + " &8· &f双人战 &7/ &e每队两人"));
    for (int i = 0; i < 6; i++) {
      int count = countTeam(a, i);
      boolean current = a.sides.getOrDefault(viewer.getUniqueId(), -1) == i;
      var item =
          named(
              TEAM_WOOL[i], TEAM_NAME[i] + " &8· &f" + count + " &7/ 2" + (current ? "  &a✔" : ""));
      var meta = item.getItemMeta();
      List<String> lore = new ArrayList<>();
      for (UUID id : a.players)
        if (a.sides.getOrDefault(id, -1) == i) {
          var p = Bukkit.getPlayer(id);
          if (p != null) lore.add(color("&f" + p.getName()));
        }
      lore.add(color(current ? "&a当前队伍" : count >= 2 ? "&c已满" : "&e点击加入"));
      meta.setLore(lore);
      item.setItemMeta(meta);
      inv.setItem(TEAM_SLOT[i], item);
    }
    inv.setItem(22, named(Material.NETHER_STAR, "&e选择职业"));
    inv.setItem(26, named(Material.ARROW, "&f关闭"));
  }

  private void openTeams(Arena a, Player p) {
    if (!preparing(a) || !a.has(p) || !a.duo()) {
      msg(p, P + "&7请在双人模式开局前选队。");
      return;
    }
    Inventory inv = Bukkit.createInventory(null, 27, color(TEAM_TITLE));
    fillTeams(a, p, inv);
    p.openInventory(inv);
  }

  private void chooseTeam(Arena a, Player p, int side) {
    if (!preparing(a) || !a.duo() || !a.has(p)) return;
    if (a.sides.getOrDefault(p.getUniqueId(), -1) == side) {
      msg(p, P + "&a你已在" + TEAM_NAME[side]);
      return;
    }
    int choice = freeSeat(a, side);
    if (choice < 0) {
      msg(p, P + "&c这支队伍已满。");
      return;
    }
    p.closeInventory();
    unstage(a, p.getUniqueId());
    stage(a, p, choice);
    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 1, 1.3f);
    broadcast(a, P + "&f" + p.getName() + " 加入了 " + TEAM_NAME[side]);
    if (a.players.size() > 1 && teamCount(a) == 1) broadcast(a, P + "&e尚无对手，若倒计时结束仍只有一队，将自动分成两队。");
  }

  private void release(Arena a) {
    a.glass.forEach((l, d) -> l.getBlock().setBlockData(d, false));
    a.glass.clear();
    a.seats.clear();
  }

  private void clearStage(Arena a) {
    release(a);
    a.sides.clear();
    a.roster.clear();
    a.fallenStreak.clear();
    a.hits.clear();
    a.nudged.clear();
    a.labels.forEach(org.bukkit.entity.Entity::remove);
    a.labels.clear();
    a.border = null;
  }

  private ItemStack named(Material type, String name) {
    ItemStack item = new ItemStack(type);
    ItemMeta meta = item.getItemMeta();
    meta.setDisplayName(color(name));
    item.setItemMeta(meta);
    return item;
  }

  private String clock(int seconds) {
    return (seconds / 60) + ":" + (seconds % 60 < 10 ? "0" : "") + (seconds % 60);
  }

  private int nextEvent(Arena a) {
    return a.elapsed < refillAt
        ? refillAt
        : a.elapsed < secondAt ? secondAt : a.elapsed < shrinkAt ? shrinkAt : finishAt;
  }

  private String eventLabel(Arena a) {
    return a.elapsed < refillAt
        ? "全岛补给"
        : a.elapsed < secondAt ? "最终补给" : a.elapsed < shrinkAt ? "边界收缩" : "决胜倒计时";
  }

  private boolean centerLoot(Arena a, Location at) {
    double cx = (a.pos1.getBlockX() + a.pos2.getBlockX() + 1) / 2.0;
    double cz = (a.pos1.getBlockZ() + a.pos2.getBlockZ() + 1) / 2.0;
    double inner = Double.MAX_VALUE;
    for (Location l : a.spawns) inner = Math.min(inner, Math.hypot(l.getX() - cx, l.getZ() - cz));
    return Math.hypot(at.getX() + .5 - cx, at.getZ() + .5 - cz) < inner * .45;
  }

  private void labelChest(Arena a, Location at) {
    var marker =
        at.getWorld().spawn(at.clone().add(.5, 1.09, .5), org.bukkit.entity.ArmorStand.class);
    marker.setVisible(false);
    marker.setGravity(false);
    marker.setMarker(true);
    marker.setInvulnerable(true);
    marker.setPersistent(false);
    marker.setCustomNameVisible(true);
    marker.setCustomName(color("&6✦ &e中岛宝箱"));
    a.labels.add(marker);
  }

  private static final Material[] iron = {
    Material.IRON_HELMET, Material.IRON_CHESTPLATE, Material.IRON_LEGGINGS, Material.IRON_BOOTS
  };
  private static final Material[] diamond = {
    Material.DIAMOND_HELMET,
    Material.DIAMOND_CHESTPLATE,
    Material.DIAMOND_LEGGINGS,
    Material.DIAMOND_BOOTS
  };

  // Identical roll tables on every island. A player can always bridge with any chest.
  private List<ItemStack> loot(int rule, int wave) {
    var out = new ArrayList<ItemStack>();
    out.add(new ItemStack(Material.OAK_PLANKS, 24 + 8 * random.nextInt(3)));
    out.add(
        new ItemStack(
            random.nextBoolean() ? Material.COOKED_BEEF : Material.BREAD, 3 + random.nextInt(4)));
    int start = random.nextInt(4);
    for (int i = 0; i < 2; i++) {
      Material m = (random.nextInt(100) < 10 + wave * 31 ? diamond : iron)[(start + i) % 4];
      out.add(
          random.nextInt(100) < 12 + wave * 26
              ? enchanted(m, Enchantment.PROTECTION_ENVIRONMENTAL, wave == 2 ? 2 : 1)
              : new ItemStack(m));
    }
    if (random.nextInt(100) < (rule == 1 ? 52 : 24) + wave * 8) {
      out.add(
          wave == 0
              ? new ItemStack(Material.BOW)
              : enchanted(Material.BOW, Enchantment.ARROW_DAMAGE, wave));
      out.add(new ItemStack(Material.ARROW, 6 + random.nextInt(5) + 2 * wave));
    } else {
      Material m =
          random.nextInt(100) < 10 + wave * 29 ? Material.DIAMOND_SWORD : Material.IRON_SWORD;
      out.add(
          random.nextInt(100) < 15 + wave * 23
              ? enchanted(m, Enchantment.DAMAGE_ALL, wave == 2 ? 2 : 1)
              : new ItemStack(m));
    }
    out.add(
        new ItemStack(
            random.nextBoolean() ? Material.SNOWBALL : Material.EGG, 4 + random.nextInt(6)));
    switch (random.nextInt(5)) {
      case 0 -> out.add(new ItemStack(Material.COBWEB, 2));
      case 1 -> out.add(new ItemStack(Material.FISHING_ROD));
      case 2 -> out.add(new ItemStack(Material.GOLDEN_APPLE, 1 + wave));
      case 3 -> out.add(enchanted(Material.IRON_PICKAXE, Enchantment.DIG_SPEED, 1 + wave));
      case 4 -> out.add(new ItemStack(Material.STONE, 24 + 8 * wave));
    }
    if (wave > 0 || random.nextInt(100) < (rule == 2 ? 22 : 8)) {
      if (wave == 2 || random.nextInt(100) < (rule == 2 ? 64 : 38))
        out.add(new ItemStack(Material.ENDER_PEARL, wave == 2 ? 2 : 1));
      else out.add(new ItemStack(Material.GOLDEN_APPLE, 1));
    }
    return out;
  }

  private void fillChests(Arena a, int wave) {
    for (Location at : a.chests) {
      if (!(at.getBlock().getState() instanceof Chest chest)) continue;
      if (wave == 0 && centerLoot(a, at)) labelChest(a, at);
      Inventory inv = chest.getBlockInventory();
      inv.clear();
      List<Integer> slots = new ArrayList<>();
      for (int i = 0; i < inv.getSize(); i++) slots.add(i);
      Collections.shuffle(slots, random);
      var stock = loot(a.supplyRule, wave);
      for (int i = 0; i < stock.size(); i++) inv.setItem(slots.get(i), stock.get(i));
    }
  }

  private void launchClock(Arena a) {
    a.elapsed = 0;
    a.border = Bukkit.createWorldBorder();
    double cx = (a.pos1.getBlockX() + a.pos2.getBlockX() + 1) / 2.0;
    double cz = (a.pos1.getBlockZ() + a.pos2.getBlockZ() + 1) / 2.0;
    a.border.setCenter(cx, cz);
    a.border.setSize(
        1
            + Math.max(
                Math.abs(a.pos1.getBlockX() - a.pos2.getBlockX()),
                Math.abs(a.pos1.getBlockZ() - a.pos2.getBlockZ())));
    a.border.setWarningDistance(3);
    a.border.setWarningTime(4);
    a.matchTask =
        Bukkit.getScheduler()
            .runTaskTimer(
                this,
                () -> {
                  if (a.state != State.RUNNING) return;
                  a.elapsed++;
                  if (a.elapsed == refillAt || a.elapsed == secondAt) {
                    fillChests(a, a.elapsed == refillAt ? 1 : 2);
                    broadcast(
                        a,
                        P
                            + "&e"
                            + (a.elapsed == refillAt ? "全岛补给" : "最终补给")
                            + "已到达！&f "
                            + (a.elapsed == refillAt ? "新增附魔装备与远程装备。" : "高阶护甲与珍珠已加入补给。"));
                    for (Player p : viewers(a)) {
                      p.playSound(p.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 1, .9f);
                      p.sendTitle(" ", color("&6✦ &e箱子已补给 &6✦"), 3, 32, 8);
                    }
                  }
                  if (a.elapsed == shrinkAt) {
                    a.border.setSize(9, Math.max(10, finishAt - shrinkAt - 10));
                    broadcast(a, P + "&c边界正在收缩，立即前往中岛！");
                    for (Player p : viewers(a))
                      p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, .32f, 1.6f);
                  }
                  if (a.elapsed >= shrinkAt) {
                    for (UUID id : new ArrayList<>(a.players)) {
                      if (a.state != State.RUNNING) return;
                      Player p = Bukkit.getPlayer(id);
                      if (p == null) continue;
                      Location l = p.getLocation();
                      double outside =
                          Math.max(Math.abs(l.getX() - cx), Math.abs(l.getZ() - cz))
                              - a.border.getSize() / 2;
                      if (outside > 0) {
                        p.sendActionBar(color("&c越界！ &f请立即返回中心"));
                        p.damage(Math.min(14, 3 + outside));
                      }
                    }
                  }
                  if (a.state == State.RUNNING && a.elapsed >= finishAt) {
                    // Only living teams compete. Include kills of a fallen teammate still
                    // spectating.
                    Map<Integer, Integer> kills = new HashMap<>();
                    Map<Integer, Double> health = new HashMap<>();
                    for (UUID id : a.players) {
                      Player p = Bukkit.getPlayer(id);
                      if (p == null) continue;
                      health.merge(a.sides.get(id), p.getHealth(), Double::sum);
                    }
                    for (UUID id : a.roster.keySet())
                      kills.merge(a.sides.get(id), a.matchKills.getOrDefault(id, 0), Integer::sum);
                    int best = -1;
                    double hp = -1;
                    Integer top = null;
                    for (int side : health.keySet()) {
                      int k = kills.getOrDefault(side, 0);
                      double left = health.get(side);
                      if (k > best || (k == best && left > hp)) {
                        top = side;
                        best = k;
                        hp = left;
                      } else if (k == best && left == hp) top = null;
                    }
                    broadcast(a, P + "&e时间到，按" + (a.duo() ? "全队" : "个人") + "击杀数、剩余生命依次结算。");
                    if (top == null) {
                      broadcast(a, P + "&f本局平局。");
                      a.state = State.ENDING;
                      scheduleReset(a, 100L);
                    } else {
                      for (UUID id : new ArrayList<>(a.players))
                        if (!top.equals(a.sides.get(id))) {
                          Player p = Bukkit.getPlayer(id);
                          if (p != null) {
                            stats.resetStreak(id, p.getName());
                            resetPlayer(p);
                            teleportLobby(p);
                          }
                          a.players.remove(id);
                        }
                      checkWin(a);
                    }
                  }
                },
                20L,
                20L);
  }

  private List<Player> viewers(Arena a) {
    List<Player> online = new ArrayList<>();
    for (UUID id : a.players) {
      Player p = Bukkit.getPlayer(id);
      if (p != null) online.add(p);
    }
    for (UUID id : a.spectators) {
      Player p = Bukkit.getPlayer(id);
      if (p != null) online.add(p);
    }
    return online;
  }

  // Joining and leaving
  public String voiceSide(Player p) {
    Arena a = byPlayer(p);
    if (a == null) {
      a = spectateArena(p);
      return a == null ? "" : "sw/" + a.id + "/spec\t空岛战争 · 观战";
    }
    Integer side = a.sides.get(p.getUniqueId());
    if (!a.duo() || side == null) return "-\t空岛战争 · 单人或待分队";
    return "sw/" + a.id + "/" + side + "\t空岛战争 · " + GameUi.strip(TEAM_NAME[side]);
  }

  public Arena byPlayer(Player p) {
    for (Arena a : arenas.values()) {
      if (a.players.contains(p.getUniqueId())) return a;
    }
    return null;
  }

  private Arena arenaAt(Block b) {
    for (Arena a : arenas.values()) {
      if (a.pos1 != null
          && a.pos1.getWorld() != null
          && a.pos1.getWorld().equals(b.getWorld())
          && a.inRegion(b)) return a;
    }
    return null;
  }

  private void resetPlayer(Player p) {
    if (p.getAttribute(Attribute.GENERIC_ATTACK_SPEED) != null)
      p.getAttribute(Attribute.GENERIC_ATTACK_SPEED).removeModifier(rushSpeed);
    if (p.getWorldBorder() != null) p.setWorldBorder(null);
    p.setGameMode(GameMode.SURVIVAL);
    p.getInventory().setHeldItemSlot(0);
    p.getInventory().clear();
    p.getInventory().setArmorContents(null);
    p.setHealth(20.0);
    p.setFoodLevel(20);
    p.setSaturation(5f);
    p.setFireTicks(0);
    p.setFallDistance(0);
    p.setExp(0f);
    p.setLevel(0);
    p.setAllowFlight(false);
    p.setFlying(false);
    p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
  }

  private void giveKit(Player p) {
    String kit = kitOf(p);
    var inv = p.getInventory();
    inv.setItem(0, new ItemStack(Material.STONE_SWORD));
    inv.setItem(1, new ItemStack(Material.OAK_PLANKS, 16));
    inv.setItem(8, new ItemStack(Material.COOKED_BEEF, 4));
    if ("archer".equals(kit)) {
      inv.setItem(2, enchanted(Material.BOW, Enchantment.ARROW_DAMAGE, 1));
      inv.setItem(3, new ItemStack(Material.ARROW, 12));
    } else if ("builder".equals(kit)) {
      inv.setItem(1, new ItemStack(Material.OAK_PLANKS, 64));
      inv.setItem(2, enchanted(Material.IRON_PICKAXE, Enchantment.DIG_SPEED, 2));
      p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 20 * 18, 0));
    } else if ("trapper".equals(kit)) {
      inv.setItem(2, new ItemStack(Material.FISHING_ROD));
      inv.setItem(3, new ItemStack(Material.COBWEB, 3));
      inv.setItem(4, new ItemStack(Material.SNOWBALL, 8));
    } else {
      inv.setItem(0, enchanted(Material.IRON_SWORD, Enchantment.DAMAGE_ALL, 1));
      inv.setItem(2, new ItemStack(Material.GOLDEN_APPLE, 1));
    }
    giveLeaveItem(p, 7);
  }

  private ItemStack enchanted(Material m, Enchantment ench, int level) {
    ItemStack item = new ItemStack(m);
    ItemMeta meta = item.getItemMeta();
    if (meta != null) {
      meta.addEnchant(ench, level, true);
      item.setItemMeta(meta);
    }
    return item;
  }

  // Kit selection
  private void loadKits() {
    kits.clear();
    kitsFile = new File(getDataFolder(), "kits.yml");
    if (!kitsFile.exists()) return;
    try {
      YamlConfiguration c = YamlConfiguration.loadConfiguration(kitsFile);
      for (String k : c.getKeys(false)) {
        try {
          String v = c.getString(k, "warrior");
          if (v != null
              && (v.equals("warrior")
                  || v.equals("archer")
                  || v.equals("builder")
                  || v.equals("trapper"))) {
            kits.put(UUID.fromString(k), v);
          }
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }
  }

  private void saveKits() {
    try {
      YamlConfiguration c = new YamlConfiguration();
      for (Map.Entry<UUID, String> en : kits.entrySet())
        c.set(en.getKey().toString(), en.getValue());
      c.save(kitsFile);
    } catch (Throwable ignored) {
    }
  }

  private String kitOf(Player p) {
    return kits.getOrDefault(p.getUniqueId(), "warrior");
  }

  private String kitLabel(String kit) {
    if ("archer".equals(kit)) return "&b弓箭手";
    if ("builder".equals(kit)) return "&a建筑师";
    if ("trapper".equals(kit)) return "&6陷阱师";
    return "&c战士";
  }

  private void openKitGui(Player p) {
    Inventory inv = Bukkit.createInventory(null, 27, color(KIT_TITLE));
    for (int j : new int[] {0, 1, 7, 8, 18, 19, 25, 26})
      inv.setItem(j, named(Material.CYAN_STAINED_GLASS_PANE, " "));
    Arena game = byPlayer(p);
    inv.setItem(
        4,
        named(
            Material.NETHER_STAR,
            game == null
                ? "&e空岛战争  &8·  &f默认职业"
                : "&e"
                    + game.mapName
                    + "  &8·  &f"
                    + (game.duo() ? "双人" : "单人")
                    + " &7/ "
                    + RULES[game.supplyRule]));
    if (game != null && game.duo()) {
      int side = game.sides.get(p.getUniqueId());
      inv.setItem(24, named(TEAM_WOOL[side], TEAM_NAME[side] + " &8· &e点击选择队伍"));
    }
    inv.setItem(
        10,
        kitItem(
            Material.IRON_SWORD,
            "&c&l战士",
            new String[] {"&7锋利 I 铁剑  &8·  &f金苹果 ×1", "&7近身突袭，正面压制"},
            "warrior",
            kitOf(p)));
    inv.setItem(
        12,
        kitItem(
            Material.BOW,
            "&b&l弓箭手",
            new String[] {"&7力量 I 弓  &8·  &f箭 ×12", "&7封锁桥面，远程压制"},
            "archer",
            kitOf(p)));
    inv.setItem(
        14,
        kitItem(
            Material.OAK_PLANKS,
            "&a&l建筑师",
            new String[] {"&7效率 II 铁镐  &8·  &f木板 ×64", "&7开局获得 18 秒速度 I"},
            "builder",
            kitOf(p)));
    inv.setItem(
        16,
        kitItem(
            Material.FISHING_ROD,
            "&6&l陷阱师",
            new String[] {"&7钓鱼竿  &8·  &f蛛网 ×3  雪球 ×8", "&7封路，击落搭桥的对手"},
            "trapper",
            kitOf(p)));
    inv.setItem(22, named(Material.ARROW, "&f关闭  &8·  &7保留当前职业"));
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (!p.isOnline()) return;
              Arena current = byPlayer(p);
              if (current == game && (current == null || preparing(current))) p.openInventory(inv);
            },
            2L);
  }

  private ItemStack kitItem(
      Material material, String name, String[] desc, String id, String current) {
    ItemStack item = new ItemStack(material);
    ItemMeta meta = item.getItemMeta();
    if (meta != null) {
      meta.setDisplayName(color(name));
      List<String> lore = new ArrayList<>();
      for (String d : desc) lore.add(color(d));
      lore.add(
          color(
              "&8"
                  + (id.equals("warrior")
                      ? "另配 16 木板和 4 牛排"
                      : id.equals("builder") ? "另配石剑和 4 牛排" : "另配石剑、16 木板和 4 牛排")));
      lore.add("");
      lore.add(id.equals(current) ? color("&a✔ 当前选择") : color("&e点击选择该套装"));
      meta.setLore(lore);
      item.setItemMeta(meta);
    }
    return item;
  }

  private void giveLeaveItem(Player p, int slot) {
    ItemStack item = new ItemStack(Material.BARRIER);
    ItemMeta meta = item.getItemMeta();
    if (meta != null) {
      meta.setDisplayName(GameUi.color("&c✖ 退出游戏 &7(右键)"));
      meta.setLore(java.util.Collections.singletonList(GameUi.color("&7点击返回大厅")));
      item.setItemMeta(meta);
    }
    p.getInventory().setItem(slot, item);
  }

  private void teleportLobby(Player p) {
    Location l = lobby;
    if (l == null || l.getWorld() == null) return;
    clearTags(p);
    GameUi.clearSidebar(p, UI_KEY);
    p.teleport(l);
  }

  // Spectators
  private Arena spectateArena(Player p) {
    for (Arena a : arenas.values()) if (a.spectators.contains(p.getUniqueId())) return a;
    return null;
  }

  private void spectate(Player p, Arena a) {
    if (!GameUi.available(p)) return;
    if (byPlayer(p) != null) {
      msg(p, P + "&e你正在游戏中，无法观战。");
      return;
    }
    if (a.state != State.RUNNING) {
      msg(p, P + "&e该竞技场当前没有进行中的对局。");
      return;
    }
    if (spectateArena(p) != null) {
      msg(p, P + "&e你已经在观战了，输入 &f/sw leave &e退出观战。");
      return;
    }
    a.spectators.add(p.getUniqueId());
    resetPlayer(p);
    p.setGameMode(GameMode.SPECTATOR);
    Location center = a.pos1.clone();
    if (a.pos2 != null) center.add(a.pos2).multiply(0.5);
    center.setY(a.spawns.get(0).getY() + 14);
    center.setPitch(47);
    p.teleport(center);
    giveLeaveItem(p, 8);
    msg(p, P + "&a你正在观战 &c" + ChatColor.stripColor(color(a.mapName)) + "&a，输入 &f/sw leave &a退出。");
  }

  private void leaveSpectate(Player p) {
    Arena a = spectateArena(p);
    if (a == null) return;
    a.spectators.remove(p.getUniqueId());
    if (a.fallenStreak.containsKey(p.getUniqueId())) a.roster.remove(p.getUniqueId());
    if (a.bossBar != null) a.bossBar.removePlayer(p);
    resetPlayer(p);
    teleportLobby(p);
    msg(p, P + "&a你已退出观战。");
  }

  private void clearSpectators(Arena a) {
    for (UUID id : new ArrayList<>(a.spectators)) {
      Player p = Bukkit.getPlayer(id);
      if (p != null) {
        resetPlayer(p);
        teleportLobby(p);
      }
    }
    a.spectators.clear();
  }

  private void clearTags(Player p) {
    var board = p.getScoreboard();
    if (board == Bukkit.getScoreboardManager().getMainScoreboard()) return;
    for (int i = 0; i < 6; i++) {
      var team = board.getTeam("mxsw_duo" + i);
      if (team != null) team.unregister();
    }
  }

  // Update only each viewer’s own board. The lobby and other games own the global teams.
  private void showTags(Arena a, Player viewer) {
    var board = viewer.getScoreboard();
    if (board == Bukkit.getScoreboardManager().getMainScoreboard()) return;
    for (int i = 0; i < 6; i++) {
      Set<String> names = new LinkedHashSet<>();
      for (UUID id : a.players)
        if (a.sides.getOrDefault(id, -1) == i) {
          Player user = Bukkit.getPlayer(id);
          if (user != null) names.add(user.getName());
        }
      String key = "mxsw_duo" + i;
      var team = board.getTeam(key);
      if (names.isEmpty()) {
        if (team != null) team.unregister();
        continue;
      }
      if (team == null) {
        team = board.registerNewTeam(key);
        team.setPrefix(color(TEAM_NAME[i] + " &f"));
        team.setColor(ChatColor.getByChar(TEAM_NAME[i].charAt(1)));
        team.setAllowFriendlyFire(false);
      }
      for (String old : team.getEntries()) if (!names.contains(old)) team.removeEntry(old);
      for (String name : names) if (!team.hasEntry(name)) team.addEntry(name);
    }
  }

  // Sidebar and boss bar
  private void updateUi() {
    for (Arena a : arenas.values()) {
      List<Player> viewers = viewers(a);
      if (viewers.isEmpty()) {
        if (a.bossBar != null) a.bossBar.removeAll();
        continue;
      }
      String headline;
      double progress;
      BarColor hue;
      int cap = Math.min(maxPlayers, a.spawns.size());
      if (a.state == State.RUNNING) {
        int previous =
            a.elapsed < refillAt
                ? 0
                : a.elapsed < secondAt ? refillAt : a.elapsed < shrinkAt ? secondAt : shrinkAt;
        int next = nextEvent(a);
        headline =
            "&e"
                + eventLabel(a)
                + "  &f"
                + clock(Math.max(0, next - a.elapsed))
                + "   &8|   &a"
                + a.players.size()
                + " &f人生存";
        progress = (next - a.elapsed) / (double) (next - previous);
        hue = a.elapsed >= shrinkAt ? BarColor.RED : BarColor.YELLOW;
      } else if (a.state == State.STARTING) {
        headline = "&f玻璃笼将在 &e" + a.countdown + " &f秒后打开";
        progress = a.countdown / (double) countdownSeconds;
        hue = BarColor.YELLOW;
      } else if (a.state == State.WAITING) {
        headline = "&f等待全员准备   &b" + a.players.size() + " &7/ &f" + cap;
        progress = a.players.size() / (double) Math.max(1, cap);
        hue = BarColor.BLUE;
      } else {
        headline = "&6比赛结束  &8·  &f即将返回大厅";
        progress = 1;
        hue = BarColor.GREEN;
      }
      if (a.bossBar == null) a.bossBar = Bukkit.createBossBar(color(headline), hue, BarStyle.SOLID);
      BossBar bar = a.bossBar;
      bar.setTitle(color(headline));
      bar.setColor(hue);
      bar.setProgress(Math.max(0, Math.min(1, progress)));
      for (Player viewer : new ArrayList<>(bar.getPlayers()))
        if (!viewers.contains(viewer)) bar.removePlayer(viewer);
      for (Player p : viewers) {
        UUID id = p.getUniqueId();
        List<String> lines = new ArrayList<>();
        lines.add("&7" + GameUi.strip(a.mapName) + "  &8/  &b" + (a.duo() ? "双人" : "单人"));
        if (a.duo()) {
          int side = a.sides.getOrDefault(id, -1);
          if (side >= 0) {
            lines.add("&f队伍  " + TEAM_NAME[side] + " &7· " + teamCount(a) + " 队存活");
            for (UUID other : a.players)
              if (!id.equals(other) && allies(a, id, other)) {
                Player mate = Bukkit.getPlayer(other);
                if (mate != null)
                  lines.add(
                      "&a" + mate.getName() + "  &c" + (int) Math.ceil(mate.getHealth()) + "❤");
              }
          }
        }
        lines.add("");
        if (a.state == State.RUNNING || a.state == State.ENDING) {
          lines.add("&f存活  &a" + a.players.size() + " &7/ " + a.startCount);
          lines.add(
              a.spectators.contains(id) ? "&b正在观战" : "&f击杀  &c" + a.matchKills.getOrDefault(id, 0));
          lines.add("&f用时  &e" + clock(a.elapsed));
          lines.add("");
          if (a.state == State.RUNNING) {
            lines.add("&6" + eventLabel(a) + "  &e" + clock(Math.max(0, nextEvent(a) - a.elapsed)));
            lines.add(
                a.elapsed >= shrinkAt
                    ? "&f边界宽度  &c" + Math.round(a.border.getSize()) + " 格"
                    : "&7补给  &b" + RULES[a.supplyRule]);
          } else lines.add("&6本局结束");
        } else {
          lines.add("&f人数  &a" + a.players.size() + " &7/ " + cap);
          lines.add(a.state == State.STARTING ? "&f开局  &e" + a.countdown + " 秒" : "&e全员准备后 5 秒开局");
          lines.add("");
          lines.add("&f职业  " + kitLabel(kitOf(p)));
          lines.add("&7右键星星更换职业");
          lines.add(a.duo() ? "&e右键羊毛选择队伍" : "&7搭桥争夺中岛");
          lines.add("&7补给  &b" + RULES[a.supplyRule]);
        }
        lines.add("");
        lines.add("&8/leave  &7返回大厅");
        GameUi.sidebar(p, UI_KEY, "&6&l空岛战争", lines);
        if (a.duo()) showTags(a, p);
        if (!bar.getPlayers().contains(p)) bar.addPlayer(p);
      }
    }
  }

  public void leaveArena(Player p, boolean silent) {
    Arena a = byPlayer(p);
    if (a == null) {
      if (!silent) msg(p, P + "&e你不在空岛战争中。");
      return;
    }
    boolean running = a.state == State.RUNNING;
    a.players.remove(p.getUniqueId());
    if (preparing(a)) unstage(a, p.getUniqueId());
    if (a.bossBar != null) a.bossBar.removePlayer(p);
    if (running) {
      a.roster.remove(p.getUniqueId());
      credit(a, p);
      stats.addDeath(p.getUniqueId(), p.getName());
      stats.resetStreak(p.getUniqueId(), p.getName());
    }
    if (a.players.isEmpty() && preparing(a)) {
      release(a);
      try {
        Files.deleteIfExists(dirty(a).toPath());
      } catch (java.io.IOException ex) {
        getLogger().warning("重置标记保留 " + a.id + " " + ex.getMessage());
      }
    }
    for (Player viewer : viewers(a))
      if (viewer.getOpenInventory().getTitle().equals(color(TEAM_TITLE)))
        fillTeams(a, viewer, viewer.getOpenInventory().getTopInventory());
    p.closeInventory();
    resetPlayer(p);
    teleportLobby(p);
    if (!silent) msg(p, P + "&a你已退出空岛战争。");
    if (running) {
      broadcast(a, P + "&c" + p.getName() + " 退出了游戏。");
      checkWin(a);
    } else if (a.state == State.STARTING && a.players.size() < minPlayers) {
      cancelTasks(a);
      a.state = State.WAITING;
      broadcast(a, P + "&c人数不足，倒计时取消。");
    }
  }

  public boolean combatActive(Player p) {
    Arena a = byPlayer(p);
    return a != null && a.state == State.RUNNING && p.getWorld().getName().equals(a.worldName);
  }

  public boolean occupied(Player p) {
    return byPlayer(p) != null || spectateArena(p) != null;
  }

  public void joinArena(Player p, Arena a) {
    if (!GameUi.available(p)) return;
    if (!p.hasPermission("mxsw.play")) {
      msg(p, P + "&c你没有权限加入。");
      return;
    }
    if (!a.enabled || a.snapshot.isEmpty()) {
      msg(p, P + "&c该竞技场尚未启用。");
      return;
    }
    if (byPlayer(p) != null) {
      msg(p, P + "&e你已经在空岛战争中了，输入 &f/sw leave &e退出。");
      return;
    }
    if (a.state == State.RUNNING || a.state == State.ENDING) {
      msg(p, P + "&e该竞技场正在游戏中，请等待下一局。");
      return;
    }
    if (a.players.size() >= Math.min(maxPlayers, a.spawns.size())) {
      msg(p, P + "&c该竞技场已满员。");
      return;
    }
    int choice = freeSeat(a, -1);
    if (choice < 0) {
      msg(p, P + "&e本场当前没有空位。");
      return;
    }
    if (a.players.isEmpty()) {
      try {
        Files.writeString(dirty(a).toPath(), "in-play");
      } catch (java.io.IOException ex) {
        msg(p, P + "&c场地暂不可用。");
        getLogger().severe(ex.toString());
        return;
      }
    }
    GameUi.clearSidebar(p, "mxlobby");
    a.players.add(p.getUniqueId());
    resetPlayer(p);
    stage(a, p, choice);
    giveLeaveItem(p, 8);
    openKitGui(p);
    broadcast(
        a,
        P
            + "&a"
            + p.getName()
            + " &f加入了游戏 &7("
            + a.players.size()
            + "/"
            + Math.min(maxPlayers, a.spawns.size())
            + ")");
    p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.4f);
    if (a.state == State.WAITING && a.players.size() >= minPlayers) {
      startCountdown(a);
    }
  }

  // The lobby owns the shared timer. Only the arena owns its roster and transition.
  public java.util.List<UUID> waitingPlayers(String id) {
    Arena a = arenas.get(id);
    if (a == null || !a.enabled || (a.state != State.WAITING && a.state != State.STARTING))
      return java.util.List.of();
    return java.util.List.copyOf(a.players);
  }

  public void waitingTime(String id, int seconds) {
    Arena a = arenas.get(id);
    if (a == null
        || a.countdownTask != null
        || (a.state != State.WAITING && a.state != State.STARTING)) return;
    if (seconds < 0 || a.players.size() < 2) {
      a.state = State.WAITING;
      a.countdown = 0;
      return;
    }
    if (a.players.stream().anyMatch(uid -> Bukkit.getPlayer(uid) == null)) return;
    a.state = State.STARTING;
    a.countdown = seconds;
    if (seconds == 0) startGame(a);
  }

  private void startCountdown(Arena a) {
    if (Bukkit.getPluginManager().isPluginEnabled("MengXinLobby")) return;
    a.state = State.STARTING;
    a.countdown = countdownSeconds + 1;
    broadcast(a, P + "&e游戏将在 &b" + countdownSeconds + " &e秒后开始！");
    a.countdownTask =
        Bukkit.getScheduler()
            .runTaskTimer(
                this,
                () -> {
                  if (a.state != State.STARTING) {
                    cancelTasks(a);
                    return;
                  }
                  if (a.players.size() < minPlayers) {
                    if (a.countdownTask != null) {
                      a.countdownTask.cancel();
                      a.countdownTask = null;
                    }
                    broadcast(a, P + "&c人数不足，倒计时取消。");
                    a.state = State.WAITING;
                    return;
                  }
                  a.countdown--;
                  if (a.countdown <= 0) {
                    if (a.countdownTask != null) {
                      a.countdownTask.cancel();
                      a.countdownTask = null;
                    }
                    startGame(a);
                    return;
                  }
                  if (a.countdown <= 5 || a.countdown == 10 || a.countdown % 5 == 0) {
                    for (UUID id : a.players) {
                      Player p = Bukkit.getPlayer(id);
                      if (p == null) continue;
                      p.sendTitle(color("&e&l" + a.countdown), color("&f游戏即将开始"), 0, 22, 4);
                      p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                    }
                    if (a.countdown <= 3) broadcast(a, P + "&e倒计时 &b" + a.countdown + "&e ...");
                  }
                },
                0L,
                20L);
  }

  private void startGame(Arena a) {
    if (a.duo() && teamCount(a) == 1) {
      UUID id = new ArrayList<>(a.players).get(a.players.size() - 1);
      Player p = Bukkit.getPlayer(id);
      if (p != null) {
        unstage(a, id);
        stage(a, p, freeSeat(a, -1));
        broadcast(a, P + "&e只有一队，已自动分队进行对决。");
      }
    }
    a.state = State.RUNNING;
    a.countdown = 0;
    a.startCount = a.players.size();
    a.matchKills.clear();
    release(a);
    fillChests(a, 0);
    launchClock(a);

    World w = Bukkit.getWorld(a.worldName);
    if (w != null) {
      for (org.bukkit.entity.Entity e : w.getEntities()) {
        if (e instanceof org.bukkit.entity.Item || e instanceof org.bukkit.entity.Projectile)
          e.remove();
      }
    }
    List<UUID> list = new ArrayList<>(a.players);
    for (int i = 0; i < list.size(); i++) {
      Player p = Bukkit.getPlayer(list.get(i));
      if (p == null) continue;
      p.closeInventory();
      a.roster.put(p.getUniqueId(), p.getName());
      stats.addGame(p.getUniqueId(), p.getName());
      resetPlayer(p);
      giveKit(p);
      p.setWorldBorder(a.border);
      p.setNoDamageTicks(0);
      // MatchCombat now owns the transient modifier. Keep old UUID cleanup for saved players.
      p.sendTitle(
          color("&6&l开战"),
          color(
              (a.duo() ? TEAM_NAME[a.sides.get(p.getUniqueId())] : "&f单人")
                  + "  &8·  &e"
                  + RULES[a.supplyRule]
                  + "  &8·  &f活到最后"),
          3,
          30,
          8);
      p.playSound(p.getLocation(), Sound.BLOCK_GLASS_BREAK, 1, .9f);
      p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, .6f, 1.1f);
    }
    broadcast(a, P + "&a游戏开始！&f 全地图随机补给，雪球和鸡蛋可以击退对手。");
    broadcast(
        a,
        P
            + "&7"
            + clock(refillAt)
            + " 及 "
            + clock(secondAt)
            + " 补箱，"
            + clock(shrinkAt)
            + " 开始缩圈，"
            + clock(finishAt)
            + " 按击杀数、生命结算。");
  }

  private Player credit(Arena a, Player victim) {
    Contact hit = a.hits.remove(victim.getUniqueId());
    if (hit == null || System.currentTimeMillis() - hit.time() > 12000) return null;
    Player p = Bukkit.getPlayer(hit.source());
    if (p == null
        || !a.has(p)
        || p.equals(victim)
        || allies(a, p.getUniqueId(), victim.getUniqueId())) return null;
    stats.addKill(p.getUniqueId(), p.getName());
    int count = a.matchKills.merge(p.getUniqueId(), 1, Integer::sum);
    if (!p.isDead()) {
      p.setHealth(Math.min(p.getMaxHealth(), p.getHealth() + 4));
      p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 100, 0));
      p.sendActionBar(color("&6✦ " + count + " 击杀   &c+2 ❤   &b速度 I"));
      p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1, .85f);
    }
    broadcast(
        a, P + "&e" + p.getName() + " &f击杀了 &c" + victim.getName() + " &8· &6" + count + " 杀");
    return p;
  }

  // Elimination and reset
  private final java.util.Map<UUID, Arena> respawning = new java.util.HashMap<>();

  private Location destination(Arena a, UUID id) {
    if (a.spectators.contains(id))
      for (UUID other : a.players)
        if (allies(a, id, other)) {
          Player mate = Bukkit.getPlayer(other);
          if (mate != null) return mate.getLocation().add(0, 3, 0);
        }
    return lobby;
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void onSkyRespawn(org.bukkit.event.player.PlayerRespawnEvent event) {
    Player p = event.getPlayer();
    UUID id = p.getUniqueId();
    Arena a = respawning.remove(id);
    if (a == null) return;
    Location to = destination(a, id);
    if (to != null && to.getWorld() != null) event.setRespawnLocation(to.clone());
    Bukkit.getScheduler()
        .runTask(
            this,
            () -> {
              if (!p.isOnline() || p.isDead() || byPlayer(p) != null) return;
              resetPlayer(p);
              if (a.spectators.contains(id)) {
                p.setGameMode(GameMode.SPECTATOR);
                msg(p, P + "&b正在观战队友。&f/sw leave &7提前离开。");
              } else GameUi.clearSidebar(p, UI_KEY);
            });
  }

  private void eliminate(Arena a, Player p, String reason) {
    UUID id = p.getUniqueId();
    if (!a.players.remove(id)) return;
    Player attacker = credit(a, p);
    if (a.bossBar != null) a.bossBar.removePlayer(p);
    boolean mateAlive = a.duo() && countTeam(a, a.sides.get(id)) > 0;
    if (mateAlive) {
      a.spectators.add(id);
      a.fallenStreak.put(id, stats.get(id).streak);
    }
    int rank = teamCount(a) + 1;
    String result = mateAlive ? "&b队友仍在战斗" : (a.duo() ? "&f队伍第 " : "&f第 ") + "&e" + rank + " &f名";
    msg(
        p,
        P
            + result
            + " &8· &c"
            + a.matchKills.getOrDefault(id, 0)
            + " &f击杀"
            + (attacker == null ? "" : "  &8· &7对手 " + attacker.getName()));
    if (!mateAlive && teamCount(a) > 1) msg(p, P + "&7输入 &f/sw spectate " + a.id + " &7继续观战。");
    stats.addDeath(id, p.getName());
    broadcast(a, P + "&c" + p.getName() + " " + reason + "，剩余 &b" + a.players.size() + " &f人。");
    p.sendTitle(color("&c&l已淘汰"), color(result + "  &8· &f" + reason), 5, 40, 10);
    checkWin(a);
    if (respawning.containsKey(id)) {
      Bukkit.getScheduler()
          .runTask(
              this,
              () -> {
                if (p.isOnline() && p.isDead() && respawning.get(id) == a) p.spigot().respawn();
              });
      return;
    }
    Runnable relocate =
        () -> {
          if (!p.isOnline() || byPlayer(p) != null) return;
          if (p.isDead()) p.spigot().respawn();
          resetPlayer(p);
          if (mateAlive && a.spectators.contains(id)) {
            p.setGameMode(GameMode.SPECTATOR);
            for (UUID other : a.players)
              if (allies(a, id, other)) {
                Player mate = Bukkit.getPlayer(other);
                if (mate != null) {
                  p.teleport(mate.getLocation().add(0, 3, 0));
                  break;
                }
              }
            msg(p, P + "&b正在观战队友。留至队伍获胜可共同结算，&f/sw leave &7提前离开。");
          } else teleportLobby(p);
        };
    if (p.isDead()) Bukkit.getScheduler().runTaskLater(this, relocate, 1L);
    else relocate.run();
  }

  private void checkWin(Arena a) {
    if (a.state != State.RUNNING || teamCount(a) > 1) return;
    a.state = State.ENDING;
    if (a.players.isEmpty()) {
      broadcast(a, P + "&f无人存活，本局平局。");
      scheduleReset(a, 60L);
      return;
    }
    int side = a.sides.get(a.players.iterator().next());
    List<String> winners = new ArrayList<>();
    for (var e : a.roster.entrySet()) {
      UUID id = e.getKey();
      if (!a.sides.get(id).equals(side)) continue;
      if (!a.players.contains(id) && !a.spectators.contains(id)) continue;
      if (a.fallenStreak.containsKey(id)) stats.get(id).streak = a.fallenStreak.get(id);
      stats.addWin(id, e.getValue());
      winners.add(e.getValue());
      Player winner = Bukkit.getPlayer(id);
      if (winner != null) {
        winner.sendTitle(
            color("&6&l胜利！"),
            color(
                (a.duo() ? TEAM_NAME[side] : "&e第 1 名")
                    + "  &8·  &f"
                    + a.matchKills.getOrDefault(id, 0)
                    + " 击杀  &8·  &f"
                    + clock(a.elapsed)),
            5,
            60,
            15);
        winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
      }
    }
    broadcast(
        a,
        P
            + (a.duo() ? TEAM_NAME[side] + " " : "")
            + "&6&l"
            + String.join("、", winners)
            + " &e&l赢得了本局空岛战争！");
    scheduleReset(a, 100L);
  }

  private void scheduleReset(Arena a, long delayTicks) {
    if (a.matchTask != null) {
      a.matchTask.cancel();
      a.matchTask = null;
    }
    if (a.resetTask != null) {
      try {
        a.resetTask.cancel();
      } catch (Throwable ignored) {
      }
    }
    a.resetTask =
        Bukkit.getScheduler()
            .runTaskLater(
                this,
                () -> {
                  a.resetTask = null;
                  for (UUID id : new ArrayList<>(a.players)) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) {
                      resetPlayer(p);
                      teleportLobby(p);
                    }
                  }
                  a.players.clear();
                  clearSpectators(a);
                  clearStage(a);
                  if (a.bossBar != null) a.bossBar.removeAll();
                  World liveWorld = Bukkit.getWorld(a.worldName);
                  if (liveWorld != null)
                    for (org.bukkit.entity.Entity e : liveWorld.getEntities())
                      if (e instanceof org.bukkit.entity.Item
                          || e instanceof org.bukkit.entity.Projectile) e.remove();
                  restoreArena(a);
                  a.state = State.WAITING;
                  broadcast(a, color(P + "&a场地已自动重置，可以再次加入！&f(/sw join " + a.id + ")"));
                  getLogger().info("空岛战争竞技场 " + a.id + " 已重置为等待状态");
                },
                delayTicks);
  }

  private void broadcast(Arena a, String text) {
    for (Player p : viewers(a)) p.sendMessage(color(text));
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onMove(PlayerMoveEvent e) {
    Player p = e.getPlayer();
    Arena a = byPlayer(p);
    if (a == null || a.state != State.RUNNING) return;
    if (e.getTo() == null) return;
    if (e.getTo().getY() < a.killY() + 25 - voidFallDistance) {
      eliminate(a, p, "掉入了虚空");
    }
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onDeath(PlayerDeathEvent e) {
    Player p = e.getEntity();
    Arena a = byPlayer(p);
    if (a == null) return;
    e.setDeathMessage(null);
    e.setDroppedExp(0);
    e.getDrops()
        .removeIf(
            item -> item.getType() == Material.BARRIER || item.getType() == Material.NETHER_STAR);
    if (a.state == State.RUNNING) {
      respawning.put(p.getUniqueId(), a);
      eliminate(a, p, "被淘汰");
    }
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onQuit(PlayerQuitEvent e) {
    respawning.remove(e.getPlayer().getUniqueId());
    Player p = e.getPlayer();
    if (spectateArena(p) != null) {
      leaveSpectate(p);
      return;
    }
    if (byPlayer(p) != null) leaveArena(p, true);
  }

  @EventHandler
  public void afterJoin(org.bukkit.event.player.PlayerJoinEvent e) {
    // Remove only this plugin's modifier if the previous restart was unclean.
    Player p = e.getPlayer();
    var speed = p.getAttribute(Attribute.GENERIC_ATTACK_SPEED);
    if (speed != null) speed.removeModifier(rushSpeed);
  }

  @EventHandler
  public void kitDrag(org.bukkit.event.inventory.InventoryDragEvent e) {
    if (e.getView().getTitle().equals(color(KIT_TITLE))
        || e.getView().getTitle().equals(color(TEAM_TITLE))) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onInventoryClick(InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player)) return;
    boolean teams = e.getView().getTitle().equals(color(TEAM_TITLE));
    if (teams || (e.getView().getTitle().equals(color(KIT_TITLE)) && e.getRawSlot() == 24)) {
      e.setCancelled(true);
      Player who = (Player) e.getWhoClicked();
      Arena a = byPlayer(who);
      if (!preparing(a) || !a.duo() || !(e.isLeftClick() || e.isRightClick())) return;
      int clicked = e.getRawSlot();
      Inventory top = e.getView().getTopInventory();
      Bukkit.getScheduler()
          .runTask(
              this,
              () -> {
                if (!who.isOnline()
                    || !preparing(a)
                    || !a.has(who)
                    || !who.getOpenInventory().getTopInventory().equals(top)) return;
                if (!teams) {
                  openTeams(a, who);
                  return;
                }
                if (clicked == 22) {
                  openKitGui(who);
                  return;
                }
                if (clicked == 26) {
                  who.closeInventory();
                  return;
                }
                for (int i = 0; i < TEAM_SLOT.length; i++)
                  if (clicked == TEAM_SLOT[i]) chooseTeam(a, who, i);
              });
      return;
    }
    if (!e.getView().getTitle().equals(color(KIT_TITLE))) return;
    e.setCancelled(true);
    int slot = e.getRawSlot();
    if (slot == 22) {
      Bukkit.getScheduler()
          .runTask(
              this,
              () -> {
                if (e.getWhoClicked().getOpenInventory().getTitle().equals(color(KIT_TITLE)))
                  e.getWhoClicked().closeInventory();
              });
      return;
    }
    Arena game = byPlayer((Player) e.getWhoClicked());
    if (game != null && game.state != State.WAITING && game.state != State.STARTING) return;
    if (slot != 10 && slot != 12 && slot != 14 && slot != 16) return;
    Player p = (Player) e.getWhoClicked();
    String kit =
        slot == 10 ? "warrior" : slot == 12 ? "archer" : slot == 14 ? "builder" : "trapper";
    kits.put(p.getUniqueId(), kit);
    saveKits();
    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1.2f);
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (p.isOnline() && p.getOpenInventory().getTitle().equals(color(KIT_TITLE)))
                p.closeInventory();
              msg(p, P + "&a已选择套装：" + kitLabel(kit));
            },
            1L);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void onBreak(BlockBreakEvent e) {
    Block b = e.getBlock();
    Arena a = arenaAt(b);
    if (a == null) {
      if (byPlayer(e.getPlayer()) != null) e.setCancelled(true);
      return;
    }
    Player p = e.getPlayer();
    if (a.has(p)
        && a.state == State.RUNNING
        && (b.getType() == Material.CHEST || b.getRelative(0, 1, 0).getType() == Material.CHEST)) {
      e.setCancelled(true);
      p.sendActionBar(color("&e补给箱将在本局定时刷新"));
      return;
    }
    if ((!p.isOp() || a.has(p)) && !(a.has(p) && a.state == State.RUNNING)) {
      e.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void onPlace(BlockPlaceEvent e) {
    Block b = e.getBlockPlaced();
    Arena a = arenaAt(b);
    if (a == null) {
      if (byPlayer(e.getPlayer()) != null) e.setCancelled(true);
      return;
    }
    Player p = e.getPlayer();
    if (a.has(p)
        && a.state == State.RUNNING
        && b.getRelative(0, -1, 0).getType() == Material.CHEST) {
      e.setCancelled(true);
      return;
    }
    if ((!p.isOp() || a.has(p)) && !(a.has(p) && a.state == State.RUNNING)) {
      e.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onPlaced(BlockPlaceEvent e) {
    Arena a = arenaAt(e.getBlockPlaced());
    if (a == null || a.state != State.RUNNING || !a.has(e.getPlayer())) return;
    a.placed.add(e.getBlockPlaced().getLocation());
    if (e instanceof org.bukkit.event.block.BlockMultiPlaceEvent multi)
      for (var old : multi.getReplacedBlockStates()) a.placed.add(old.getLocation());
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void noFlow(org.bukkit.event.block.BlockFromToEvent e) {
    if (arenaAt(e.getBlock()) != null) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void noGravity(org.bukkit.event.entity.EntityChangeBlockEvent e) {
    if (e.getEntity() instanceof org.bukkit.entity.FallingBlock && arenaAt(e.getBlock()) != null)
      e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void noTnt(org.bukkit.event.block.TNTPrimeEvent e) {
    if (arenaAt(e.getBlock()) != null) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onInteract(PlayerInteractEvent e) {
    Player p = e.getPlayer();
    if (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) {
      ItemStack hand = e.getItem();
      Arena cur = byPlayer(p);
      if (hand != null && preparing(cur) && cur.duo() && hand.getType().name().endsWith("_WOOL")) {
        e.setCancelled(true);
        openTeams(cur, p);
        return;
      }
      if (hand != null
          && hand.getType() == Material.NETHER_STAR
          && cur != null
          && (cur.state == State.STARTING || cur.state == State.WAITING)) {
        e.setCancelled(true);
        openKitGui(p);
        return;
      }
      if (hand != null && hand.getType() == Material.BARRIER && byPlayer(p) != null) {
        e.setCancelled(true);
        leaveArena(p, false);
        return;
      }
    }
    if (e.getClickedBlock() == null) return;
    Arena a = arenaAt(e.getClickedBlock());
    if (a == null) return;
    if (p.isOp() && !a.has(p)) return;
    if (!(a.has(p) && a.state == State.RUNNING)) {
      e.setCancelled(true);
    }
  }

  // BedWars protects its lobby world. Only allow combat inside this particular live arena.
  private boolean insideMatch(Arena a, Player p) {
    if (a.pos1 == null || a.pos2 == null || p.getWorld() != a.pos1.getWorld()) return false;
    Location l = p.getLocation();
    return l.getBlockX() >= Math.min(a.pos1.getBlockX(), a.pos2.getBlockX())
        && l.getBlockX() <= Math.max(a.pos1.getBlockX(), a.pos2.getBlockX())
        && l.getBlockZ() >= Math.min(a.pos1.getBlockZ(), a.pos2.getBlockZ())
        && l.getBlockZ() <= Math.max(a.pos1.getBlockZ(), a.pos2.getBlockZ())
        && l.getY() >= Math.min(a.pos1.getY(), a.pos2.getY()) - 5
        && l.getY() <= Math.max(a.pos1.getY(), a.pos2.getY()) + 12;
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void onDamage(EntityDamageEvent e) {
    if (!(e.getEntity() instanceof Player target)) return;
    if (spectateArena(target) != null) {
      e.setCancelled(true);
      return;
    }
    Arena a = byPlayer(target);
    if (a == null) return;
    if (a.state != State.RUNNING
        || (a.elapsed < 3 && e.getCause() == EntityDamageEvent.DamageCause.FALL)) {
      e.setCancelled(true);
      return;
    }
    if (e instanceof org.bukkit.event.entity.EntityDamageByEntityEvent hit) {
      Object src = hit.getDamager();
      if (src instanceof org.bukkit.entity.Projectile shot) src = shot.getShooter();
      if (src instanceof Player attacker) {
        boolean valid =
            a.has(attacker)
                && insideMatch(a, target)
                && insideMatch(a, attacker)
                && !allies(a, attacker.getUniqueId(), target.getUniqueId())
                && attacker.getGameMode() == GameMode.SURVIVAL
                && target.getGameMode() == GameMode.SURVIVAL;
        e.setCancelled(!valid);
        if (valid && !attacker.equals(target)) {
          a.hits.put(
              target.getUniqueId(),
              new Contact(attacker.getUniqueId(), System.currentTimeMillis()));
        }
      }
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void onProjectile(org.bukkit.event.entity.ProjectileHitEvent event) {
    Projectile shot = event.getEntity();
    if (!(shot.getShooter() instanceof Player from)
        || !(event.getHitEntity() instanceof Player victim)
        || victim.equals(from)) return;
    Arena a = byPlayer(from);
    if (a == null || a.state != State.RUNNING || !a.has(victim) || !insideMatch(a, victim)) return;
    if (allies(a, from.getUniqueId(), victim.getUniqueId())) {
      event.setCancelled(true);
      return;
    }
    if (!(shot instanceof Snowball || shot instanceof Egg || shot instanceof FishHook)) return;
    long now = System.currentTimeMillis();
    if (now - a.nudged.getOrDefault(victim.getUniqueId(), 0L) < 300) return;
    a.nudged.put(victim.getUniqueId(), now);
    a.hits.put(victim.getUniqueId(), new Contact(from.getUniqueId(), now));
    Vector v = shot.getVelocity().setY(0);
    if (v.lengthSquared() < .001)
      v = victim.getLocation().subtract(from.getLocation()).toVector().setY(0);
    if (v.lengthSquared() > .001) {
      v.normalize().multiply(shot instanceof FishHook ? .38 : .52).setY(.29);
      victim.setVelocity(v);
      from.playSound(from.getLocation(), Sound.ENTITY_ARROW_HIT_PLAYER, .7f, 1.15f);
    }
  }

  @EventHandler
  public void onEgg(org.bukkit.event.player.PlayerEggThrowEvent e) {
    if (byPlayer(e.getPlayer()) != null) e.setHatching(false);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void onReel(org.bukkit.event.player.PlayerFishEvent e) {
    if (!(e.getCaught() instanceof Player victim)) return;
    Arena a = byPlayer(e.getPlayer());
    if (a != null && allies(a, e.getPlayer().getUniqueId(), victim.getUniqueId()))
      e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void onTemporaryLoot(org.bukkit.event.entity.ItemSpawnEvent e) {
    if (arenaAt(e.getLocation().getBlock()) != null) e.getEntity().setPersistent(false);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void onPearl(org.bukkit.event.player.PlayerTeleportEvent e) {
    if (e.getCause() != org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.ENDER_PEARL)
      return;
    Player p = e.getPlayer();
    Arena a = byPlayer(p);
    Arena dest = e.getTo() == null ? null : arenaAt(e.getTo().getBlock());
    if (a == null && dest == null) return;
    if (a == null || a != dest || a.state != State.RUNNING) {
      e.setCancelled(true);
      p.sendActionBar(color("&c珍珠落点超出本局范围"));
    }
  }

  @EventHandler
  public void onHunger(FoodLevelChangeEvent e) {
    if (!(e.getEntity() instanceof Player)) return;
    Player p = (Player) e.getEntity();
    Arena a = byPlayer(p);
    if (a != null && a.state != State.RUNNING) {
      e.setCancelled(true);
      p.setFoodLevel(20);
    }
  }

  @Override
  public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
    if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
      sendHelp(sender);
      return true;
    }
    String sub = args[0].toLowerCase();
    switch (sub) {
      case "join":
      case "j":
        {
          if (!(sender instanceof Player)) {
            msg(sender, P + "&c该命令只能由玩家执行。");
            return true;
          }
          Player p = (Player) sender;
          Arena a = null;
          if (args.length >= 2) {
            a = arenas.get(args[1].toLowerCase());
            if (a == null) {
              msg(p, P + "&c找不到竞技场: " + args[1]);
              return true;
            }
          } else {
            for (Arena x : arenas.values()) {
              if (x.enabled
                  && !x.snapshot.isEmpty()
                  && (x.state == State.WAITING || x.state == State.STARTING)
                  && x.players.size() < Math.min(maxPlayers, x.spawns.size())) {
                a = x;
                break;
              }
            }
            if (a == null) {
              msg(p, P + "&c没有可加入的空岛战争竞技场。");
              return true;
            }
          }
          joinArena(p, a);
          return true;
        }
      case "leave":
      case "l":
        {
          if (!(sender instanceof Player)) {
            msg(sender, P + "&c该命令只能由玩家执行。");
            return true;
          }
          Player p = (Player) sender;
          if (spectateArena(p) != null) {
            leaveSpectate(p);
            return true;
          }
          leaveArena(p, false);
          return true;
        }
      case "spectate":
      case "spec":
        {
          if (!(sender instanceof Player)) {
            msg(sender, P + "&c该命令只能由玩家执行。");
            return true;
          }
          Player p = (Player) sender;
          Arena a = null;
          if (args.length >= 2) {
            a = arenas.get(args[1].toLowerCase());
            if (a == null) {
              msg(p, P + "&c找不到竞技场: " + args[1]);
              return true;
            }
          } else {
            for (Arena x : arenas.values()) {
              if (x.state == State.RUNNING) {
                a = x;
                break;
              }
            }
            if (a == null) {
              msg(p, P + "&c当前没有进行中的对局可观看。");
              return true;
            }
          }
          spectate(p, a);
          return true;
        }
      case "list":
        {
          sender.sendMessage(color("&e===== 萌新空岛战争竞技场 ====="));
          if (arenas.isEmpty()) sender.sendMessage(color("&7暂无竞技场"));
          for (Arena a : arenas.values()) {
            sender.sendMessage(
                color(
                    "&f- &e"
                        + a.id
                        + " &7("
                        + ChatColor.stripColor(color(a.mapName))
                        + ") &f状态: &a"
                        + a.state
                        + " &7玩家: "
                        + a.players.size()
                        + " &7出生岛: "
                        + a.spawns.size()
                        + " &7启用: "
                        + (a.enabled ? "是" : "否")));
          }
          return true;
        }
      case "team":
      case "teams":
        {
          if (sender instanceof Player p) openTeams(byPlayer(p), p);
          return true;
        }
      case "kit":
      case "kits":
        {
          if (!(sender instanceof Player)) {
            msg(sender, P + "&c该命令只能由玩家执行。");
            return true;
          }
          Player p = (Player) sender;
          Arena cur = byPlayer(p);
          if (cur != null && (cur.state == State.RUNNING || cur.state == State.ENDING)) {
            msg(p, P + "&e对局进行中无法更换套装。");
            return true;
          }
          openKitGui(p);
          return true;
        }
      case "stats":
        {
          if (args.length >= 2) {
            Stats.Entry e = stats.byName(args[1]);
            if (e == null) {
              msg(sender, P + "&c未找到玩家战绩: " + args[1]);
              return true;
            }
            sendStats(sender, e.name, e);
          } else if (sender instanceof Player) {
            Player p = (Player) sender;
            sendStats(sender, p.getName(), stats.get(p.getUniqueId()));
          } else {
            msg(sender, P + "&e用法: /sw stats <玩家>");
          }
          return true;
        }
      case "top":
        {
          String field = args.length >= 2 ? args[1].toLowerCase() : "wins";
          String fieldName =
              field.equals("kills")
                  ? "击杀"
                  : field.equals("games")
                      ? "场次"
                      : field.equals("kd") ? "K/D" : field.equals("streak") ? "最高连胜" : "胜场";
          List<Stats.Entry> top = stats.top(field, 10);
          sender.sendMessage(color("&e===== 萌新空岛战争排行榜（" + fieldName + "）====="));
          if (top.isEmpty()) {
            sender.sendMessage(color("&7暂无战绩记录"));
            return true;
          }
          int rank = 1;
          for (Stats.Entry e : top) {
            sender.sendMessage(
                color(
                    "&e#"
                        + rank++
                        + " &f"
                        + e.name
                        + " &7- &a"
                        + e.wins
                        + " 胜 &7/ &f"
                        + e.games
                        + " 局 &7/ &c"
                        + e.kills
                        + " 击杀 &7/ K/D &b"
                        + kdText(e)
                        + " &7/ 连胜 &6"
                        + e.bestStreak));
          }
          return true;
        }
      default:
        break;
    }

    if (!sender.hasPermission("mxsw.admin")) {
      msg(sender, P + "&c你没有权限执行该命令。");
      return true;
    }
    switch (sub) {
      case "setlobby":
        {
          if (!(sender instanceof Player)) {
            msg(sender, P + "&c该命令只能由玩家执行。");
            return true;
          }
          Player p = (Player) sender;
          lobby = p.getLocation().clone();
          YamlConfiguration c = YamlConfiguration.loadConfiguration(configFile);
          writeLoc(c, "lobby", lobby);
          try {
            c.save(configFile);
          } catch (Throwable ignored) {
          }
          msg(p, P + "&a已设置空岛战争大厅坐标。");
          return true;
        }
      case "create":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /sw create <id> [显示名]");
            return true;
          }
          String id = args[1].toLowerCase();
          if (arenas.containsKey(id)) {
            msg(sender, P + "&c已存在同名竞技场。");
            return true;
          }
          if (!(sender instanceof Player)) {
            msg(sender, P + "&c该命令只能由玩家执行。");
            return true;
          }
          Player p = (Player) sender;
          Arena a = new Arena();
          a.id = id;
          a.mapName = args.length >= 3 ? args[2] : "&e" + id;
          a.worldName = p.getWorld().getName();
          a.enabled = false;
          arenas.put(id, a);
          saveArenas();
          msg(
              p,
              P
                  + "&a已创建竞技场 &b"
                  + id
                  + "&a（世界 "
                  + a.worldName
                  + "）。请设置 pos1/pos2、addspawn 各出生岛，最后 enable。");
          return true;
        }
      case "addspawn":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /sw addspawn <id>（站在出生岛上执行）");
            return true;
          }
          if (!(sender instanceof Player)) {
            msg(sender, P + "&c该命令只能由玩家执行。");
            return true;
          }
          Arena a = arenas.get(args[1].toLowerCase());
          if (a == null) {
            msg(sender, P + "&c找不到竞技场。");
            return true;
          }
          Player p = (Player) sender;
          if (!p.getWorld().getName().equals(a.worldName)) {
            msg(sender, P + "&c请在竞技场世界 " + a.worldName + " 中执行。");
            return true;
          }
          Location loc = p.getLocation().clone();
          loc.setYaw(0f);
          loc.setPitch(0f);
          a.spawns.add(loc);
          saveArenas();
          msg(
              p,
              P
                  + "&a已添加出生岛 #"
                  + a.spawns.size()
                  + "：("
                  + loc.getBlockX()
                  + ", "
                  + loc.getBlockY()
                  + ", "
                  + loc.getBlockZ()
                  + ")");
          return true;
        }
      case "clearspawns":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /sw clearspawns <id>");
            return true;
          }
          Arena a = arenas.get(args[1].toLowerCase());
          if (a == null) {
            msg(sender, P + "&c找不到竞技场。");
            return true;
          }
          a.spawns.clear();
          saveArenas();
          msg(sender, P + "&a已清空所有出生岛。");
          return true;
        }
      case "setpos1":
      case "setpos2":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /sw " + sub + " <id>");
            return true;
          }
          if (!(sender instanceof Player)) {
            msg(sender, P + "&c该命令只能由玩家执行。");
            return true;
          }
          Arena a = arenas.get(args[1].toLowerCase());
          if (a == null) {
            msg(sender, P + "&c找不到竞技场。");
            return true;
          }
          Location loc =
              ((Player) sender).getLocation().subtract(0, 1.0, 0).getBlock().getLocation();
          if (sub.equals("setpos1")) a.pos1 = loc;
          else a.pos2 = loc;
          saveArenas();
          msg(
              sender,
              P
                  + "&a已设置 "
                  + sub
                  + " = ("
                  + loc.getBlockX()
                  + ", "
                  + loc.getBlockY()
                  + ", "
                  + loc.getBlockZ()
                  + ")");
          return true;
        }
      case "enable":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /sw enable <id>");
            return true;
          }
          Arena a = arenas.get(args[1].toLowerCase());
          if (a == null) {
            msg(sender, P + "&c找不到竞技场。");
            return true;
          }
          if (a.pos1 == null || a.pos2 == null || a.spawns.isEmpty()) {
            msg(sender, P + "&c请先设置 pos1 / pos2 / 至少一个出生岛(addspawn)。");
            return true;
          }
          try {
            saveSnapshot(a);
          } catch (IllegalArgumentException ex) {
            msg(sender, P + "&c" + ex.getMessage());
            return true;
          }
          if (a.snapshot.isEmpty()) {
            msg(sender, P + "&c选区内没有方块，无法启用。");
            return true;
          }
          a.enabled = true;
          a.state = State.WAITING;
          saveArenas();
          msg(
              sender,
              P
                  + "&a竞技场 &b"
                  + a.id
                  + " &a已启用：保存 "
                  + a.snapshot.size()
                  + " 个方块，"
                  + a.chests.size()
                  + " 个箱子，"
                  + a.spawns.size()
                  + " 座出生岛。");
          return true;
        }
      case "disable":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /sw disable <id>");
            return true;
          }
          Arena a = arenas.get(args[1].toLowerCase());
          if (a == null) {
            msg(sender, P + "&c找不到竞技场。");
            return true;
          }
          a.enabled = false;
          cancelTasks(a);
          for (UUID id : new ArrayList<>(a.players)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
              resetPlayer(p);
              teleportLobby(p);
            }
          }
          a.players.clear();
          clearSpectators(a);
          clearStage(a);
          if (a.bossBar != null) a.bossBar.removeAll();
          restoreArena(a);
          a.state = State.WAITING;
          saveArenas();
          msg(sender, P + "&a竞技场 &b" + a.id + " &a已停用。");
          return true;
        }
      case "del":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /sw del <id>");
            return true;
          }
          Arena old = arenas.get(args[1].toLowerCase());
          if (old != null && (!old.players.isEmpty() || old.state != State.WAITING)) {
            msg(sender, P + "&e请先停用竞技场。");
            return true;
          }
          Arena a = arenas.remove(args[1].toLowerCase());
          if (a == null) {
            msg(sender, P + "&c找不到竞技场。");
            return true;
          }
          cancelTasks(a);
          snapshotFile(a.id).delete();
          saveArenas();
          msg(sender, P + "&a已删除竞技场。");
          return true;
        }
      case "reload":
        {
          if (arenas.values().stream()
              .anyMatch(x -> x.state != State.WAITING || !x.players.isEmpty())) {
            msg(sender, P + "&e请先等待对局结束。");
            return true;
          }
          loadConfig();
          loadArenas();
          msg(sender, P + "&a配置与竞技场已重载。");
          return true;
        }
      default:
        sendHelp(sender);
        return true;
    }
  }

  private String kdText(Stats.Entry e) {
    return e.deaths <= 0
        ? String.valueOf(e.kills)
        : String.format("%.1f", e.kills / (double) e.deaths);
  }

  private void sendStats(CommandSender s, String name, Stats.Entry e) {
    int rate = e.games <= 0 ? 0 : (int) Math.round(e.wins * 100.0 / e.games);
    s.sendMessage(color("&e===== 萌新空岛战争战绩 · " + name + " ====="));
    s.sendMessage(
        color("&f胜场: &a" + e.wins + " &7| &f场次: &b" + e.games + " &7| &f胜率: &e" + rate + "%"));
    s.sendMessage(
        color("&f击杀: &c" + e.kills + " &7| &f死亡: &7" + e.deaths + " &7| &fK/D: &b" + kdText(e)));
    s.sendMessage(color("&f当前连胜: &6" + e.streak + " &7| &f最高连胜: &6" + e.bestStreak));
  }

  private void sendHelp(CommandSender s) {
    s.sendMessage(color("&e===== 萌新空岛战争（SkyWars）====="));
    s.sendMessage(color("&f/sw join [竞技场] &7- 加入空岛战争"));
    s.sendMessage(color("&f/sw kit &7- 选择套装（战士 / 弓箭手 / 建筑师 / 陷阱师）"));
    s.sendMessage(color("&f/sw team &7- 双人空岛选择队伍"));
    s.sendMessage(color("&f/sw spectate [竞技场] &7- 观战进行中的对局"));
    s.sendMessage(color("&f/sw leave &7- 退出当前游戏 / 退出观战"));
    s.sendMessage(color("&f/sw list &7- 查看竞技场列表"));
    s.sendMessage(color("&f/sw stats [玩家] &7- 查看空岛战争战绩"));
    s.sendMessage(color("&f/sw top [wins|kills|games|kd|streak] &7- 查看排行榜"));
    s.sendMessage(
        color(
            "&7管理员: &f/sw setlobby | create <id> [名称] | addspawn <id> | clearspawns <id> | setpos1"
                + " <id> | setpos2 <id> | enable <id> | disable <id> | del <id> | reload"));
  }

  private void msg(CommandSender s, String text) {
    s.sendMessage(color(text));
  }

  private String color(String s) {
    return ChatColor.translateAlternateColorCodes('&', s);
  }

  @EventHandler
  public void protectTools(org.bukkit.event.player.PlayerDropItemEvent e) {
    if (!occupied(e.getPlayer())) return;
    Arena a = byPlayer(e.getPlayer());
    if (a == null
        || a.state != State.RUNNING
        || e.getItemDrop().getItemStack().getType() == Material.BARRIER) e.setCancelled(true);
  }

  @EventHandler
  public void protectExit(org.bukkit.event.inventory.InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player p) || !occupied(p)) return;
    Arena a = byPlayer(p);
    if (a != null && a.state != State.RUNNING) {
      e.setCancelled(true);
      return;
    }
    if (e.getCurrentItem() != null && e.getCurrentItem().getType() == Material.BARRIER)
      e.setCancelled(true);
    int key = e.getHotbarButton();
    if (key >= 0
        && p.getInventory().getItem(key) != null
        && p.getInventory().getItem(key).getType() == Material.BARRIER) e.setCancelled(true);
  }

  @EventHandler
  public void protectSwap(org.bukkit.event.player.PlayerSwapHandItemsEvent e) {
    if (!occupied(e.getPlayer())) return;
    Arena a = byPlayer(e.getPlayer());
    if (a != null && a.state != State.RUNNING) e.setCancelled(true);
    for (ItemStack i : new ItemStack[] {e.getMainHandItem(), e.getOffHandItem()})
      if (i != null && i.getType() == Material.BARRIER) e.setCancelled(true);
  }
}
