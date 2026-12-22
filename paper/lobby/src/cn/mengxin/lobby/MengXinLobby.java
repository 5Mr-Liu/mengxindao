package cn.mengxin.lobby;

import cn.mengxin.ui.GameUi;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;

/** Lobby menus, NPCs, rankings and world preloading. */
public final class MengXinLobby extends JavaPlugin implements Listener {

  private static final String P = "&b[萌新大厅] &f";
  private static final String UI_KEY = "mxlobby";
  private static final String META_NPC = "mxlobby_npc";
  private static final String META_HOLO = "mxlobby_holo";
  private static final String META_TOP = "mxlobby_top";
  private static final String META_JOIN_ITEM = "mxlobby_menu";

  private final Map<String, LobbyBox> boxes = new HashMap<>();

  private Economy economy;
  private boolean papiHooked;
  private MengXinPapi papi;

  final LobbyDirectory directory = new LobbyDirectory(this);
  private final LobbyRanks ranks = new LobbyRanks(this);
  private static final java.util.Set<String> ACTIONS = actions();

  private static java.util.Set<String> actions() {
    var result =
        new java.util.HashSet<>(
            java.util.Set.of(
                "is",
                "party",
                "is home",
                "pvp kit",
                "sw kit",
                "pvp join pvp1",
                "pvp join pvp2",
                "sw join sw1",
                "sw join sw2",
                "bw join mengxin1",
                "bw join mengxin2",
                "tntrun join tr1",
                "tntrun join tr2",
                "hg join hg1",
                "bingo join bingo1",
                "bingo spectate bingo1",
                "bingo stats",
                "bingo top",
                "pvp stats",
                "pvp top",
                "tntrun stats",
                "tntrun top",
                "sw stats",
                "sw top",
                "sw spectate sw1",
                "sw spectate sw2",
                "pvp spectate pvp1",
                "pvp spectate pvp2",
                "quick bw",
                "quick sw",
                "quick pvp",
                "quick tntrun",
                "ranks sw",
                "ranks bw",
                "ranks tnt",
                "ranks bingo",
                "ranks pvp",
                "bw stats",
                "credits"));
    for (String mode : List.of("bw", "sw", "bingo"))
      for (String room : LobbyDirectory.rooms(mode)) {
        result.add(mode + " join " + room);
        result.add(mode + " spectate " + room);
      }
    for (String group : LobbyDirectory.GROUPS.keySet()) result.add("quick " + group);
    return java.util.Set.copyOf(result);
  }

