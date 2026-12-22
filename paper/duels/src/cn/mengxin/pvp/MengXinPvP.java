package cn.mengxin.pvp;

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
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** A duel ends on defeat or disconnect. Restore the arena from its snapshot. */
public class MengXinPvP extends JavaPlugin implements Listener, CommandExecutor {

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
    public Location spawnA;
    public Location spawnB;
    public boolean enabled;
    public State state = State.WAITING;

    public final Set<UUID> players = new LinkedHashSet<>();
    private final Set<Arrow> duelArrows = new LinkedHashSet<>();
    public final Set<UUID> spectators = new LinkedHashSet<>();
    public BukkitTask countdownTask;
    public BukkitTask resetTask;
    public int countdown;

    public BossBar bossBar;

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

    public double killY() {
      double min = Double.MAX_VALUE;
      if (spawnA != null) min = Math.min(min, spawnA.getY());
      if (spawnB != null) min = Math.min(min, spawnB.getY());
      if (min == Double.MAX_VALUE) min = 100.0;
      return min - 25.0;
    }

    public UUID opponent(UUID id) {
      for (UUID x : players) if (!x.equals(id)) return x;
      return null;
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
  private File arenaFile;
  private File configFile;
  private YamlConfiguration arenaCfg;

  private Location lobby;
  private int countdownSeconds = 5;

  private Stats stats;
  private File kitsFile;
  private final Map<UUID, String> kits = new LinkedHashMap<>();
  private final Set<UUID> duelRespawns = new LinkedHashSet<>();
  private static final String KIT_TITLE = "&c&l萌新PVP · 选择套装";

  private static final String P = "&c[萌新PVP] &f";
  private static final String UI_KEY = "mxpvp";
  private static final String DUEL_BOW = "mengxin_pvp_duel_bow";

  @Override
  public void onEnable() {
    getDataFolder().mkdirs();
    configFile = new File(getDataFolder(), "config.yml");
    arenaFile = new File(getDataFolder(), "arenas.yml");
    saveDefaultConfig();
    loadConfig();
    stats = new Stats(new File(getDataFolder(), "stats.yml"));
    loadKits();
    loadArenas();
    for (Arena a : arenas.values()) if (a.enabled) restoreArena(a);
    getServer().getPluginManager().registerEvents(this, this);
    if (getCommand("pvp") != null) getCommand("pvp").setExecutor(this);
    Bukkit.getScheduler().runTaskTimer(this, this::updateUi, 20L, 10L);
    Bukkit.getScheduler().runTaskTimer(this, this::tickArrows, 1L, 1L);
    getLogger().info("萌新PVP已加载，竞技场数量: " + arenas.size());
  }

  @Override
  public void onDisable() {
    for (Arena a : arenas.values()) {
      cancelTasks(a);
      if (a.bossBar != null) a.bossBar.removeAll();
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

  private void cancelTasks(Arena a) {
    clearArrows(a);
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
    countdownSeconds = Math.max(2, c.getInt("countdown-seconds", 5));
    lobby = readLoc(c.getConfigurationSection("lobby"));
    if (lobby == null) {
      World w = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
      if (w != null) lobby = new Location(w, 0.5, 101.0, 0.5, 0f, 0f);
    }
  }

  private void loadArenas() {
    arenas.values().forEach(this::clearArrows);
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
      World w = Bukkit.getWorld(a.worldName);
      if (w == null) continue;
      a.pos1 = readLoc(s.getConfigurationSection("pos1"));
      a.pos2 = readLoc(s.getConfigurationSection("pos2"));
      a.spawnA = readLoc(s.getConfigurationSection("spawnA"));
      a.spawnB = readLoc(s.getConfigurationSection("spawnB"));
      if (a.pos1 != null) a.pos1.setWorld(w);
      if (a.pos2 != null) a.pos2.setWorld(w);
      if (a.spawnA != null) {
        a.spawnA.setWorld(w);
        a.spawnA.setYaw(-90f);
        a.spawnA.setPitch(0f);
      }
      if (a.spawnB != null) {
        a.spawnB.setWorld(w);
        a.spawnB.setYaw(90f);
        a.spawnB.setPitch(0f);
      }
      a.enabled = s.getBoolean("enabled", false);
      if (a.pos1 == null || a.pos2 == null || a.spawnA == null || a.spawnB == null) {
        getLogger().warning("竞技场 " + id + " 配置不完整，已跳过加载");
        continue;
      }
      loadSnapshot(a);
      if (a.enabled && !a.snapshot.isEmpty()) {
        a.state = State.WAITING;
      } else {
        a.enabled = false;
        a.state = State.WAITING;
        getLogger().warning("竞技场 " + id + " 未启用或缺少快照，暂不可用");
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
      writeLoc(arenaCfg, base + ".pos1", a.pos1);
      writeLoc(arenaCfg, base + ".pos2", a.pos2);
      writeLoc(arenaCfg, base + ".spawnA", a.spawnA);
      writeLoc(arenaCfg, base + ".spawnB", a.spawnB);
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
    if (volume > 400000) throw new IllegalArgumentException("选区过大(" + volume + " 方块)，请控制在 40 万以内");
    for (int x = x1; x <= x2; x++) {
      for (int y = y1; y <= y2; y++) {
        for (int z = z1; z <= z2; z++) {
          Block b = w.getBlockAt(x, y, z);
          if (b.getType().isAir()) continue;
          String data = b.getBlockData().getAsString();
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
      bw.write("# 萌新PVP场景快照\n");
      for (BlockSnap b : a.snapshot) bw.write(b.x + " " + b.y + " " + b.z + " " + b.data + "\n");
    } catch (Throwable t) {
      getLogger().warning("保存场景快照失败 " + a.id + ": " + t.getMessage());
    }
  }

  private void restoreArena(Arena a) {
    World w = Bukkit.getWorld(a.worldName);
    if (w == null || a.snapshot.isEmpty()) return;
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
    for (Arena a : arenas.values()) if (a.players.contains(p.getUniqueId())) return a;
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
    p.setGameMode(GameMode.SURVIVAL);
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
    if ("archer".equals(kit)) {
      p.getInventory().setItem(0, enchanted(Material.BOW, Enchantment.ARROW_DAMAGE, 1));
      p.getInventory().setItem(1, new ItemStack(Material.STONE_SWORD));
      p.getInventory().setItem(2, new ItemStack(Material.GOLDEN_APPLE, 1));
      p.getInventory().setItem(3, new ItemStack(Material.ARROW, 32));
      p.getInventory().setItem(8, new ItemStack(Material.COOKED_BEEF, 8));
      p.getInventory().setHelmet(new ItemStack(Material.CHAINMAIL_HELMET));
      p.getInventory().setChestplate(new ItemStack(Material.CHAINMAIL_CHESTPLATE));
      p.getInventory().setLeggings(new ItemStack(Material.CHAINMAIL_LEGGINGS));
      p.getInventory().setBoots(new ItemStack(Material.CHAINMAIL_BOOTS));
    } else if ("berserker".equals(kit)) {
      p.getInventory().setItem(0, enchanted(Material.IRON_AXE, Enchantment.DAMAGE_ALL, 1));
      p.getInventory().setItem(1, new ItemStack(Material.GOLDEN_APPLE, 2));
      p.getInventory().setItem(8, new ItemStack(Material.COOKED_BEEF, 8));
      p.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
      p.getInventory().setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
      p.getInventory().setLeggings(new ItemStack(Material.IRON_LEGGINGS));
      p.getInventory().setBoots(new ItemStack(Material.IRON_BOOTS));
    } else if ("guard".equals(kit)) {
      p.getInventory().setItem(0, new ItemStack(Material.IRON_AXE));
      p.getInventory().setItem(1, new ItemStack(Material.SHIELD));
      p.getInventory().setItem(2, new ItemStack(Material.GOLDEN_APPLE, 2));
      p.getInventory().setItem(8, new ItemStack(Material.COOKED_BEEF, 8));
      p.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
      p.getInventory().setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
      p.getInventory().setLeggings(new ItemStack(Material.IRON_LEGGINGS));
      p.getInventory().setBoots(new ItemStack(Material.IRON_BOOTS));
    } else {
      p.getInventory().setItem(0, new ItemStack(Material.IRON_SWORD));
      p.getInventory().setItem(1, new ItemStack(Material.BOW));
      p.getInventory().setItem(2, new ItemStack(Material.GOLDEN_APPLE, 2));
      p.getInventory().setItem(3, new ItemStack(Material.ARROW, 16));
      p.getInventory().setItem(8, new ItemStack(Material.COOKED_BEEF, 8));
      p.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
      p.getInventory().setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
      p.getInventory().setLeggings(new ItemStack(Material.IRON_LEGGINGS));
      p.getInventory().setBoots(new ItemStack(Material.IRON_BOOTS));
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
          String v = c.getString(k, "balanced");
          if (v != null
              && (v.equals("balanced")
                  || v.equals("archer")
                  || v.equals("berserker")
                  || v.equals("guard"))) {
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
    return kits.getOrDefault(p.getUniqueId(), "balanced");
  }

  private String kitLabel(String kit) {
    if ("archer".equals(kit)) return "&b弓箭大师";
    if ("berserker".equals(kit)) return "&c狂战士";
    if ("guard".equals(kit)) return "&9重装守卫";
    return "&a均衡铁装";
  }

  private void openKitGui(Player p) {
    Inventory inv = Bukkit.createInventory(null, 27, color(KIT_TITLE));
    inv.setItem(
        10,
        kitItem(
            Material.IRON_SWORD,
            "&a均衡铁装",
            new String[] {"&7铁剑 · 弓 · 16 箭 · 2 金苹果", "&7全套铁甲，攻守均衡"},
            "balanced",
            kitOf(p)));
    inv.setItem(
        12,
        kitItem(
            Material.BOW,
            "&b弓箭大师",
            new String[] {"&7附魔弓(力量 I) · 32 箭 · 石剑", "&7锁链甲 · 1 金苹果 · 远程压制"},
            "archer",
            kitOf(p)));
    inv.setItem(
        14,
        kitItem(
            Material.IRON_AXE,
            "&c狂战士",
            new String[] {"&7锋利铁斧(锋利 I) · 2 金苹果", "&7全套铁甲 · 近身猛攻，没有弓箭"},
            "berserker",
            kitOf(p)));
    inv.setItem(
        16,
        kitItem(
            Material.SHIELD,
            "&9重装守卫",
            new String[] {"&7铁斧 · 盾牌 · 2 金苹果", "&7全套铁甲 · 持盾格挡，稳守反击"},
            "guard",
            kitOf(p)));
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (!p.isOnline()) return;
              Arena current = byPlayer(p);
              if (current == null
                  || current.state == State.WAITING
                  || current.state == State.STARTING) p.openInventory(inv);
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
      msg(p, P + "&e你正在决斗中，无法观战。");
      return;
    }
    if (a.state != State.RUNNING) {
      msg(p, P + "&e该竞技场当前没有进行中的决斗。");
      return;
    }
    if (spectateArena(p) != null) {
      msg(p, P + "&e你已经在观战了，输入 &f/pvp leave &e退出观战。");
      return;
    }
    a.spectators.add(p.getUniqueId());
    resetPlayer(p);
    p.setGameMode(GameMode.SPECTATOR);
    Location center = a.spawnA.clone().add(a.spawnB.clone()).multiply(0.5);
    center.setY(Math.max(a.spawnA.getY(), a.spawnB.getY()) + 5);
    p.teleport(center);
    giveLeaveItem(p, 8);
    msg(p, P + "&a你正在观战 &c" + ChatColor.stripColor(color(a.mapName)) + "&a，输入 &f/pvp leave &a退出。");
  }

  private void leaveSpectate(Player p) {
    Arena a = spectateArena(p);
    if (a == null) return;
    a.spectators.remove(p.getUniqueId());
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

  // Sidebar and boss bar
  private void updateUi() {
    for (Arena a : arenas.values()) {
      String mapName = GameUi.strip(a.mapName);
      String barTitle;
      double progress;
      BarColor barColor;
      List<String> lines = new ArrayList<>();
      lines.add("&7地图: &f" + mapName);
      if (a.state == State.WAITING) {
        lines.add("&7状态: &a等待准备");
        lines.add("&7队列: &b" + a.players.size() + " &7/ &f2");
        lines.add("");
        lines.add("&7制式铁装 · 剑 · 弓 · 金苹果");
        lines.add("&7双方准备后 5 秒开战");
        lines.add("&7屏障右键 = 退出队列");
        barTitle = "&a等待双方准备 &f" + a.players.size() + "&7/&f2";
        progress = Math.min(1.0, a.players.size() / 2.0);
        barColor = BarColor.GREEN;
      } else if (a.state == State.STARTING) {
        lines.add("&7状态: &e准备中");
        lines.add("&7倒计时: &e" + Math.max(0, a.countdown) + " &7秒");
        lines.add("");
        lines.add("&7准备战斗！");
        lines.add("&7屏障右键 = 退出决斗");
        barTitle = "&e" + Math.max(0, a.countdown) + " 秒后开战";
        progress =
            countdownSeconds <= 0
                ? 1.0
                : Math.max(0.0, Math.min(1.0, a.countdown / (double) countdownSeconds));
        barColor = BarColor.YELLOW;
      } else if (a.state == State.RUNNING) {
        lines.add("&7状态: &c决斗中");
        lines.add("&7对手: &c" + opponentName(a, null));
        lines.add("");
        lines.add("&7击败对手即可获胜");
        lines.add("&7屏障右键 = 认输离场");
        barTitle = "&c决斗中 &f" + names(a) + " &7VS &f" + names2(a);
        progress = 1.0;
        barColor = BarColor.RED;
      } else {
        lines.add("&7状态: &6结算中");
        lines.add("&7决斗结束");
        lines.add("&7场地即将自动重置...");
        barTitle = "&6决斗结束 · 场地即将重置";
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
        if (a.state == State.RUNNING) {
          plines.set(2, "&7对手: &c" + opponentName(a, p.getUniqueId()));
        }
        Stats.Entry se = stats.get(id);
        plines.add("");
        plines.add("&7我的战绩: &e" + se.wins + " 胜 &7/ &f" + se.games + " 局");
        plines.add("&7K/D: &b" + kdText(se) + " &7| 连胜: &6" + se.streak);
        if (a.state == State.WAITING || a.state == State.STARTING) {
          plines.add("&7当前套装: " + kitLabel(kitOf(p)) + " &8(/pvp kit)");
        }
        GameUi.sidebar(p, UI_KEY, "&b&lPVP 竞技场", plines);
        bar.addPlayer(p);
      }
    }
  }

  private String opponentName(Arena a, UUID self) {
    for (UUID id : a.players) {
      if (self != null && id.equals(self)) continue;
      Player p = Bukkit.getPlayer(id);
      if (p != null) return p.getName();
    }
    return "-";
  }

  private String kdText(Stats.Entry e) {
    return e.deaths <= 0
        ? String.valueOf(e.kills)
        : String.format("%.1f", e.kills / (double) e.deaths);
  }

  private String names(Arena a) {
    for (UUID id : a.players) {
      Player p = Bukkit.getPlayer(id);
      if (p != null) return p.getName();
    }
    return "?";
  }

  private String names2(Arena a) {
    boolean first = true;
    for (UUID id : a.players) {
      if (first) {
        first = false;
        continue;
      }
      Player p = Bukkit.getPlayer(id);
      if (p != null) return p.getName();
    }
    return "?";
  }

  public void leaveArena(Player p, boolean silent) {
    Arena a = byPlayer(p);
    if (a == null) {
      if (!silent) msg(p, P + "&e你不在 PVP 竞技场中。");
      return;
    }
    if (a.state == State.RUNNING) {
      eliminate(a, p, "退出决斗");
    } else {
      a.players.remove(p.getUniqueId());
      p.closeInventory();
      resetPlayer(p);
      teleportLobby(p);
      if (!silent) msg(p, P + "&a你已退出决斗队列。");
      if (a.state == State.STARTING && a.players.size() < 2) {
        cancelTasks(a);
        a.state = State.WAITING;
        broadcast(a, P + "&c对手离开，决斗取消。");
      }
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
    if (!p.hasPermission("mxpvp.play")) {
      msg(p, P + "&c你没有权限加入。");
      return;
    }
    if (!a.enabled || a.snapshot.isEmpty()) {
      msg(p, P + "&c该竞技场尚未启用。");
      return;
    }
    if (byPlayer(p) != null) {
      msg(p, P + "&e你已经在 PVP 竞技场中了，输入 &f/pvp leave &e退出。");
      return;
    }
    if (a.state == State.RUNNING || a.state == State.ENDING) {
      msg(p, P + "&e该竞技场正在决斗中，请稍后再来。");
      return;
    }
    if (a.players.size() >= 2) {
      msg(p, P + "&e场上已满 2 人，请稍后再来。");
      return;
    }
    GameUi.clearSidebar(p, "mxlobby");
    a.players.add(p.getUniqueId());
    resetPlayer(p);
    giveLeaveItem(p, 8);
    p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.4f);
    openKitGui(p);
    if (a.players.size() < 2) {
      msg(
          p,
          P + "&a已进入 &b" + ChatColor.stripColor(color(a.mapName)) + " &a的决斗队列，等待对手加入... &7(1/2)");

      for (UUID id : a.players)
        if (!id.equals(p.getUniqueId())) {
          Player o = Bukkit.getPlayer(id);
          if (o != null) msg(o, P + "&a" + p.getName() + " 加入了决斗队列 &7(2/2)");
        }
    } else {
      for (UUID id : a.players) {
        Player o = Bukkit.getPlayer(id);
        if (o != null) msg(o, P + "&a" + p.getName() + " 加入了决斗，&e双方准备后开战！");
      }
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
    if (seconds == 0) startMatch(a);
  }

  private void startCountdown(Arena a) {
    if (Bukkit.getPluginManager().isPluginEnabled("MengXinLobby")) return;
    a.state = State.STARTING;
    a.countdown = countdownSeconds;
    for (UUID id : a.players) {
      Player p = Bukkit.getPlayer(id);
      if (p == null) continue;
      p.sendTitle(color("&e&l决斗即将开始"), color("&f" + countdownSeconds + " 秒后开战"), 0, 30, 10);
      p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
    }
    a.countdownTask =
        Bukkit.getScheduler()
            .runTaskTimer(
                this,
                () -> {
                  if (a.state != State.STARTING) {
                    cancelTasks(a);
                    return;
                  }
                  if (a.players.size() < 2) {
                    if (a.countdownTask != null) {
                      a.countdownTask.cancel();
                      a.countdownTask = null;
                    }
                    broadcast(a, P + "&c对手离开，决斗取消。");
                    a.state = State.WAITING;
                    return;
                  }
                  if (a.countdown <= 0) {
                    if (a.countdownTask != null) {
                      a.countdownTask.cancel();
                      a.countdownTask = null;
                    }
                    startMatch(a);
                    return;
                  }
                  for (UUID id : a.players) {
                    Player p = Bukkit.getPlayer(id);
                    if (p == null) continue;
                    p.sendTitle(color("&e&l" + a.countdown), color("&f准备战斗"), 0, 22, 2);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1f, 1f);
                  }
                  a.countdown--;
                },
                0L,
                20L);
  }

  private void startMatch(Arena a) {
    a.state = State.RUNNING;
    List<UUID> list = new ArrayList<>(a.players);
    Player p1 = Bukkit.getPlayer(list.get(0));
    Player p2 = Bukkit.getPlayer(list.get(1));
    Location[] spots = {a.spawnA, a.spawnB};
    Player[] players = {p1, p2};
    for (int i = 0; i < 2; i++) {
      Player p = players[i];
      if (p == null) continue;
      p.closeInventory();
      stats.addGame(p.getUniqueId(), p.getName());
      resetPlayer(p);
      giveKit(p);
      p.teleport(spots[i].clone());
      p.sendTitle(color("&c&l决斗开始！"), color("&f击败你的对手"), 5, 40, 10);
      p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 1.2f);
    }
    if (p1 != null && p2 != null) {
      p1.sendMessage(color(P + "&a对手：&c" + p2.getName()));
      p2.sendMessage(color(P + "&a对手：&c" + p1.getName()));
      for (Player p : Bukkit.getOnlinePlayers()) {
        if (!p.equals(p1) && !p.equals(p2)) {}
      }
      broadcast(a, color(P + "&e决斗开始：&c" + p1.getName() + " &7VS &b" + p2.getName()));
    } else {
      // A player disconnected during the countdown.
      checkWin(a);
    }
  }

  private void eliminate(Arena a, Player loser, String reason) {
    if (!a.players.contains(loser.getUniqueId())) return;
    UUID oppId = a.opponent(loser.getUniqueId());
    Player winner = oppId != null ? Bukkit.getPlayer(oppId) : null;
    a.state = State.ENDING;
    a.players.remove(loser.getUniqueId());
    int wins = 0;
    if (winner != null) {
      stats.addWin(winner.getUniqueId(), winner.getName());
      stats.addKill(winner.getUniqueId(), winner.getName());
      wins = stats.get(winner.getUniqueId()).wins;
    }
    stats.addDeath(loser.getUniqueId(), loser.getName());
    stats.resetStreak(loser.getUniqueId(), loser.getName());
    loser.sendMessage(color(P + "&c本次决斗已结束。"));
    broadcast(
        a,
        color(
            P
                + "&c"
                + loser.getName()
                + " "
                + reason
                + (winner != null
                    ? "，&e" + winner.getName() + " &f获胜！ &7(累计 " + wins + " 胜)"
                    : "")));
    if (winner != null) {
      winner.sendTitle(
          color("&a&l胜利！"), color("&e你击败了 " + loser.getName() + " · 累计 " + wins + " 胜"), 5, 60, 15);
      winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
    }
    if (duelRespawns.contains(loser.getUniqueId())) {
      // The client may have already respawned before this tick.
      Bukkit.getScheduler()
          .runTask(
              this,
              () -> {
                if (loser.isOnline()
                    && loser.isDead()
                    && duelRespawns.contains(loser.getUniqueId())) loser.spigot().respawn();
              });
    } else {
      resetPlayer(loser);
      teleportLobby(loser);
    }
    scheduleReset(a, 100L);
  }

  private void checkWin(Arena a) {
    if (a.state == State.ENDING) return;
    if (a.players.size() < 2) {
      Player winner = null;
      for (UUID id : a.players) winner = Bukkit.getPlayer(id);
      a.state = State.ENDING;
      if (winner != null) {
        stats.addWin(winner.getUniqueId(), winner.getName());
        int wins = stats.get(winner.getUniqueId()).wins;
        winner.sendTitle(color("&a&l胜利！"), color("&e对手已离开 · 累计 " + wins + " 胜"), 5, 60, 15);
        winner.playSound(winner.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        broadcast(a, color(P + "&e" + winner.getName() + " &f获胜（对手离开）！ &7(累计 " + wins + " 胜)"));
      }
      scheduleReset(a, 80L);
    }
  }

  private void scheduleReset(Arena a, long delayTicks) {
    clearArrows(a);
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
                  restoreArena(a);
                  a.state = State.WAITING;
                  broadcast(a, color(P + "&a决斗场已重置，可以再次挑战！&f(/pvp join " + a.id + ")"));
                  getLogger().info("PVP 竞技场 " + a.id + " 已重置为等待状态");
                },
                delayTicks);
  }

  private void broadcast(Arena a, String text) {
    for (UUID id : a.players) {
      Player p = Bukkit.getPlayer(id);
      if (p != null) p.sendMessage(color(text));
    }
  }

  private void broadcastAll(String text) {
    for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(text);
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onDeath(PlayerDeathEvent e) {
    if (byPlayer(e.getEntity()) != null) {
      e.getDrops().clear();
      e.setDroppedExp(0);
    }
    Player p = e.getEntity();
    Arena a = byPlayer(p);
    if (a == null || a.state != State.RUNNING) return;
    duelRespawns.add(p.getUniqueId());
    eliminate(a, p, "被击败");
  }

  // Only the death of a live duelist sets this flag. Avoid a second teleport
  // while the client is acknowledging its first respawn position.
  @EventHandler(priority = EventPriority.HIGHEST)
  public void onDuelRespawn(org.bukkit.event.player.PlayerRespawnEvent e) {
    Player p = e.getPlayer();
    if (!duelRespawns.remove(p.getUniqueId())) return;
    if (lobby != null && lobby.getWorld() != null) e.setRespawnLocation(lobby.clone());
    Bukkit.getScheduler()
        .runTask(
            this,
            () -> {
              if (!p.isOnline() || p.isDead() || occupied(p)) return;
              resetPlayer(p);
              GameUi.clearSidebar(p, UI_KEY);
            });
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onMove(PlayerMoveEvent e) {
    Player p = e.getPlayer();
    Arena a = byPlayer(p);
    if (a == null || a.state != State.RUNNING || e.getTo() == null) return;
    if (e.getTo().getY() < a.killY()) {
      eliminate(a, p, "掉出了竞技场");
    }
  }

  @EventHandler
  public void onQuit(PlayerQuitEvent e) {
    Player p = e.getPlayer();
    duelRespawns.remove(p.getUniqueId());
    if (spectateArena(p) != null) {
      spectateArena(p).spectators.remove(p.getUniqueId());
      return;
    }
    Arena a = byPlayer(p);
    if (a == null) return;
    if (a.state == State.RUNNING) {
      eliminate(a, p, "掉线");
    } else {
      a.players.remove(p.getUniqueId());
      if (a.state == State.STARTING && a.players.size() < 2) {
        cancelTasks(a);
        a.state = State.WAITING;
      }
    }
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onInventoryClick(InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player)) return;
    if (!e.getView().getTitle().equals(color(KIT_TITLE))) return;
    e.setCancelled(true);
    int slot = e.getRawSlot();
    if (slot != 10 && slot != 12 && slot != 14 && slot != 16) return;
    Player p = (Player) e.getWhoClicked();
    String kit =
        slot == 10 ? "balanced" : slot == 12 ? "archer" : slot == 14 ? "berserker" : "guard";
    kits.put(p.getUniqueId(), kit);
    saveKits();
    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 1f, 1.2f);
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (p.isOnline()) p.closeInventory();
              msg(p, P + "&a已选择套装：" + kitLabel(kit));
            },
            1L);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void onBreak(BlockBreakEvent e) {
    Arena a = arenaAt(e.getBlock());
    if (a != null && !e.getPlayer().isOp()) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void onPlace(BlockPlaceEvent e) {
    Arena a = arenaAt(e.getBlockPlaced());
    if (a != null && !e.getPlayer().isOp()) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onInteract(PlayerInteractEvent e) {
    Player p = e.getPlayer();
    if (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) {
      ItemStack hand = e.getItem();
      if (hand != null && hand.getType() == Material.BARRIER && byPlayer(p) != null) {
        e.setCancelled(true);
        leaveArena(p, false);
        return;
      }
    }
    if (e.getClickedBlock() == null) return;
    Arena a = arenaAt(e.getClickedBlock());
    if (a != null && !p.isOp()) {
      if (e.getAction() == Action.RIGHT_CLICK_BLOCK
          && e.getItem() != null
          && e.getItem().getType() == Material.BOW
          && duelist(a, p)) {
        // Protect the map, leaving the item decision (including an earlier DENY) alone.
        e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        return;
      }
      e.setCancelled(true);
    }
  }

  private boolean duelist(Arena a, Player p) {
    return a != null
        && a.state == State.RUNNING
        && a.has(p)
        && p.getGameMode() == GameMode.SURVIVAL
        && insideMatch(a, p);
  }

  // Tag the actual arrow before ProjectileLaunchEvent. Never override launch cancellation.
  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void onDuelShot(EntityShootBowEvent e) {
    if (!(e.getEntity() instanceof Player p)
        || e.getBow() == null
        || e.getBow().getType() != Material.BOW
        || !(e.getProjectile() instanceof Arrow arrow)
        || !p.equals(arrow.getShooter())) return;
    Arena a = byPlayer(p);
    if (!duelist(a, p) || !insideMatch(a, arrow)) return;
    arrow.setMetadata(DUEL_BOW, new FixedMetadataValue(this, a.id));
    a.duelArrows.add(arrow);
  }

  private void discardArrow(Arrow arrow) {
    arrow.removeMetadata(DUEL_BOW, this);
    if (arrow.isValid()) arrow.remove();
  }

  private void clearArrows(Arena a) {
    a.duelArrows.forEach(this::discardArrow);
    a.duelArrows.clear();
  }

  private void tickArrows() {
    for (Arena a : arenas.values()) {
      if (a.duelArrows.isEmpty()) continue;
      a.duelArrows.removeIf(
          arrow -> {
            if (arrow.isValid() && a.state == State.RUNNING && insideMatch(a, arrow)) return false;
            discardArrow(arrow);
            return true;
          });
    }
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onExplode(EntityExplodeEvent e) {
    e.blockList().removeIf(b -> arenaAt(b) != null);
  }

  // BedWars protects its lobby world. Only allow combat inside this particular live arena.
  private boolean insideMatch(Arena a, org.bukkit.entity.Entity p) {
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
    // A fast arrow can reach a target past the edge before the next server tick.
    if (e instanceof EntityDamageByEntityEvent hit
        && hit.getDamager() instanceof Arrow arrow
        && arrow.hasMetadata(DUEL_BOW)) {
      if (!(arrow.getShooter() instanceof Player shooter)
          || !(hit.getEntity() instanceof Player victim)) {
        e.setCancelled(true);
        return;
      }
      Arena match = byPlayer(shooter);
      if (!duelist(match, shooter)
          || !duelist(match, victim)
          || !match.duelArrows.contains(arrow)) {
        e.setCancelled(true);
        return;
      }
    }
    if (!(e.getEntity() instanceof Player target)) return;
    if (spectateArena(target) != null) {
      e.setCancelled(true);
      return;
    }
    Arena a = byPlayer(target);
    if (a == null) return;
    if (a.state != State.RUNNING) {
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
                && attacker.getGameMode() == GameMode.SURVIVAL
                && target.getGameMode() == GameMode.SURVIVAL;
        e.setCancelled(!valid);
      }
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
                  && x.players.size() < 2) {
                a = x;
                break;
              }
            }
            if (a == null) {
              msg(p, P + "&c当前没有可加入的 PVP 竞技场。");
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
              msg(p, P + "&c当前没有进行中的决斗可观看。");
              return true;
            }
          }
          spectate(p, a);
          return true;
        }
      case "list":
        {
          sender.sendMessage(color("&c===== 萌新PVP竞技场 ====="));
          if (arenas.isEmpty()) sender.sendMessage(color("&7暂无竞技场"));
          for (Arena a : arenas.values()) {
            sender.sendMessage(
                color(
                    "&f- &c"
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
            msg(sender, P + "&e用法: /pvp stats <玩家>");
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
          sender.sendMessage(color("&c===== 萌新PVP排行榜（" + fieldName + "）====="));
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
    if (!sender.hasPermission("mxpvp.admin")) {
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
          msg(p, P + "&a已设置 PVP 大厅坐标。");
          return true;
        }
      case "create":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /pvp create <id> [显示名]");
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
          a.mapName = args.length >= 3 ? args[2] : "&c" + id;
          a.worldName = p.getWorld().getName();
          a.enabled = false;
          arenas.put(id, a);
          saveArenas();
          msg(p, P + "&a已创建竞技场 &c" + id + "&a。请依次设置 spawnA/spawnB、pos1/pos2 后 enable。");
          return true;
        }
      case "setspawn1":
      case "setspawn2":
      case "setspawn":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /pvp " + sub + " <id>");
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
          boolean second = sub.equals("setspawn2");
          Location loc = ((Player) sender).getLocation().clone();
          loc.setYaw(second ? 180f : 0f);
          loc.setPitch(0f);
          if (second) a.spawnB = loc;
          else a.spawnA = loc;
          saveArenas();
          msg(
              sender,
              P
                  + "&a已设置 "
                  + (second ? "蓝方出生点(spawnB)" : "红方出生点(spawnA)")
                  + "：("
                  + loc.getBlockX()
                  + ", "
                  + loc.getBlockY()
                  + ", "
                  + loc.getBlockZ()
                  + ")");
          return true;
        }
      case "setpos1":
      case "setpos2":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /pvp " + sub + " <id>");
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
            msg(sender, P + "&e用法: /pvp enable <id>");
            return true;
          }
          Arena a = arenas.get(args[1].toLowerCase());
          if (a == null) {
            msg(sender, P + "&c找不到竞技场。");
            return true;
          }
          if (a.pos1 == null || a.pos2 == null || a.spawnA == null || a.spawnB == null) {
            msg(sender, P + "&c请先设置 spawnA / spawnB / pos1 / pos2。");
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
          msg(sender, P + "&a竞技场 &c" + a.id + " &a已启用，共保存 " + a.snapshot.size() + " 个方块。");
          return true;
        }
      case "disable":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /pvp disable <id>");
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
          a.state = State.WAITING;
          saveArenas();
          msg(sender, P + "&a竞技场 &c" + a.id + " &a已停用。");
          return true;
        }
      case "del":
        {
          if (args.length < 2) {
            msg(sender, P + "&e用法: /pvp del <id>");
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
    double kd = e.deaths <= 0 ? e.kills : Math.round(e.kills * 10.0 / e.deaths) / 10.0;
    s.sendMessage(color("&c===== 萌新PVP战绩 · " + name + " ====="));
    s.sendMessage(
        color("&f胜场: &a" + e.wins + " &7| &f场次: &b" + e.games + " &7| &f胜率: &e" + rate + "%"));
    s.sendMessage(color("&f击杀: &c" + e.kills + " &7| &f死亡: &7" + e.deaths + " &7| &fK/D: &b" + kd));
    s.sendMessage(color("&f当前连胜: &6" + e.streak + " &7| &f最高连胜: &6" + e.bestStreak));
  }

  private void sendHelp(CommandSender s) {
    s.sendMessage(color("&c===== 萌新 PVP 竞技场（1v1 决斗）====="));
    s.sendMessage(color("&f/pvp join [竞技场] &7- 加入决斗队列，双方准备后 5 秒开战"));
    s.sendMessage(color("&f/pvp kit &7- 选择套装（均衡铁装 / 弓箭大师 / 狂战士 / 重装守卫）"));
    s.sendMessage(color("&f/pvp spectate [竞技场] &7- 观战进行中的决斗"));
    s.sendMessage(color("&f/pvp leave &7- 退出队列 / 认输离场 / 退出观战"));
    s.sendMessage(color("&f/pvp list &7- 查看竞技场列表"));
    s.sendMessage(color("&f/pvp stats [玩家] &7- 查看决斗战绩"));
    s.sendMessage(color("&f/pvp top [wins|kills|games|kd|streak] &7- 查看排行榜"));
    s.sendMessage(
        color(
            "&7管理员: &f/pvp setlobby | create <id> [名称] | setspawn1 <id> | setspawn2 <id> | setpos1 <id> | setpos2 <id> | enable <id> | disable <id> | del <id> | reload"));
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
    return a == null || !a.enabled ? "" : a.state.name() + "|" + a.players.size() + "|" + 2;
  }
}
