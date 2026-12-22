package cn.mengxin.tntrun;

import cn.mengxin.ui.GameUi;
import cn.mengxin.ui.RoundControls;
import cn.mengxin.ui.Stats;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/** TNT Run removes blocks after a delay and restores them after the match. */
public class MengXinTntRun extends JavaPlugin implements Listener, CommandExecutor {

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
    public Location spawn;
    public Location pos1;
    public Location pos2;
    public boolean enabled;
    public State state = State.WAITING;

    public final Set<UUID> players = new LinkedHashSet<>();
    private Set<UUID> round = Set.of();
    public BukkitTask countdownTask;
    public BukkitTask tickTask;
    public BukkitTask resetTask;
    public int countdown;

    public BossBar bossBar;
    public int startCount;

    /** Save non-air blocks for the arena reset. */
    public final List<BlockSnap> snapshot = new ArrayList<>();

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

    public boolean has(Player p) {
      return players.contains(p.getUniqueId());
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

  private final Map<String, Arena> arenas = new LinkedHashMap<>();
  private final Map<UUID, Long> jumpCooldown = new HashMap<>();
  private final Map<UUID, Long> pendingRemove = new HashMap<>(); // Schedule at most once per tick.
  private final Map<UUID, Integer> spreadIndex = new HashMap<>();

  private File arenaFile;
  private File configFile;
  private YamlConfiguration arenaCfg;

  private Location lobby;
  private int countdownSeconds = 10;
  private int minPlayers = 2;
  private int maxPlayers = 40;
  private int fallDelayTicks = 6;
  private boolean doubleJumpEnabled = true;
  private double doubleJumpPower = 0.55;
  private int doubleJumpCooldownSeconds = 3;
  private Stats stats;

  private static final String P = "&b[萌新天坑] &f";
  private static final String UI_KEY = "mxtnt";

  @Override
  public void onEnable() {
    getDataFolder().mkdirs();
    configFile = new File(getDataFolder(), "config.yml");
    arenaFile = new File(getDataFolder(), "arenas.yml");
    saveDefaultConfig();
    loadConfig();
    stats = new Stats(new File(getDataFolder(), "stats.yml"));
    loadArenas();
    for (Arena a : arenas.values()) if (a.enabled) restoreArena(a);
    getServer().getPluginManager().registerEvents(this, this);
    if (getCommand("tntrun") != null) {
      getCommand("tntrun").setExecutor(this);
    }
    Bukkit.getScheduler().runTaskTimer(this, this::updateUi, 20L, 10L);
    getLogger().info("萌新天坑已加载，竞技场数量: " + arenas.size());
  }

  @Override
  public void onDisable() {
    for (Arena a : arenas.values()) {
      cancelTasks(a);
      hideBossBar(a);
      for (UUID id : new ArrayList<>(a.players)) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) teleportLobby(p);
      }
      a.players.clear();
    }
  }

  private void cancelTasks(Arena a) {
    if (a.countdownTask != null) {
      try {
        a.countdownTask.cancel();
      } catch (Throwable ignored) {
      }
      a.countdownTask = null;
    }
    if (a.tickTask != null) {
      try {
        a.tickTask.cancel();
      } catch (Throwable ignored) {
      }
      a.tickTask = null;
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
    if (!configFile.exists()) {
      saveResource("config.yml", false);
    }
    YamlConfiguration c = YamlConfiguration.loadConfiguration(configFile);
    countdownSeconds = c.getInt("countdown-seconds", 10);
    minPlayers = Math.max(1, c.getInt("min-players", 2));
    maxPlayers = Math.max(minPlayers, c.getInt("max-players", 40));
    fallDelayTicks = Math.max(1, c.getInt("fall-remove-delay-ticks", 6));
    doubleJumpEnabled = c.getBoolean("double-jump.enabled", true);
    doubleJumpPower = c.getDouble("double-jump.power", 0.55);
    doubleJumpCooldownSeconds = Math.max(0, c.getInt("double-jump.cooldown-seconds", 3));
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
      a.worldName = s.getString("world", "world");
      a.spawn = readLoc(s.getConfigurationSection("spawn"));
      a.pos1 = readLoc(s.getConfigurationSection("pos1"));
      a.pos2 = readLoc(s.getConfigurationSection("pos2"));
      a.enabled = s.getBoolean("enabled", false);
      if (a.pos1 != null && a.pos2 != null && a.pos1.getWorld() == null) {
        World w = Bukkit.getWorld(a.worldName);
        if (w != null) {
          a.pos1.setWorld(w);
          if (a.pos2 != null) a.pos2.setWorld(w);
        }
      }
      if (a.spawn == null || a.pos1 == null || a.pos2 == null || a.pos1.getWorld() == null) {
        getLogger().warning("竞技场 " + id + " 配置不完整，已跳过加载");
        continue;
      }
      loadSnapshot(a);
      if (a.enabled && !a.snapshot.isEmpty()) {
        a.state = State.WAITING;
        arenas.put(a.id, a);
      } else {
        a.enabled = false;
        a.state = State.WAITING;
        arenas.put(a.id, a);
        getLogger().warning("竞技场 " + id + " 未启用或缺少地形快照，暂不可用");
      }
    }
  }

  private void saveArenas() {
    arenaCfg = new YamlConfiguration();
    for (Arena a : arenas.values()) {
      String base = a.id;
      arenaCfg.set(base + ".map-name", a.mapName);
      arenaCfg.set(base + ".world", a.worldName);
      arenaCfg.set(base + ".enabled", a.enabled);
      writeLoc(arenaCfg, base + ".spawn", a.spawn);
      writeLoc(arenaCfg, base + ".pos1", a.pos1);
      writeLoc(arenaCfg, base + ".pos2", a.pos2);
    }
    try {
      arenaCfg.save(arenaFile);
    } catch (Throwable t) {
      getLogger().warning("保存 arenas.yml 失败: " + t.getMessage());
    }
  }

  private Location readLoc(ConfigurationSection s) {
    if (s == null) return null;
    String world = s.getString("world", "world");
    World w = Bukkit.getWorld(world);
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

  // Arena snapshots
  private File snapshotFile(String id) {
    File dir = new File(getDataFolder(), "arenas");
    if (!dir.exists()) dir.mkdirs();
    return new File(dir, id + ".blocks");
  }

  private void loadSnapshot(Arena a) {
    a.snapshot.clear();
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
        a.snapshot.add(
            new BlockSnap(
                Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), p[3]));
      }
    } catch (Throwable t) {
      getLogger().warning("读取场景快照失败 " + a.id + ": " + t.getMessage());
    }
  }

  private void saveSnapshot(Arena a) {
    a.snapshot.clear();
    World w = a.pos1.getWorld();
    int x1 = Math.min(a.pos1.getBlockX(), a.pos2.getBlockX());
    int x2 = Math.max(a.pos1.getBlockX(), a.pos2.getBlockX());
    int y1 = Math.min(a.pos1.getBlockY(), a.pos2.getBlockY());
    int y2 = Math.max(a.pos1.getBlockY(), a.pos2.getBlockY());
    int z1 = Math.min(a.pos1.getBlockZ(), a.pos2.getBlockZ());
    int z2 = Math.max(a.pos1.getBlockZ(), a.pos2.getBlockZ());
    long volume = (long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1);
    if (volume > 200000) {
      throw new IllegalArgumentException("选区过大(" + volume + " 方块)，请控制在 20 万以内");
    }
    for (int x = x1; x <= x2; x++) {
      for (int y = y1; y <= y2; y++) {
        for (int z = z1; z <= z2; z++) {
          Block b = w.getBlockAt(x, y, z);
          if (b.getType().isAir()) continue;
          String data = b.getBlockData().getAsString();
          // Capture materials only. Block states such as orientation are not saved.
          int idx = data.indexOf('[');
          if (idx > 0) data = data.substring(0, idx);
          a.snapshot.add(new BlockSnap(x, y, z, data));
        }
      }
    }
    try (BufferedWriter bw =
        new BufferedWriter(
            new OutputStreamWriter(
                Files.newOutputStream(snapshotFile(a.id).toPath()), StandardCharsets.UTF_8))) {
      bw.write("# 萌新天坑场景快照\n");
      for (BlockSnap b : a.snapshot) {
        bw.write(b.x + " " + b.y + " " + b.z + " " + b.data + "\n");
      }
    } catch (Throwable t) {
      getLogger().warning("保存场景快照失败 " + a.id + ": " + t.getMessage());
    }
  }

  private void restoreArena(Arena a) {
    World w = a.pos1.getWorld();
    if (w == null) return;
    if (a.snapshot.isEmpty()) {
      getLogger().warning("竞技场 " + a.id + " 没有场景快照，无法恢复");
      return;
    }

    int x1 = Math.min(a.pos1.getBlockX(), a.pos2.getBlockX());
    int x2 = Math.max(a.pos1.getBlockX(), a.pos2.getBlockX());
    int y1 = Math.min(a.pos1.getBlockY(), a.pos2.getBlockY());
    int y2 = Math.max(a.pos1.getBlockY(), a.pos2.getBlockY());
    int z1 = Math.min(a.pos1.getBlockZ(), a.pos2.getBlockZ());
    int z2 = Math.max(a.pos1.getBlockZ(), a.pos2.getBlockZ());
    for (int x = x1; x <= x2; x++) {
      for (int y = y1; y <= y2; y++) {
        for (int z = z1; z <= z2; z++) {
          Block b = w.getBlockAt(x, y, z);
          if (!b.getType().isAir()) b.setBlockData(Material.AIR.createBlockData(), false);
        }
      }
    }

    for (BlockSnap b : a.snapshot) {
      try {
        BlockData data = Bukkit.createBlockData(b.data);
        w.getBlockAt(b.x, b.y, b.z).setBlockData(data, false);
      } catch (Throwable t) {
        try {
          Material m =
              Material.valueOf(b.data.toUpperCase().replace("MINECRAFT:", "").replace(":", "_"));
          w.getBlockAt(b.x, b.y, b.z).setType(m, false);
        } catch (Throwable ignored) {
        }
      }
    }
  }

  // Joining and leaving
  public Arena byPlayer(Player p) {
    for (Arena a : arenas.values()) {
      if (a.players.contains(p.getUniqueId())) return a;
    }
    return null;
  }

  private Location spawnFor(Arena a, int index) {
    Location base = a.spawn.clone();
    int slot = (index * 23) % 49;
    double dx = (slot % 7 - 3) * 2, dz = (slot / 7 - 3) * 2;
    Location loc = base.clone().add(dx, 0, dz);
    if (!loc.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) loc = base.clone();
    loc.setYaw((float) Math.toDegrees(Math.atan2(dx, -dz)));
    return loc;
  }

  private void resetPlayer(Player p) {
    p.setGameMode(GameMode.SURVIVAL);
    p.getInventory().clear();
    p.setHealth(20.0);
    p.setFoodLevel(20);
    p.setFireTicks(0);
    p.setFallDistance(0);
    p.setExp(0f);
    p.setLevel(0);
    p.setAllowFlight(false);
    p.setFlying(false);
  }

  private void giveJumpItem(Player p) {
    if (!doubleJumpEnabled) return;
    ItemStack feather = new ItemStack(Material.FEATHER);
    ItemMeta meta = feather.getItemMeta();
    if (meta != null) {
      meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', "&b✦ 二段跳 &7(右键空中使用)"));
      feather.setItemMeta(meta);
    }
    p.getInventory().setItem(0, feather);
  }

  private void teleportLobby(Player p) {
    Location l = lobby;
    if (l == null || l.getWorld() == null) return;
    GameUi.clearSidebar(p, UI_KEY);
    p.teleport(l);
  }

  // Sidebar and boss bar
  private void hideBossBar(Arena a) {
    if (a.bossBar != null) {
      a.bossBar.removeAll();
    }
  }

  private void updateUi() {
    for (Arena a : arenas.values()) {
      String mapName = GameUi.strip(a.mapName);
      String stateName;
      String barTitle;
      double progress;
      BarColor barColor;
      List<String> lines = new ArrayList<>();
      lines.add("&7地图: &f" + mapName);
      if (a.state == State.WAITING) {
        stateName = "&a等待中";
        lines.add("&7状态: " + stateName);
        lines.add("&7玩家: &b" + a.players.size() + " &7/ &f" + maxPlayers);
        lines.add("&7至少 2 人，全员准备开局");
        lines.add("");
        lines.add("&7别停下，方块会塌");
        lines.add("&7羽毛右键 = 二段跳");
        lines.add("&7右键屏障  &f退出队列");
        barTitle = "&a等待全员准备 &f" + a.players.size() + "&7/&f" + maxPlayers;
        progress = Math.min(1.0, a.players.size() / (double) Math.max(1, maxPlayers));
        barColor = BarColor.GREEN;
      } else if (a.state == State.STARTING) {
        stateName = "&e准备中";
        lines.add("&7状态: " + stateName);
        lines.add("&7倒计时: &e" + Math.max(0, a.countdown) + " &7秒");
        lines.add("&7玩家: &b" + a.players.size());
        lines.add("");
        lines.add("&7准备好，别掉下去！");
        lines.add("&7右键屏障  &f退出队列");
        barTitle = "&e游戏将在 &6" + Math.max(0, a.countdown) + " &e秒后开始";
        progress =
            countdownSeconds <= 0
                ? 1.0
                : Math.max(0.0, Math.min(1.0, a.countdown / (double) countdownSeconds));
        barColor = BarColor.YELLOW;
      } else if (a.state == State.RUNNING) {
        stateName = "&c进行中";
        int total = Math.max(a.startCount, a.players.size());
        lines.add("&7状态: " + stateName);
        lines.add("&7存活: &b" + a.players.size() + " &7/ &f" + total);
        lines.add("");
        lines.add("&7别停下，脚下会塌");
        lines.add("&7羽毛右键 = 二段跳");
        lines.add("&f/leave  &7退出比赛");
        barTitle = "&c存活玩家 &f" + a.players.size() + "&7/&f" + total;
        progress =
            total <= 0 ? 1.0 : Math.max(0.0, Math.min(1.0, a.players.size() / (double) total));
        barColor = BarColor.RED;
      } else {
        stateName = "&6结算中";
        lines.add("&7状态: " + stateName);
        lines.add("&7本局结束");
        lines.add("&7场地即将自动重置...");
        barTitle = "&6本局结束 · 场地即将重置";
        progress = 1.0;
        barColor = BarColor.BLUE;
      }
      if (a.bossBar == null) {
        a.bossBar = Bukkit.createBossBar(GameUi.color(barTitle), barColor, BarStyle.SOLID);
      }
      BossBar bar = a.bossBar;
      bar.setTitle(GameUi.color(barTitle));
      bar.setProgress(progress);
      bar.setColor(barColor);
      for (Player viewer : new ArrayList<>(bar.getPlayers())) {
        if (!a.players.contains(viewer.getUniqueId())) bar.removePlayer(viewer);
      }
      for (UUID id : a.players) {
        Player p = Bukkit.getPlayer(id);
        if (p == null) continue;
        List<String> plines = new ArrayList<>(lines);
        Stats.Entry se = stats.get(id);
        plines.add("");
        plines.add("&7我的战绩: &e" + se.wins + " 胜 &7/ &f" + se.games + " 局");
        GameUi.sidebar(p, UI_KEY, "&b&l萌新天坑", plines);
        bar.addPlayer(p);
      }
    }
  }

  public boolean occupied(Player p) {
    return byPlayer(p) != null;
  }

  public void joinArena(Player p, Arena a) {
    if (!GameUi.available(p)) return;
    if (!p.hasPermission("mxtnt.play")) {
      msg(p, P + "&c你没有权限加入。");
      return;
    }
    if (!a.enabled || a.snapshot.isEmpty()) {
      msg(p, P + "&c该竞技场尚未启用。");
      return;
    }
    if (byPlayer(p) != null) {
      msg(p, P + "&e你已经在天坑游戏中了，输入 &f/tntrun leave &e退出。");
      return;
    }
    if (a.state != State.WAITING && a.state != State.STARTING) {
      msg(p, P + "&e该竞技场正在游戏中，请稍后再来。");
      return;
    }
    if (a.players.size() >= maxPlayers) {
      msg(p, P + "&c该竞技场已满员。");
      return;
    }
    GameUi.clearSidebar(p, "mxlobby");
    a.players.add(p.getUniqueId());
    resetPlayer(p);
    giveJumpItem(p);
    RoundControls.giveExit(p);
    int idx = a.players.size() - 1;
    p.teleport(spawnFor(a, idx));
    broadcast(
        a, P + "&a" + p.getName() + " &f加入了游戏 &7(" + a.players.size() + "/" + maxPlayers + ")");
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
    a.countdown = countdownSeconds;
    broadcast(a, P + "&e游戏将在 &b" + countdownSeconds + " &e秒后开始！");
    a.countdownTask =
        Bukkit.getScheduler()
            .runTaskTimer(
                this,
                () -> {
                  if (a.state != State.STARTING) {
                    cancelCountdown(a);
                    return;
                  }
                  if (a.players.size() < minPlayers) {
                    cancelCountdown(a);
                    broadcast(a, P + "&c人数不足，倒计时取消。");
                    a.state = State.WAITING;
                    return;
                  }
                  if (a.countdown <= 0) {
                    cancelCountdown(a);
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
                  a.countdown--;
                },
                0L,
                20L);
  }

  private void cancelCountdown(Arena a) {
    if (a.countdownTask != null) {
      try {
        a.countdownTask.cancel();
      } catch (Throwable ignored) {
      }
      a.countdownTask = null;
    }
  }

  private void startGame(Arena a) {
    a.round = Set.copyOf(a.players);
    a.state = State.RUNNING;
    a.countdown = 0;
    a.startCount = a.players.size();

    List<UUID> list = new ArrayList<>(a.players);
    for (int i = 0; i < list.size(); i++) {
      Player p = Bukkit.getPlayer(list.get(i));
      if (p == null) continue;
      RoundControls.finishWaiting(p);
      resetPlayer(p);
      p.getInventory().setHeldItemSlot(0);
      giveJumpItem(p);
      stats.addGame(p.getUniqueId(), p.getName());
      p.teleport(spawnFor(a, i));
      p.sendTitle(color("&c&l跑！"), color("&f别让脚下的方块塌掉"), 5, 40, 10);
      p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 1.2f);
    }
    broadcast(a, P + "&a&l游戏开始！&f 别停下，脚下的方块会塌落！");
    a.tickTask = Bukkit.getScheduler().runTaskTimer(this, () -> tickGame(a), 1L, 1L);
  }

  private double eliminationHeight(Arena a) {
    return getConfig().getDouble("elimination-y." + a.id, a.spawn.getY() - 25.0);
  }

  private final java.util.Set<org.bukkit.block.Block> scheduled = new java.util.HashSet<>();

  private void tickGame(Arena a) {
    if (a.state != State.RUNNING) return;
    long now = System.currentTimeMillis();
    for (UUID id : new ArrayList<>(a.players)) {
      Player p = Bukkit.getPlayer(id);
      if (p == null) {
        a.players.remove(id);
        checkWin(a);
        continue;
      }

      double killY = eliminationHeight(a);
      if (p.getLocation().getY() < killY) {
        eliminate(a, p);
        continue;
      }

      Location loc = p.getLocation();
      Block below =
          loc.getWorld().getBlockAt(loc.getBlockX(), loc.getBlockY() - 1, loc.getBlockZ());
      if (below.getType().isAir() || !a.inRegion(below)) continue;

      if (loc.getY() - loc.getBlockY() > 0.6) continue;
      if (!scheduled.add(below)) continue;
      final Block target = below;
      Bukkit.getScheduler()
          .runTaskLater(
              this,
              () -> {
                scheduled.remove(target);
                if (a.state != State.RUNNING) return;
                if (!a.inRegion(target)) return;
                if (target.getType().isAir()) return;
                BlockData original = target.getBlockData();
                target.setBlockData(Material.AIR.createBlockData(), false);
                target
                    .getWorld()
                    .spawnParticle(
                        org.bukkit.Particle.BLOCK_DUST,
                        target.getLocation().add(0.5, 0.9, 0.5),
                        6,
                        0.2,
                        0.1,
                        0.2,
                        0.0,
                        original);
              },
              fallDelayTicks);
    }
  }

  private void eliminate(Arena a, Player p) {
    if (!a.players.remove(p.getUniqueId())) return;
    pendingRemove.remove(p.getUniqueId());
    jumpCooldown.remove(p.getUniqueId());
    stats.addDeath(p.getUniqueId(), p.getName());
    stats.resetStreak(p.getUniqueId(), p.getName());
    teleportLobby(p);
    resetPlayer(p);
    for (UUID id : a.players) {
      Player o = Bukkit.getPlayer(id);
      if (o != null) {
        o.playSound(o.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
        msg(o, P + "&c" + p.getName() + " &f掉入了虚空，剩余 &b" + a.players.size() + " &f人。");
      }
    }
    msg(p, P + "&c你掉入了虚空，已被淘汰。");
    checkWin(a);
  }

  private void checkWin(Arena a) {
    if (a.state != State.RUNNING) return;
    if (a.players.size() == 1) {
      Player winner = Bukkit.getPlayer(a.players.iterator().next());
      a.state = State.ENDING;
      if (a.tickTask != null) {
        try {
          a.tickTask.cancel();
        } catch (Throwable ignored) {
        }
        a.tickTask = null;
      }
      String name = winner != null ? winner.getName() : "未知玩家";
      int wins = 0;
      if (winner != null) {
        stats.addWin(winner.getUniqueId(), winner.getName());
        wins = stats.get(winner.getUniqueId()).wins;
      }
      for (Player op : Bukkit.getOnlinePlayers()) {
        if (!a.players.contains(op.getUniqueId())) continue;
        op.sendTitle(
            color("&6&l" + name + " &e&l获胜！"),
            color("&b累计 " + wins + " 胜 · 场地 5 秒后自动重置"),
            5,
            70,
            10);
      }
      for (Player op : Bukkit.getOnlinePlayers()) {
        if (!a.players.contains(op.getUniqueId())) continue;
        msg(op, P + "&6" + name + " &a赢得了本局天坑！&7(累计 " + wins + " 胜 · 场地将在 5 秒后自动重置)");
      }
      // Return the winner before the delayed reset to avoid falling.
      if (winner != null) {
        teleportLobby(winner);
        resetPlayer(winner);
        a.players.remove(winner.getUniqueId());
      }
      scheduleReset(a, 100L);
    } else if (a.players.isEmpty()) {
      a.state = State.ENDING;
      if (a.tickTask != null) {
        try {
          a.tickTask.cancel();
        } catch (Throwable ignored) {
        }
        a.tickTask = null;
      }
      scheduleReset(a, 60L);
    }
  }

  private void scheduleReset(Arena a, long delayTicks) {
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
                  for (UUID id : new ArrayList<>(a.players)) {
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) {
                      teleportLobby(p);
                      resetPlayer(p);
                    }
                  }
                  a.players.clear();
                  restoreArena(a);
                  a.state = State.WAITING;
                  a.resetTask = null;
                  RoundControls.results(a.round, "tntrun", a.id);
                  a.round = Set.of();
                  getLogger().info("天坑竞技场 " + a.id + " 已重置为等待状态");
                },
                delayTicks);
  }

  public void leaveArena(Player p, boolean silent) {
    Arena a = byPlayer(p);
    if (a == null) {
      if (!silent) msg(p, P + "&e你不在天坑游戏中。");
      return;
    }
    a.players.remove(p.getUniqueId());
    pendingRemove.remove(p.getUniqueId());
    jumpCooldown.remove(p.getUniqueId());
    if (a.state == State.RUNNING) {
      stats.addDeath(p.getUniqueId(), p.getName());
      stats.resetStreak(p.getUniqueId(), p.getName());
    }
    teleportLobby(p);
    resetPlayer(p);
    if (!silent) msg(p, P + "&a已退出天坑游戏。");
    if (a.state == State.STARTING && a.players.size() < minPlayers) {
      cancelCountdown(a);
      a.state = State.WAITING;
      broadcast(a, P + "&c人数不足，倒计时取消。");
    } else if (a.state == State.RUNNING) {
      checkWin(a);
    }
  }

  private void broadcast(Arena a, String text) {
    String s = color(text);
    for (UUID id : a.players) {
      Player p = Bukkit.getPlayer(id);
      if (p != null) p.sendMessage(s);
    }
  }

  @EventHandler
  public void onMove(PlayerMoveEvent e) {
    // Handle elimination in tickGame instead of using fall damage.
    Player p = e.getPlayer();
    Arena a = byPlayer(p);
    if (a == null || e.getTo() == null || e instanceof org.bukkit.event.player.PlayerTeleportEvent)
      return;
    if (a.state == State.WAITING || a.state == State.STARTING) {
      if (e.getTo().getY() < a.spawn.getY() - 1
          || !a.inRegion(e.getTo().clone().subtract(0, 1, 0).getBlock()))
        e.setTo(spawnFor(a, new ArrayList<>(a.players).indexOf(p.getUniqueId())));
      return;
    }
    if (a.state != State.RUNNING) return;
    if (e.getTo().getY() < eliminationHeight(a)) {
      // Defer teleportation by one tick to avoid rubber-banding.
      Bukkit.getScheduler()
          .runTask(
              this,
              () -> {
                if (a.players.contains(p.getUniqueId()) && a.state == State.RUNNING)
                  eliminate(a, p);
              });
    }
  }

  @EventHandler(ignoreCancelled = true)
  public void onDamage(EntityDamageEvent e) {
    if (!(e.getEntity() instanceof Player)) return;
    Player p = (Player) e.getEntity();
    if (byPlayer(p) != null) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void onBreak(BlockBreakEvent e) {
    if (byPlayer(e.getPlayer()) != null) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void onPlace(BlockPlaceEvent e) {
    if (byPlayer(e.getPlayer()) != null) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void onHunger(FoodLevelChangeEvent e) {
    if (e.getEntity() instanceof Player && byPlayer((Player) e.getEntity()) != null) {
      e.setCancelled(true);
      ((Player) e.getEntity()).setFoodLevel(20);
    }
  }

  @EventHandler
  public void onInteract(PlayerInteractEvent e) {
    Player p = e.getPlayer();
    Arena a = byPlayer(p);
    if (a == null) return;
    if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)
      return;

    ItemStack handItem = e.getItem();
    if (RoundControls.isExit(handItem)) {
      e.setCancelled(true);
      if (a.state == State.WAITING || a.state == State.STARTING) leaveArena(p, false);
      return;
    }
    if (!doubleJumpEnabled || a.state != State.RUNNING) return;
    ItemStack hand = e.getItem();
    if (hand == null || hand.getType() != Material.FEATHER) return;
    e.setCancelled(true);
    // Only while airborne.
    Block below = p.getLocation().subtract(0, 0.2, 0).getBlock();
    if (below != null && !below.getType().isAir() && p.isOnGround()) {
      msg(p, P + "&e需要先跳起来再右键使用二段跳。");
      return;
    }
    long now = System.currentTimeMillis();
    Long next = jumpCooldown.get(p.getUniqueId());
    if (next != null && next > now) {
      msg(p, P + "&e二段跳冷却中...");
      return;
    }
    jumpCooldown.put(p.getUniqueId(), now + doubleJumpCooldownSeconds * 1000L);
    Vector v = p.getVelocity();
    v.setY(doubleJumpPower);
    p.setVelocity(v);
    p.playSound(p.getLocation(), Sound.ENTITY_GHAST_SHOOT, 1f, 1.4f);
  }

  @EventHandler
  public void onQuit(PlayerQuitEvent e) {
    leaveArena(e.getPlayer(), true);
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
              if ((x.state == State.WAITING || x.state == State.STARTING)
                  && x.enabled
                  && !x.snapshot.isEmpty()
                  && x.players.size() < maxPlayers) {
                a = x;
                break;
              }
            }
            if (a == null) {
              msg(p, P + "&c没有可加入的天坑竞技场。");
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
          Arena current = byPlayer(p);
          if (current != null && current.state == State.RUNNING) {
            // Return both runners before the next network tick takes its movement baseline.
            // A synchronous teleport in the command handler can be compared to the arena.
            Bukkit.getScheduler().runTask(this, () -> {
              if (p.isOnline() && byPlayer(p) == current) leaveArena(p, false);
            });
          } else {
            leaveArena(p, false);
          }
          return true;
        }
      case "list":
        {
          sender.sendMessage(color("&b===== 萌新天坑竞技场 ====="));
          if (arenas.isEmpty()) sender.sendMessage(color("&7暂无竞技场"));
          for (Arena a : arenas.values()) {
            sender.sendMessage(
                color(
                    "&f- &b"
                        + a.id
                        + " &7("
                        + ChatColor.stripColor(color(a.mapName))
                        + ") &f状态: &a"
                        + a.state
                        + " &7玩家: "
                        + a.players.size()
                        + " &7启用: "
                        + (a.enabled ? "是" : "否")));
          }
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
            msg(sender, P + "&e用法: /tntrun stats <玩家>");
          }
          return true;
        }
      case "top":
        {
          String field = args.length >= 2 ? args[1].toLowerCase() : "wins";
          String fieldName = field.equals("games") ? "场次" : field.equals("streak") ? "最高连胜" : "胜场";
          List<Stats.Entry> top = stats.top(field, 10);
          sender.sendMessage(color("&b===== 萌新天坑排行榜（" + fieldName + "）====="));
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
                        + " 局 &7/ 连胜 &6"
                        + e.bestStreak));
          }
          return true;
        }
      default:
        break;
    }

    if (!sender.hasPermission("mxtnt.admin")) {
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
          msg(p, P + "&a已设置天坑大厅坐标。");
          return true;
        }
      case "create":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /tntrun create <id> [显示名]");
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
          a.mapName = args.length >= 3 ? args[2] : "&b" + id;
          a.worldName = p.getWorld().getName();
          a.spawn = p.getLocation().clone();
          a.enabled = false;
          arenas.put(id, a);
          saveArenas();
          msg(p, P + "&a已创建竞技场 &b" + id + "&a，出生点已设为当前位置。接着请设置 pos1/pos2 并 enable。");
          return true;
        }
      case "setspawn":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /tntrun setspawn <id>");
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
          a.spawn = ((Player) sender).getLocation().clone();
          a.spawn.setYaw(0f);
          a.spawn.setPitch(0f);
          saveArenas();
          msg(sender, P + "&a已更新出生点为当前位置。");
          return true;
        }
      case "setpos1":
      case "setpos2":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /tntrun " + sub + " <id>");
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
            msg(sender, P + "&e用法: /tntrun enable <id>");
            return true;
          }
          Arena a = arenas.get(args[1].toLowerCase());
          if (a == null) {
            msg(sender, P + "&c找不到竞技场。");
            return true;
          }
          if (a.spawn == null || a.pos1 == null || a.pos2 == null) {
            msg(sender, P + "&c请先设置 spawn / pos1 / pos2。");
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
          msg(sender, P + "&a竞技场 &b" + a.id + " &a已启用，共保存 " + a.snapshot.size() + " 个方块。");
          return true;
        }
      case "disable":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /tntrun disable <id>");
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
              teleportLobby(p);
              resetPlayer(p);
            }
          }
          a.players.clear();
          a.state = State.WAITING;
          saveArenas();
          msg(sender, P + "&a竞技场 &b" + a.id + " &a已停用。");
          return true;
        }
      case "del":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /tntrun del <id>");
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

  private void sendStats(CommandSender s, String name, Stats.Entry e) {
    int rate = e.games <= 0 ? 0 : (int) Math.round(e.wins * 100.0 / e.games);
    s.sendMessage(color("&b===== 萌新天坑战绩 · " + name + " ====="));
    s.sendMessage(
        color("&f胜场: &a" + e.wins + " &7| &f场次: &b" + e.games + " &7| &f胜率: &e" + rate + "%"));
    s.sendMessage(color("&f当前连胜: &6" + e.streak + " &7| &f最高连胜: &6" + e.bestStreak));
  }

  private void sendHelp(CommandSender s) {
    s.sendMessage(color("&b===== 萌新天坑（TNT 跑）====="));
    s.sendMessage(color("&f/tntrun join [竞技场] &7- 加入天坑游戏"));
    s.sendMessage(color("&f/tntrun leave &7- 退出当前游戏"));
    s.sendMessage(color("&f/tntrun list &7- 查看竞技场列表"));
    s.sendMessage(color("&f/tntrun stats [玩家] &7- 查看天坑战绩"));
    s.sendMessage(color("&f/tntrun top [wins|games|streak] &7- 查看排行榜"));
    s.sendMessage(
        color(
            "&7管理员: &f/tntrun setlobby | create <id> [名称] | setspawn <id> | setpos1 <id> | setpos2"
                + " <id> | enable <id> | disable <id> | del <id> | reload"));
  }

  private void msg(CommandSender s, String text) {
    s.sendMessage(color(text));
  }

  private String color(String s) {
    return ChatColor.translateAlternateColorCodes('&', s);
  }

  @EventHandler
  public void protectTools(org.bukkit.event.player.PlayerDropItemEvent e) {
    if (occupied(e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler
  public void protectExit(org.bukkit.event.inventory.InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player p) || !occupied(p)) return;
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
    for (ItemStack i : new ItemStack[] {e.getMainHandItem(), e.getOffHandItem()})
      if (i != null && i.getType() == Material.BARRIER) e.setCancelled(true);
  }

  public String lobbyStatus(String id) {
    Arena a = arenas.get(id);
    return a == null || !a.enabled
        ? ""
        : a.state.name() + "|" + a.players.size() + "|" + maxPlayers;
  }
}