  boolean mayUse(Player p) {
    return p.isOnline()
        && inLobby(p)
        && fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p);
  }

  private void activate(Player p, String action) {
    if (!mayUse(p) || !ACTIONS.contains(action)) return;
    if (action.startsWith("ranks ")) {
      ranks.open(p, action.substring(6));
      return;
    }
    if (action.equals("credits")) {
      p.sendMessage(GameUi.color("&b&l地图署名 &fNetherGames  &7·  &eCC BY 4.0"));
      p.sendMessage(GameUi.color("&7新大厅与竞技地图由基岩版转换，调整了出生点、资源和场景。原图名与建造者见选图页及地图清单。"));
      p.sendMessage("§bhttps://github.com/NetherGamesMC/assets");
      p.sendMessage("§bhttps://creativecommons.org/licenses/by/4.0/");
      return;
    }
    if (action.startsWith("quick ")) {
      String group = action.substring(6);
      String mode = LobbyDirectory.mode(group);
      String id = directory.quick(group);
      if (id == null) {
        p.sendMessage(GameUi.color("&e当前没有可加入的房间，请稍后再试。"));
        openLobbyMenu(p, "mengxin_" + (mode.equals("tntrun") ? "tr" : mode));
        return;
      }
      action = mode + " join " + id;
    }
    if (!ACTIONS.contains(action)) return;
    queueTokens.remove(p.getUniqueId());
    if (action.startsWith("bw spectate ")) {
      watchBed(p, action.substring("bw spectate ".length()));
    } else if (action.startsWith("bw join ")) {
      long token = System.nanoTime();
      queueTokens.put(p.getUniqueId(), token);
      queueBed(p, action.substring(8), token, 0);
    } else p.performCommand(action);
  }

  private void watchBed(Player p, String id) {
    var api = Bukkit.getServicesManager().load(com.andrei1058.bedwars.api.BedWars.class);
    var arena = api == null ? null : api.getArenaUtil().getArenaByName(id);
    if (arena == null
        || !arena.getStatus().name().equalsIgnoreCase("playing")
        || !arena.isAllowSpectate()) {
      p.sendMessage(GameUi.color("&e开局后才能观战，左键地图可加入等待区。"));
      openLobbyMenu(p, "mengxin_bw");
      return;
    }
    if (api.getArenaUtil().getArenaByPlayer(p) != null) return;
    if (!arena.addSpectator(p, false, null)) p.sendMessage(GameUi.color("&e未能进入观战席，请稍后重试。"));
  }

  private ReadyRooms readyRooms;
  private MatchCombat combat;

  @Override
  public void onEnable() {
    readyRooms = new ReadyRooms(this);
    new MatchTeleports(this);
    combat = new MatchCombat(this);
    bags = new IslandInventory(this);
    Bukkit.getPluginManager().registerEvents(bags, this);
    Bukkit.getPluginManager().registerEvents(ranks, this);
    saveDefaultConfig();
    reloadConfig();
    loadBoxes();

    getServer().getPluginManager().registerEvents(this, this);
    getCommand("mxlobby").setExecutor(this);

    setupEconomy();
    if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
      papi = new MengXinPapi(this);
      if (papi.register()) {
        papiHooked = true;
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, papi::pollStats, 1L, 40L);
        getLogger().info("已注册 PlaceholderAPI 扩展 (mxlobby_*)");
      }
    }

    spawnAllNpcs();
    Bukkit.getScheduler().runTaskLater(this, this::cleanLegacySigns, 40L);
    Bukkit.getScheduler().runTaskTimer(this, directory::refresh, 1L, 20L);
    scheduleSidebar();
    scheduleHolograms();
    scheduleWorldPreload();
    getLogger().info("萌新大厅插件已启用（NPC/全息/侧边栏/Tab/菜单道具）");
  }

  private void scheduleWorldPreload() {
    List<String> worlds = getConfig().getStringList("preload-worlds");
    if (worlds.isEmpty()) return;
    // Delay world loading until the primary world and plugins are ready.
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              for (String name : worlds) {
                if (name == null || name.trim().isEmpty()) continue;
                String w = name.trim();
                try {
                  if (Bukkit.getWorld(w) != null) continue;
                  World world = Bukkit.createWorld(new org.bukkit.WorldCreator(w));
                  if (world != null) {
                    world.setKeepSpawnInMemory(true);
                    getLogger().info("已预加载世界 " + w + "（消除首次加入卡顿）");
                  }
                } catch (Throwable t) {
                  getLogger().warning("预加载世界 " + w + " 失败: " + t.getMessage());
                }
              }
            },
            200L);
  }

  @Override
  public void onDisable() {
    if (combat != null) combat.close();
    if (readyRooms != null) readyRooms.close();
    if (bags != null) bags.close();
    removeAllNpcs();
    if (papi != null) {
      try {
        papi.unregister();
      } catch (Throwable ignored) {
      }
    }
  }

  private void setupEconomy() {
    if (Bukkit.getPluginManager().getPlugin("Vault") == null) return;
    RegisteredServiceProvider<Economy> rsp =
        getServer().getServicesManager().getRegistration(Economy.class);
    if (rsp != null) economy = rsp.getProvider();
  }

  // ---------------------------------------------------------------------

  // ---------------------------------------------------------------------
  private static final class LobbyBox {
    final String name;
    final int minX, maxX, minZ, maxZ;

    LobbyBox(String name, int minX, int maxX, int minZ, int maxZ) {
      this.name = name;
      this.minX = minX;
      this.maxX = maxX;
      this.minZ = minZ;
      this.maxZ = maxZ;
    }

    boolean contains(int x, int z) {
      return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }
  }

  private void loadBoxes() {
    boxes.clear();
    if (getConfig().isConfigurationSection("arenas")) {
      for (String k : getConfig().getConfigurationSection("arenas").getKeys(false)) {
        String base = "arenas." + k + ".";
        String name = getConfig().getString(base + "name", k);
        int minX = getConfig().getInt(base + "min-x", Integer.MIN_VALUE);
        int maxX = getConfig().getInt(base + "max-x", Integer.MAX_VALUE);
        int minZ = getConfig().getInt(base + "min-z", Integer.MIN_VALUE);
        int maxZ = getConfig().getInt(base + "max-z", Integer.MAX_VALUE);
        boxes.put(k, new LobbyBox(name, minX, maxX, minZ, maxZ));
      }
    }
  }

  private boolean inArena(Player p) {
    Location loc = p.getLocation();
    for (LobbyBox b : boxes.values()) {
      if (b.contains(loc.getBlockX(), loc.getBlockZ())) return true;
    }
    return false;
  }

  boolean inLobby(Player p) {
    if (!p.isOnline() || !GameUi.current(p).isEmpty()) return false;
    if (inArena(p) || !GameUi.inHub(p)) return false;
    String w = p.getWorld().getName();
    return w.equalsIgnoreCase(getConfig().getString("lobby-world", "world"));
  }

  private boolean hasGameSidebar(Player p) {
    Scoreboard sb = p.getScoreboard();
    if (sb == null) return false;
    for (String k : new String[] {"mxpvp", "mxsw", "mxtnt", "mxbingo"}) {
      Objective o = sb.getObjective(k);
      if (o != null) return true;
    }
    return false;
  }

  // ---------------------------------------------------------------------

  // ---------------------------------------------------------------------
  private ItemStack menuItem() {
    ItemStack it = new ItemStack(Material.COMPASS);
    ItemMeta m = it.getItemMeta();
    if (m != null) {
      m.setDisplayName(GameUi.color("&b&l游戏导航  &8·  &f右键打开"));
      m.getPersistentDataContainer()
          .set(
              new org.bukkit.NamespacedKey(this, META_JOIN_ITEM),
              org.bukkit.persistence.PersistentDataType.BYTE,
              (byte) 1);
      m.setLore(List.of(GameUi.color("&7右键  &f选择玩法与地图"), GameUi.color("&7潜行右键  &f个人战绩与组队")));
      it.setItemMeta(m);
    }
    return it;
  }

  private boolean isMenuItem(ItemStack it) {
    if (it == null || it.getType() != Material.COMPASS || !it.hasItemMeta()) return false;
    ItemMeta meta = it.getItemMeta();
    return meta.getPersistentDataContainer()
            .has(
                new org.bukkit.NamespacedKey(this, META_JOIN_ITEM),
                org.bukkit.persistence.PersistentDataType.BYTE)
        || (meta.hasDisplayName() && meta.getDisplayName().contains("萌新小游戏大厅"));
  }

  // Only handle the actual IridiumSkyblock selection inventory, never a same-title chest.
  @EventHandler(priority = EventPriority.LOWEST)
  public void onIslandSelection(org.bukkit.event.inventory.InventoryClickEvent event) {
    if (!(event.getWhoClicked() instanceof Player p)) return;
    org.bukkit.inventory.Inventory top = event.getView().getTopInventory();
    if (!(top.getHolder() instanceof com.iridium.iridiumskyblock.gui.CreateGUI gui)) return;
    event.setCancelled(true);
    if (event.getRawSlot() < 0
        || event.getRawSlot() >= top.getSize()
        || !event.isLeftClick() && !event.isRightClick()) return;
    var entries =
        com.iridium.iridiumskyblock.IridiumSkyblock.getInstance().getSchematics().schematics;
    for (var e : entries.entrySet()) {
      if (e.getValue().item.slot != event.getRawSlot()) continue;
      if (!gui.getCompletableFuture().isDone()) {
        gui.selectSchematic(e.getKey());
        getLogger().info("空岛蓝图已选择 " + e.getKey());
      }
      Bukkit.getScheduler()
          .runTask(
              this,
              () -> {
                if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder() == gui)
                  p.closeInventory();
              });
      return;
    }
  }

  @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
  public void onGameLeave(org.bukkit.event.player.PlayerCommandPreprocessEvent e) {
    String cmd = e.getMessage().trim();
    if (cmd.equalsIgnoreCase("/hg leave")) {
      e.setMessage("/hg lobby");
      return;
    }
    String first =
        cmd.substring(1)
            .split(" ", 2)[0]
            .toLowerCase(java.util.Locale.ROOT)
            .replaceFirst("^.*:", "");
    if (first.equals("leave") && queueTokens.remove(e.getPlayer().getUniqueId()) != null) {
      e.setCancelled(true);
      e.getPlayer().sendMessage(GameUi.color("&a已取消等待。"));
      return;
    }
    if (first.equals("bw") || first.equals("hg") || first.equals("is"))
      queueTokens.remove(e.getPlayer().getUniqueId());
    if (java.util.Set.of("menu", "cd", "mengxin").contains(first) && !inLobby(e.getPlayer())) {
      e.setCancelled(true);
      e.getPlayer().sendMessage(GameUi.color("&e输入 &f/leave &e回到大厅再选择游戏。"));
      return;
    }
    String active = GameUi.current(e.getPlayer());
    if (!active.isEmpty()
        && java.util.Set.of(
                "bw", "bedwars", "hg", "hungergames", "menu", "cd", "mengxin", "is", "island")
            .contains(first)) {
      e.setCancelled(true);
      e.getPlayer().sendMessage(GameUi.color("&e请先输入 &f/" + active + " leave &e退出当前对局。"));
      return;
    }
    if (!java.util.Set.of("leave", "lobby", "hub", "spawn").contains(first)) return;
    if (!active.isEmpty()) {
      e.setMessage("/" + active + " leave");
      return;
    }
    if (LobbyDirectory.rooms("bw")
        .contains(e.getPlayer().getWorld().getName().toLowerCase(java.util.Locale.ROOT))) {
      e.setMessage("/bw leave");
      return;
    }
    Player p = e.getPlayer();
    if (p.getWorld().getName().equalsIgnoreCase("hg1")) {
      e.setMessage("/hg lobby");
      return;
    }
    for (String game : new String[] {"pvp", "sw", "tntrun", "bingo"}) {
      String key = game.equals("tntrun") ? "mxtnt" : "mx" + game;
      if (p.getScoreboard().getObjective(key) != null) {
        e.setMessage("/" + game + " leave");
        return;
      }
    }
  }

  void openLobbyMenu(Player p, String menu) {
    if (!inLobby(p) || !fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)) return;
    Bukkit.getScheduler()
        .runTask(
            this,
            () -> {
              if (p.isOnline()
                  && inLobby(p)
                  && fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)) {
                if (menu.equals("mengxin_bingo")) p.performCommand("bingo");
                else
                  Bukkit.dispatchCommand(
                      Bukkit.getConsoleSender(), "dm open " + menu + " " + p.getName());
              }
            });
  }

  private void giveJoinItem(Player p) {
    if (!inLobby(p) || !fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)) return;
    // Reserve hotbar slots 0, 4 and 8 for BedWars1058.
    int slot = Math.max(0, Math.min(8, getConfig().getInt("menu-item-slot", 2)));
    ItemStack old = p.getInventory().getItem(slot);
    if (old == null
        || old.getType().isAir()
        || (isMenuItem(old) && old.getItemMeta().getDisplayName().contains("萌新小游戏大厅")))
      p.getInventory().setItem(slot, menuItem());
    // Remove only BedWars' own titled shortcuts in the common lobby.
    for (int i : new int[] {0, 4, 8}) {
      ItemStack item = p.getInventory().getItem(i);
      if (item == null || !item.hasItemMeta() || !item.getItemMeta().hasDisplayName()) continue;
      if ((i == 0 && item.getType() == Material.PLAYER_HEAD)
          || (i == 4 && item.getType() == Material.CHEST)
          || (i == 8 && item.getType() == Material.RED_BED)) {
        String label =
            GameUi.strip(item.getItemMeta().getDisplayName()).toLowerCase(java.util.Locale.ROOT);
        if (label.matches(".*(战绩|统计|房间|游戏|大厅|退出|离开|选择|服务器|stats|selector|leave).*"))
          p.getInventory().setItem(i, null);
      }
    }
  }

  private void clearJoinItem(Player p) {
    int slot = Math.max(0, Math.min(8, getConfig().getInt("menu-item-slot", 2)));
    ItemStack it = p.getInventory().getItem(slot);
    if (isMenuItem(it)) {
      p.getInventory().setItem(slot, null);
    }
  }

  // ---------------------------------------------------------------------

  // ---------------------------------------------------------------------
  private void scheduleSidebar() {
    new BukkitRunnable() {
      @Override
      public void run() {
        for (Player p : Bukkit.getOnlinePlayers()) {
          if (!inLobby(p)) {
            // Remove the lobby sidebar when leaving the lobby.
            if (p.getScoreboard() != null && p.getScoreboard().getObjective(UI_KEY) != null) {
              GameUi.clearSidebar(p, UI_KEY);
            }
            continue;
          }
          if (hasGameSidebar(p)) continue;
          if (!fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)) continue;
          giveJoinItem(p);
          updateSidebar(p);
          updateTab(p);
        }
      }
    }.runTaskTimer(this, 20L, 20L);
  }

  private void updateSidebar(Player p) {
    if (!getConfig().getBoolean("display.sidebar", true)) return;
    int online = Bukkit.getOnlinePlayers().size();
    String bal = "";
    if (economy != null) {
      try {
        bal = formatMoney(economy.getBalance(p));
      } catch (Throwable ignored) {
      }
    }
    List<String> lines = new ArrayList<>();
    lines.add("&7在线  &a" + online + "&7/" + Bukkit.getMaxPlayers());
    if (!bal.isEmpty()) lines.add("&7金币  &6" + bal);
    lines.add("");
    lines.add("&c起床  " + directory.sidebar("bw"));
    lines.add("&a空岛  " + directory.sidebar("sw"));
    lines.add("&d宾果  " + directory.sidebar("bingo"));
    lines.add("");
    if (queueTokens.containsKey(p.getUniqueId())) {
      lines.add("&e地图重置中");
      lines.add("&7取消  &f/leave");
    } else {
      lines.add("&e选图  &f/menu");
      lines.add("&7潜行右键战绩");
    }
    GameUi.sidebar(p, UI_KEY, "&b&l萌新小游戏", lines);
  }

  private String formatMoney(double v) {
    if (Math.abs(v - Math.round(v)) < 0.001) return String.valueOf((long) v);
    return String.format("%.1f", v);
  }

  private void updateTab(Player p) {
    if (!getConfig().getBoolean("display.tab", true)) return;
    String header =
        GameUi.color(
            "\n  &b&l萌新小游戏  &8·  &f云庭大厅  \n&7在线 &a"
                + Bukkit.getOnlinePlayers().size()
                + " &8/ &f"
                + Bukkit.getMaxPlayers()
                + "\n");
    String footer = GameUi.color("\n&b/menu &7选择游戏     &b/party &7队伍\n&81.16.5  -  1.20.1\n");
    p.setPlayerListHeaderFooter(header, footer);
  }

  private void clearTab(Player p) {
    try {
      p.setPlayerListHeaderFooter("", "");
    } catch (Throwable ignored) {
    }
  }

  // ---------------------------------------------------------------------

  // ---------------------------------------------------------------------
  // Old servers saved four marker labels without plugin metadata. Match all
  // identifying properties so this migration never removes custom stands.
  private void cleanLegacySigns() {
    World w = Bukkit.getWorld(getConfig().getString("lobby-world", "world"));
    if (w == null) return;
    for (ArmorStand stand : w.getEntitiesByClass(ArmorStand.class)) {
      if (!stand.isMarker()
          || stand.isVisible()
          || !stand.isCustomNameVisible()
          || stand.getCustomName() == null
          || stand.hasMetadata(META_NPC)
          || stand.hasMetadata(META_HOLO)) continue;
      Location pos = stand.getLocation();
      if (Math.abs(pos.getZ() - 2.5) > .01) continue;
      String name = ChatColor.stripColor(stand.getCustomName());
      boolean label =
          Math.abs(pos.getY() - 101) < .01
              && ((name.equals("起床战争") && Math.abs(pos.getX() - .5) < .01)
                  || (name.equals("空岛战争") && Math.abs(pos.getX() + 2.5) < .01)
                  || (name.equals("更多玩法") && Math.abs(pos.getX() - 3.5) < .01));
      boolean oldOnline =
          Math.abs(pos.getX() - .5) < .01
              && Math.abs(pos.getY() - 103.1) < .01
              && name.matches("在线 [0-9]+ 人 · /menu 打开菜单");
      if (label || oldOnline) stand.remove();
    }
  }

  private void spawnAllNpcs() {
    removeAllNpcs();
    if (!getConfig().getBoolean("npc.enabled", true)) return;

    for (String key : getConfig().getConfigurationSection("npc.entries").getKeys(false)) {
      String base = "npc.entries." + key + ".";
      String world =
          getConfig().getString(base + "world", getConfig().getString("lobby-world", "world"));
      double x = getConfig().getDouble(base + "x");
      double y = getConfig().getDouble(base + "y");
      double z = getConfig().getDouble(base + "z");
      float yaw = (float) getConfig().getDouble(base + "yaw", 0);
      String name = getConfig().getString(base + "name", key);
      String cmd = getConfig().getString(base + "command", "menu");
      spawnNpc(world, x, y, z, yaw, name, cmd);
    }

    for (String key : getConfig().getConfigurationSection("holo.entries").getKeys(false)) {
      String base = "holo.entries." + key + ".";
      String world =
          getConfig().getString(base + "world", getConfig().getString("lobby-world", "world"));
      double x = getConfig().getDouble(base + "x");
      double y = getConfig().getDouble(base + "y");
      double z = getConfig().getDouble(base + "z");
      String text = getConfig().getString(base + "text", key);
      spawnHologram(world, x, y, z, text);
    }
  }

  private void spawnNpc(
      String world, double x, double y, double z, float yaw, String name, String cmd) {
    World w = Bukkit.getWorld(world);
    if (w == null) return;
    ArmorStand as =
        (ArmorStand) w.spawnEntity(new Location(w, x, y, z, yaw, 0), EntityType.ARMOR_STAND);
    as.setGravity(false);
    as.setVisible(true);
    as.setMarker(false);
    as.setArms(true);
    as.setBasePlate(false);
    as.setCollidable(false);
    as.setPersistent(false);
    int rgb =
        switch (cmd) {
          case "mengxin_bw" -> 0xd34750;
          case "mengxin_sw" -> 0x47bc66;
          case "mengxin_bingo" -> 0xae65eb;
          case "ranks" -> 0xf1b434;
          default -> 0x2ec8c2;
        };
    var gear = as.getEquipment();
    gear.setHelmet(
        new ItemStack(
            switch (cmd) {
              case "mengxin_bw" -> Material.IRON_HELMET;
              case "mengxin_sw" -> Material.TURTLE_HELMET;
              case "ranks" -> Material.GOLDEN_HELMET;
              case "mengxin_bingo" -> Material.PLAYER_HEAD;
              default -> Material.DIAMOND_HELMET;
            }));
    var coat = new ItemStack(Material.LEATHER_CHESTPLATE);
    var dye = (org.bukkit.inventory.meta.LeatherArmorMeta) coat.getItemMeta();
    dye.setColor(org.bukkit.Color.fromRGB(rgb));
    coat.setItemMeta(dye);
    gear.setChestplate(coat);
    gear.setLeggings(new ItemStack(Material.CHAINMAIL_LEGGINGS));
    gear.setBoots(new ItemStack(Material.IRON_BOOTS));
    gear.setItemInMainHand(
        new ItemStack(
            switch (cmd) {
              case "mengxin_bw" -> Material.RED_BED;
              case "mengxin_sw" -> Material.DIAMOND_SWORD;
              case "mengxin_bingo" -> Material.FILLED_MAP;
              case "ranks" -> Material.TOTEM_OF_UNDYING;
              default -> Material.COMPASS;
            }));
    gear.setItemInOffHand(
        new ItemStack(
            switch (cmd) {
              case "mengxin_bw" -> Material.SHIELD;
              case "mengxin_sw" -> Material.ENDER_PEARL;
              case "mengxin_bingo" -> Material.EMERALD;
              case "ranks" -> Material.GOLDEN_APPLE;
              default -> Material.BOOK;
            }));
    as.setRightArmPose(new org.bukkit.util.EulerAngle(-.92, 0, .12));
    as.setLeftArmPose(new org.bukkit.util.EulerAngle(-.43, 0, -.08));
    for (var slot : EquipmentSlot.values()) {
      as.addEquipmentLock(slot, ArmorStand.LockType.ADDING_OR_CHANGING);
      as.addEquipmentLock(slot, ArmorStand.LockType.REMOVING_OR_CHANGING);
    }
    as.setInvulnerable(true);
    as.setCustomNameVisible(true);
    as.setCustomName(GameUi.color(name));
    as.setMetadata(META_NPC, new FixedMetadataValue(this, cmd));
    as.setRemoveWhenFarAway(false);
  }

  private void spawnHologram(String world, double x, double y, double z, String text) {
    World w = Bukkit.getWorld(world);
    if (w == null) return;
    ArmorStand as = (ArmorStand) w.spawnEntity(new Location(w, x, y, z), EntityType.ARMOR_STAND);
    as.setGravity(false);
    as.setVisible(false);
    as.setMarker(true);
    as.setPersistent(false);
    as.setInvulnerable(true);
    as.setCustomNameVisible(true);
    as.setCustomName(holoText(text));
    as.setMetadata(META_HOLO, new FixedMetadataValue(this, text));
    as.setRemoveWhenFarAway(false);
  }

  private void spawnTopBoard(
      String world, double x, double y, double z, String title, List<String> body) {
    World w = Bukkit.getWorld(world);
    if (w == null) return;
    List<String> lines = new ArrayList<>();
    lines.add(title);
    lines.addAll(body);
    double yOff = 0;
    for (String line : lines) {
      ArmorStand as =
          (ArmorStand) w.spawnEntity(new Location(w, x, y + yOff, z), EntityType.ARMOR_STAND);
      as.setGravity(false);
      as.setVisible(false);
      as.setMarker(true);
      as.setPersistent(false);
      as.setInvulnerable(true);
      as.setCustomNameVisible(true);
      as.setCustomName(GameUi.color(line));
      as.setMetadata(META_TOP, new FixedMetadataValue(this, line));
      as.setRemoveWhenFarAway(false);
      yOff -= 0.28;
    }
  }

  private void removeAllNpcs() {
    for (World w : Bukkit.getWorlds()) {
      for (Entity e : w.getEntities()) {
        if (e instanceof ArmorStand) {
          if (e.hasMetadata(META_NPC) || e.hasMetadata(META_HOLO) || e.hasMetadata(META_TOP)) {
            e.remove();
          }
        }
      }
    }
  }

  private void scheduleHolograms() {
    new BukkitRunnable() {
      @Override
      public void run() {
        refreshHolograms();
      }
    }.runTaskTimer(this, 20L, 20L); // Update arena availability once a second.
  }

  private void refreshHolograms() {
    // Update hologram text in place.
    for (World w : Bukkit.getWorlds()) {
      if (!w.getName().equals(getConfig().getString("lobby-world", "world"))) continue;
      for (Entity e : w.getEntitiesByClass(ArmorStand.class)) {
        if (e.hasMetadata(META_HOLO)) {
          String text = e.getMetadata(META_HOLO).get(0).asString();

          if (text.contains("{pvp}"))
            text = text.replace("{pvp}", String.valueOf(arenaCount("MengXinPvP")));
          String next = holoText(text);
          if (!next.equals(e.getCustomName())) e.setCustomName(next);
        }
      }
    }
  }

  private String holoText(String label) {
    String s = label.replace("{online}", String.valueOf(Bukkit.getOnlinePlayers().size()));
    if (s.contains("{sw}")) s = s.replace("{sw}", String.valueOf(arenaCount("MengXinSkyWars")));
    if (s.contains("{tnt}")) s = s.replace("{tnt}", String.valueOf(arenaCount("MengXinTntRun")));
    if (s.contains("{room:") || s.contains("{sign:")) {
      for (String mode : List.of("bw", "sw", "bingo")) {
        String field = "{room:" + mode + "}";
        String sign = "{sign:" + mode + "}";
        if (s.contains(sign)) s = s.replace(sign, directory.sign(mode));
        if (s.contains(field)) s = s.replace(field, directory.summary(mode));
      }
    }
    return GameUi.color(s);
  }

  private int arenaCount(String game) {
    String mode =
        switch (game) {
          case "MengXinPvP" -> "pvp";
          case "MengXinSkyWars" -> "sw";
          default -> "tntrun";
        };
    return (int)
        Bukkit.getOnlinePlayers().stream().filter(p -> mode.equals(GameUi.current(p))).count();
  }

  // ---------------------------------------------------------------------

  // ---------------------------------------------------------------------
  private Location spawnPoint(Player p) {
    World w = p.getWorld();
    // Keep the vanilla 0.5 / 0.5 login tile free while another player authenticates.
    var occupants = w.getPlayers();
    for (double z : new double[] {-.35, -1.65, -2.95}) {
      for (double offset : new double[] {0, -1.35, 1.35, -2.7, 2.7, -4.05, 4.05}) {
        double x = .5 + offset;
        Location target =
            new Location(
                w, x, 100.0625, z, (float) Math.toDegrees(Math.atan2(offset, 5.5 - z)), -2);
        if (!target.getBlock().isPassable()
            || !target.getBlock().getRelative(0, 1, 0).isPassable()
            || !target.getBlock().getRelative(0, -1, 0).getType().isSolid()) continue;
        boolean free = true;
        for (Player other : occupants) {
          if (other == p) continue;
          Location at = other.getLocation();
          if (Math.abs(at.getX() - x) < 1.05
              && Math.abs(at.getZ() - z) < 1.05
              && Math.abs(at.getY() - 100) < 2) {
            free = false;
            break;
          }
        }
        if (free) return target;
      }
    }
    return new Location(w, .5, 100.0625, -.35, 0, -2);
  }

  private void hubSpawn(Player p) {
    p.setFallDistance(0);
    p.teleport(spawnPoint(p));
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void safeHub(org.bukkit.event.player.PlayerMoveEvent e) {
    if (e instanceof PlayerTeleportEvent || e.getTo() == null) return;
    Location from = e.getFrom(), to = e.getTo();
    if (to.getBlockY() >= 89 && Math.abs(to.getBlockX()) <= 140 && Math.abs(to.getBlockZ()) <= 140)
      return;
    if (Math.abs(from.getBlockX()) > 140
        || Math.abs(from.getBlockZ()) > 140
        || !from.getWorld().getName().equals("world")) return;
    Player p = e.getPlayer();
    if (!mayUse(p)) return;
    p.setFallDistance(0);
    e.setTo(spawnPoint(p));
  }

  @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
  public void protectHub(EntityDamageEvent e) {
    if (e.getEntity() instanceof Player p && GameUi.inHub(p) && GameUi.current(p).isEmpty()) {
      e.setCancelled(true);
      if (e.getCause() == EntityDamageEvent.DamageCause.VOID) hubSpawn(p);
    }
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onJoin(PlayerJoinEvent e) {
    final Player p = e.getPlayer();
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (p.isOnline()
                  && inLobby(p)
                  && fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)) {
                giveJoinItem(p);
                updateSidebar(p);
                updateTab(p);
              }
            },
            10L);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void loginHint(fr.xephi.authme.events.LoginEvent e) {
    final Player player = e.getPlayer();
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (!mayUse(player)) return;
              // Revalidate the current session and ticket after AuthMe restores inventories.
              if (Bukkit.getPlayer(player.getUniqueId()) != player) return;
              if (Bukkit.getPluginManager().isPluginEnabled("BedWars1058")) {
                var ticket = com.andrei1058.bedwars.arena.ReJoin.getPlayer(player);
                if (ticket != null && ticket.canReJoin()) {
                  var arena = ticket.getArena();
                  if (ticket.reJoin(player)) {
                    com.andrei1058.bedwars.sidebar.SidebarService.getInstance()
                        .handleReJoin(arena, player);
                    return;
                  }
                }
              }
              // The default hub faces +Z. Ignore teleports into active games and
              // Iridium worlds, even if the player joined one immediately after login.
              hubSpawn(player);
              giveJoinItem(player);
              int slot = Math.max(0, Math.min(8, getConfig().getInt("menu-item-slot", 2)));
              if (player.getInventory().getItemInMainHand().getType().isAir()
                  && isMenuItem(player.getInventory().getItem(slot)))
                player.getInventory().setHeldItemSlot(slot);
              player.sendMessage(GameUi.color("&b&l云庭大厅  &8·  &f右键指南针选图，潜行右键查看战绩。"));
              player.sendMessage(GameUi.color("&7左键瞄准前方向导，或走近后右键互动。 &e/hub &7回到广场"));
            },
            12L);
  }

  @EventHandler
  public void onQuit(PlayerQuitEvent e) {
    queueTokens.remove(e.getPlayer().getUniqueId());
    Player p = e.getPlayer();
    GameUi.clearSidebar(p, UI_KEY);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onRespawn(PlayerRespawnEvent e) {
    final Player p = e.getPlayer();
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (p.isOnline() && inLobby(p)) giveJoinItem(p);
            },
            5L);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onTeleport(PlayerTeleportEvent e) {
    if (e.isCancelled()) return;
    final Player p = e.getPlayer();
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (!p.isOnline()) return;
              if (inLobby(p)) {
                giveJoinItem(p);
              } else {
                clearJoinItem(p);
                GameUi.clearSidebar(p, UI_KEY);
              }
            },
            2L);
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void onWorldChange(PlayerChangedWorldEvent e) {
    final Player p = e.getPlayer();
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (!p.isOnline()) return;
              if (inLobby(p)) {
                giveJoinItem(p);
                clearTab(p);
                updateTab(p);
              } else {
                clearJoinItem(p);
                clearTab(p);
                GameUi.clearSidebar(p, UI_KEY);
              }
            },
            2L);
  }

  @EventHandler
  public void keepCompass(org.bukkit.event.player.PlayerDropItemEvent e) {
    if (isMenuItem(e.getItemDrop().getItemStack())) e.setCancelled(true);
  }

  @EventHandler
  public void compassClick(org.bukkit.event.inventory.InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player p) || !inLobby(p)) return;
    int key = e.getHotbarButton();
    if (isMenuItem(e.getCurrentItem())
        || isMenuItem(e.getCursor())
        || (key >= 0 && isMenuItem(p.getInventory().getItem(key)))) e.setCancelled(true);
  }

  @EventHandler
  public void compassSwap(org.bukkit.event.player.PlayerSwapHandItemsEvent e) {
    if (isMenuItem(e.getMainHandItem()) || isMenuItem(e.getOffHandItem())) e.setCancelled(true);
  }

  @EventHandler
  public void onInteract(PlayerInteractEvent e) {
    Player p = e.getPlayer();
    if (e.getHand() == EquipmentSlot.OFF_HAND) return;
    if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)
      return;
    ItemStack it = e.getItem();
    if (isMenuItem(it)) {
      e.setCancelled(true);
      openLobbyMenu(p, p.isSneaking() ? "mengxin_more" : "mengxin_main");
    }
  }

  @EventHandler
  public void onNpcInteract(PlayerInteractEntityEvent e) {
    Entity ent = e.getRightClicked();
    if (!(ent instanceof ArmorStand)) return;
    if (!ent.hasMetadata(META_NPC)) return;
    e.setCancelled(true);
    if (e.getHand() != EquipmentSlot.HAND) return;
    useNpc(e.getPlayer(), ent);
  }

  @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
  public void swingAtNpc(org.bukkit.event.player.PlayerAnimationEvent e) {
    Player p = e.getPlayer();
    if (e.getAnimationType() != org.bukkit.event.player.PlayerAnimationType.ARM_SWING
        || !GameUi.inHub(p)
        || !mayUse(p)) return;
    Location eye = p.getEyeLocation();
    var target =
        p.getWorld()
            .rayTrace(
                eye,
                eye.getDirection(),
                8.5,
                org.bukkit.FluidCollisionMode.NEVER,
                true,
                .12,
                ent -> ent instanceof ArmorStand && ent.hasMetadata(META_NPC));
    if (target != null && target.getHitEntity() != null) useNpc(p, target.getHitEntity());
  }

  private void useNpc(Player p, Entity ent) {
    if (!mayUse(p)) return;
    String clickKey = "mx_used_" + p.getUniqueId();
    if (ent.hasMetadata(clickKey)) return;
    ent.setMetadata(clickKey, new FixedMetadataValue(this, true));
    Bukkit.getScheduler().runTaskLater(this, () -> ent.removeMetadata(clickKey, this), 4L);
    String cmd = ent.getMetadata(META_NPC).get(0).asString();
    if ("ranks".equals(cmd))
      Bukkit.getScheduler().runTask(this, () -> ranks.open(p, p.isSneaking() ? "sw" : "bw"));
    else if ("menu".equals(cmd)) openLobbyMenu(p, "mengxin_main");
    else if ("mengxin_bw".equals(cmd)
        || "mengxin_more".equals(cmd)
        || "mengxin_sw".equals(cmd)
        || "mengxin_bingo".equals(cmd)) openLobbyMenu(p, cmd);
    else if (inLobby(p) && fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p))
      p.performCommand(cmd);
  }

  @EventHandler
  public void onNpcDamage(EntityDamageEvent e) {
    Entity ent = e.getEntity();
    if (ent instanceof ArmorStand
        && (ent.hasMetadata(META_NPC) || ent.hasMetadata(META_HOLO) || ent.hasMetadata(META_TOP))) {
      e.setCancelled(true);
    }
  }

  @EventHandler
  public void onNpcDamageBy(EntityDamageByEntityEvent e) {
    Entity ent = e.getEntity();
    if (ent instanceof ArmorStand
        && (ent.hasMetadata(META_NPC) || ent.hasMetadata(META_HOLO) || ent.hasMetadata(META_TOP))) {
      e.setCancelled(true);
    }
  }

  @EventHandler(priority = EventPriority.HIGH)
  public void onNpcInteractAt(PlayerInteractAtEntityEvent e) {
    Entity ent = e.getRightClicked();
    if (ent instanceof ArmorStand && ent.hasMetadata(META_NPC)) {
      e.setCancelled(true);
      onNpcInteract(e);
    }
  }

  // ---------------------------------------------------------------------

  // ---------------------------------------------------------------------
  @Override
  public boolean onCommand(CommandSender s, Command cmd, String label, String[] args) {
    if (cmd.getName().equalsIgnoreCase("mxplay")) {
      if (!(s instanceof Player p)
          || !inLobby(p)
          || !fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)) return true;
      String action = String.join(" ", args);
      if (!ACTIONS.contains(action)) return true;
      Bukkit.getScheduler().runTaskLater(this, () -> activate(p, action), 3L);
      return true;
    }
    if (cmd.getName().equalsIgnoreCase("lobby")) {
      if (s instanceof Player p && !bags.home(p)) {
        if (mayUse(p)) hubSpawn(p);
        else p.sendMessage("§e对局中可用 /leave 退出，大厅中输入 /menu 选择玩法。");
      }
      return true;
    }
    if (args.length == 0) {
      sendHelp(s);
      return true;
    }
    switch (args[0].toLowerCase()) {
      case "reload":
        if (!s.hasPermission("mxlobby.admin")) {
          s.sendMessage(GameUi.color(P + "&c无权限。"));
          return true;
        }
        reloadConfig();
        loadBoxes();
        spawnAllNpcs();
        refreshDisplay();
        s.sendMessage(GameUi.color(P + "&a配置已重载，NPC/全息已重建。"));
        return true;
      case "toggle":
        if (!s.hasPermission("mxlobby.admin")) {
          s.sendMessage(GameUi.color(P + "&c无权限。"));
          return true;
        }
        if (args.length != 2
            || !java.util.Set.of("npc", "sidebar", "tab")
                .contains(args[1].toLowerCase(java.util.Locale.ROOT))) {
          s.sendMessage(GameUi.color(P + "&7用法  /mxlobby toggle <npc|sidebar|tab>"));
          return true;
        }
        String target = args[1].toLowerCase(java.util.Locale.ROOT);
        String path = target.equals("npc") ? "npc.enabled" : "display." + target;
        boolean show = !getConfig().getBoolean(path, true);
        getConfig().set(path, show);
        saveConfig();
        if (target.equals("npc")) spawnAllNpcs();
        else refreshDisplay();
        s.sendMessage(GameUi.color(P + "&f" + target + (show ? " &a已开启" : " &e已关闭")));
        return true;
      default:
        sendHelp(s);
        return true;
    }
  }

  private void refreshDisplay() {
    for (Player p : Bukkit.getOnlinePlayers()) {
      if (!inLobby(p)
          || hasGameSidebar(p)
          || !fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)) continue;
      if (getConfig().getBoolean("display.sidebar", true)) updateSidebar(p);
      else GameUi.clearSidebar(p, UI_KEY);
      if (getConfig().getBoolean("display.tab", true)) updateTab(p);
      else clearTab(p);
    }
  }

  private void sendHelp(CommandSender s) {
    s.sendMessage(GameUi.color("&b===== 萌新大厅插件 ====="));
    s.sendMessage(GameUi.color("&f/mxlobby reload &7- 重载配置并重建 NPC"));
    s.sendMessage(GameUi.color("&7管理员  /mxlobby toggle <npc|sidebar|tab>"));
  }

  MengXinPapi getPapi() {
    return papi;
  }

  boolean isPapiHooked() {
    return papiHooked;
  }

  private final java.util.Map<java.util.UUID, Long> queueTokens = new java.util.HashMap<>();

  private void queueBed(Player p, String id, long token, int tick) {
    if (!p.isOnline()
        || !inLobby(p)
        || !fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)
        || queueTokens.getOrDefault(p.getUniqueId(), -1L) != token) {
      queueTokens.remove(p.getUniqueId(), token);
      return;
    }
    var api = Bukkit.getServicesManager().load(com.andrei1058.bedwars.api.BedWars.class);
    var arena = api == null ? null : api.getArenaUtil().getArenaByName(id);
    boolean ready =
        api != null
            ? arena != null
                && (arena.getStatus().name().equalsIgnoreCase("waiting")
                    || arena.getStatus().name().equalsIgnoreCase("starting"))
            : Bukkit.getWorld(id) != null;
    if (ready) {
      queueTokens.remove(p.getUniqueId());
      p.performCommand("bw join " + id);
      return;
    }
    if (arena != null && arena.getStatus().name().equalsIgnoreCase("playing")) {
      queueTokens.remove(p.getUniqueId());
      p.sendMessage(GameUi.color("&e这张地图已开局，右键可观战。"));
      openLobbyMenu(p, "mengxin_bw");
      return;
    }
    if (tick >= 40) {
      queueTokens.remove(p.getUniqueId());
      p.sendMessage(GameUi.color("&e场地尚未重置完成，请稍后从菜单重试。"));
      return;
    }
    if (tick == 0) p.sendMessage(GameUi.color("&e地图正在重置，准备好后自动入场。&f/leave &7取消等待"));
    Bukkit.getScheduler().runTaskLater(this, () -> queueBed(p, id, token, tick + 1), 10L);
  }

  private IslandInventory bags;
}
