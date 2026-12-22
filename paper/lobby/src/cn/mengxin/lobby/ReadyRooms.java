package cn.mengxin.lobby;

import com.andrei1058.bedwars.api.BedWars;
import com.andrei1058.bedwars.api.arena.GameState;
import com.andrei1058.bedwars.api.arena.IArena;
import java.util.*;
import me.aymanisam.hungergames.HungerGames;
import me.aymanisam.hungergames.handlers.SetSpawnHandler;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

final class ReadyRooms implements Listener {
  private final MengXinLobby owner;
  private final NamespacedKey button;
  private final Map<String, Session> sessions = new HashMap<>();
  private final Map<UUID, Session> users = new HashMap<>();
  private final Map<UUID, Long> clicks = new HashMap<>();
  private final Set<String> warned = new HashSet<>();
  private long tick;

  private record Room(
      String id, String label, String cmd, int cap, Set<UUID> ids, IArena bed, Plugin game) {}

  private static final class Session {
    final Room room;
    final ReadyClock clock;
    Object task;
    long retry;
    final Set<UUID> welcomed = new HashSet<>(), shown = new HashSet<>();

    Session(Room r) {
      room = r;
      clock = new ReadyClock(r.cap);
    }
  }

  private static final class Panel implements InventoryHolder {
    final Session session;
    final Inventory inv;
    String title;

    static String title(Session s) {
      var c = s.clock;
      int n = c.joined.size();
      return "§8"
          + s.room.label
          + "  §1"
          + n
          + "/"
          + c.cap
          + "  §8就绪 §2"
          + c.ready.size()
          + "/"
          + n;
    }

    Panel(Session s) {
      session = s;
      title = title(s);
      inv = Bukkit.createInventory(this, 54, title);
    }

    @Override
    public Inventory getInventory() {
      return inv;
    }
  }

  ReadyRooms(MengXinLobby owner) {
    this.owner = owner;
    button = new NamespacedKey(owner, "waiting");
    Bukkit.getPluginManager().registerEvents(this, owner);
    for (String name : List.of("mxready", "mxroom"))
      owner
          .getCommand(name)
          .setExecutor(
              (sender, cmd, l, args) -> {
                if (sender instanceof Player p)
                  act(p, name.equals("mxready") ? "ready" : "menu", null);
                return true;
              });
    Bukkit.getScheduler().runTaskTimer(owner, this::pulse, 1L, 1L);
  }

  private Room read(String id) throws ReflectiveOperationException {
    if (id.startsWith("bw") || id.startsWith("mengxin")) {
      var api = Bukkit.getServicesManager().load(BedWars.class);
      if (api == null) return null;
      var a = api.getArenaUtil().getArenaByName(id);
      if (a == null
          || (a.getStatus() != GameState.waiting && a.getStatus() != GameState.starting)
          || a.getPlayers().isEmpty()) return null;
      Set<UUID> ids = new LinkedHashSet<>();
      for (Player p : a.getPlayers()) if (p.isOnline()) ids.add(p.getUniqueId());
      boolean duel = id.startsWith("mengxin"), eight = id.startsWith("bw8");
      return new Room(
          id, duel ? "起床单挑" : eight ? "起床八队" : "起床四队", "bw", a.getMaxPlayers(), ids, a, null);
    }
    if (id.equals("hg1")) {
      if (!Bukkit.getPluginManager().isPluginEnabled("HungerGames")
          || HungerGames.isGameStartingOrStarted(id)) return null;
      var w = Bukkit.getWorld(id);
      var map = SetSpawnHandler.spawnPointMap.get(id);
      if (w == null || map == null || map.isEmpty()) return null;
      Set<UUID> ids = new LinkedHashSet<>();
      for (Player p : map.values())
        if (p != null && p.isOnline() && p.getWorld() == w && p.getGameMode() != GameMode.SPECTATOR)
          ids.add(p.getUniqueId());
      return new Room(id, "饥饿游戏", "hg", 6, ids, null, null);
    }
    boolean sw = id.startsWith("sw"), pvp = id.startsWith("pvp");
    var g =
        Bukkit.getPluginManager()
            .getPlugin(sw ? "MengXinSkyWars" : pvp ? "MengXinPvP" : "MengXinTntRun");
    if (g == null || !g.isEnabled()) return null;
    Object raw = g.getClass().getMethod("waitingPlayers", String.class).invoke(g, id);
    if (!(raw instanceof List<?> list) || list.isEmpty()) return null;
    Set<UUID> ids = new LinkedHashSet<>();
    for (Object u : list) if (u instanceof UUID uid && Bukkit.getPlayer(uid) != null) ids.add(uid);
    String[] values =
        ((String) g.getClass().getMethod("lobbyStatus", String.class).invoke(g, id)).split("[|]");
    return new Room(
        id,
        sw ? "空岛战争" : pvp ? "竞技决斗" : "TNT 跑酷",
        sw ? "sw" : pvp ? "pvp" : "tntrun",
        Math.min(Bukkit.getMaxPlayers(), Integer.parseInt(values[2])),
        ids,
        null,
        g);
  }

  private void pulse() {
    tick++;
    if (tick % 5 != 0) return;
    for (String mode : List.of("bw", "sw", "pvp", "tntrun", "hg"))
      for (String id : LobbyDirectory.rooms(mode)) {
        try {
          refresh(id);
        } catch (Exception | LinkageError e) {
          if (warned.add(id))
            owner.getLogger().log(java.util.logging.Level.SEVERE, "准备大厅同步失败 " + id, e);
        }
      }
  }

  private void refresh(String id) throws ReflectiveOperationException {
    Room r = read(id);
    Session s = sessions.get(id);
    if (s != null
        && (r == null || r.ids.isEmpty() || s.room.bed != r.bed || s.room.game != r.game)) {
      finish(s);
      s = null;
    }
    if (r == null || r.ids.isEmpty()) return;
    if (s == null) {
      s = new Session(r);
      sessions.put(id, s);
    }
    ReadyClock c = s.clock;
    boolean changed = !c.joined.keySet().equals(r.ids);
    boolean departed = !r.ids.containsAll(c.joined.keySet());
    if (changed)
      for (UUID uid : new ArrayList<>(c.joined.keySet())) if (!r.ids.contains(uid)) remove(s, uid);
    int before = c.seconds;
    c.sync(r.ids, tick);
    int left = c.seconds;
    boolean redraw = changed || before != left || tick % 10 == 0;
    if (departed) tell(s, "§e有人离开，已取消倒计时。请按当前阵容重新准备。");
    else if (left < 0 && before >= 0) tell(s, "§e倒计时已取消，等所有人准备好后重新计时。");
    if (left >= 0 && (before < 0 || left < before - 1 || left > before)) {
      tell(s, "§a全员已准备" + " §f· §e" + left + " 秒后开局");
      owner
          .getLogger()
          .info(
              "准备大厅 "
                  + id
                  + " "
                  + r.ids.size()
                  + "/"
                  + r.cap
                  + " 就绪 "
                  + c.ready.size()
                  + " 剩余 "
                  + left
                  + "s");
    }
    if (r.bed != null) {
      var a = r.bed;
      if (left < 0) {
        if (a.getStatus() == GameState.starting) a.changeStatus(GameState.waiting);
        s.task = null;
      } else {
        if (a.getStatus() == GameState.waiting) a.changeStatus(GameState.starting);
        var task = a.getStartingTask();
        if (task != null) {
          // The native task decrements after displaying each number. A zero after displaying 1 is
          // normal.
          if (s.task != task
              || task.getCountdown() > left
              || left > before
              || task.getCountdown() < left - 1) task.setCountdown(left);
          s.task = task;
        }
      }
    } else if (r.game != null && (changed || left != before || left == 0)) {
      if (left == 0) for (UUID uid : r.ids) clean(Bukkit.getPlayer(uid), s);
      r.game.getClass().getMethod("waitingTime", String.class, int.class).invoke(r.game, id, left);
      if (left == 0) {
        finish(s);
        return;
      }
    } else if (r.cmd.equals("hg") && left == 0 && tick >= s.retry) {
      s.retry = tick + 100;
      for (UUID uid : r.ids) clean(Bukkit.getPlayer(uid), s);
      // HG re-enables PvP at the end of its configured grace period, but a
      // newly loaded arena can still have PvP enabled on the first game.
      World world = Bukkit.getWorld("hg1");
      if (world == null) return;
      boolean prior = world.getPVP();
      world.setPVP(false);
      try {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "hg start hg1");
      } finally {
        if (!HungerGames.isGameStartingOrStarted("hg1")) world.setPVP(prior);
      }
      if (HungerGames.isGameStartingOrStarted("hg1")) {
        finish(s);
        return;
      }
    }
    for (UUID uid : r.ids) {
      Player p = Bukkit.getPlayer(uid);
      if (p == null) continue;
      users.put(uid, s);
      if (tick - c.joined.get(uid) >= 10 && s.welcomed.add(uid)) {
        p.sendMessage(
            "§b"
                + r.label
                + " §8┃ §f至少 2 人，全员准备后 5 秒开局。 §a/ready §7准备或取消  §b/mxroom §7房间  §c/leave §7退出");
      }
      if (left < 0
          && s.welcomed.contains(uid)
          && !s.shown.contains(uid)
          && p.getOpenInventory().getType() == InventoryType.CRAFTING) {
        s.shown.add(uid);
        open(p, s);
      }
      if (redraw) draw(p, s);
      if (left > 0 && left <= 5 && left != before && r.bed == null) {
        p.sendTitle("§e§l" + left, "§f" + r.label + "  §7·  §b即将开始", 0, 22, 3);
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, .7f, 1.25f);
      }
    }
  }

  private void tell(Session s, String message) {
    for (UUID uid : s.clock.joined.keySet()) {
      Player p = Bukkit.getPlayer(uid);
      if (p != null) p.sendMessage("§b" + s.room.label + " §8┃ " + message);
    }
  }

  private void finish(Session s) {
    sessions.remove(s.room.id, s);
    for (UUID uid : new ArrayList<>(s.clock.joined.keySet())) remove(s, uid);
  }

  private void remove(Session s, UUID uid) {
    s.welcomed.remove(uid);
    s.shown.remove(uid);
    if (users.remove(uid, s)) {
      clicks.remove(uid);
      clean(Bukkit.getPlayer(uid), s);
    }
  }

  void close() {
    for (Session s : new ArrayList<>(sessions.values())) finish(s);
  }

  private void clean(Player p, Session s) {
    if (p == null) return;
    if (p.getOpenInventory().getTopInventory().getHolder() instanceof Panel panel
        && panel.session == s) p.closeInventory();
    strip(p);
  }

  private void strip(Player p) {
    var v = p.getInventory();
    for (int i = 0; i < v.getSize(); i++) if (key(v.getItem(i)) != null) v.setItem(i, null);
    if (key(p.getItemOnCursor()) != null) p.setItemOnCursor(null);
  }

  private String key(ItemStack it) {
    if (it == null || !it.hasItemMeta()) return null;
    return it.getItemMeta().getPersistentDataContainer().get(button, PersistentDataType.STRING);
  }

  private ItemStack item(Material m, String action, String title, String... lore) {
    ItemStack it = new ItemStack(m);
    var meta = it.getItemMeta();
    meta.setDisplayName(title);
    meta.setLore(List.of(lore));
    if (action != null)
      meta.getPersistentDataContainer().set(button, PersistentDataType.STRING, action);
    it.setItemMeta(meta);
    return it;
  }

  private void set(Inventory inv, int slot, ItemStack it) {
    if (!Objects.equals(inv.getItem(slot), it)) inv.setItem(slot, it);
  }

  private void tool(Player p, int slot, ItemStack it) {
    var inv = p.getInventory();
    var old = inv.getItem(slot);
    if (old == null || old.getType().isAir() || key(old) != null) set(inv, slot, it);
  }

  private void draw(Player p, Session s) {
    var c = s.clock;
    var r = s.room;
    int n = c.joined.size(), v = c.ready.size();
    boolean yes = c.ready.contains(p.getUniqueId());
    String phase =
        c.seconds == 0
            ? "§a正在开局"
            : c.seconds > 0
                ? "§e" + c.seconds + " 秒后开始"
                : n < 2 ? "§f等待其他玩家" : yes ? "§7等待 §f" + (n - v) + " §7人准备" : "§e请点准备 §f/ready";
    String line =
        "§b"
            + r.label
            + " §8┃ §f"
            + n
            + "§7/"
            + c.cap
            + " 人  §a"
            + v
            + "§7/"
            + n
            + " 就绪 §8┃ "
            + phase;
    String info = "§7至少 §f2 §7人，全员确认后倒计时 §e5 秒";
    var clock = item(Material.CLOCK, "menu", "§b§l等待大厅 §7· 右键", line, info, "§7想等更多人时，保持未准备即可");
    var dye =
        item(
            yes ? Material.ORANGE_DYE : Material.LIME_DYE,
            "ready",
            yes ? "§6§l取消准备" : "§a§l点击准备",
            "§f已准备  §a" + v + " §7/ §f" + n + " 人",
            yes ? "§7点击撤回，继续等待更多玩家" : "§7想等朋友时先不要准备");
    var door = item(Material.OAK_DOOR, "leave", "§c§l退出房间", "§7离开队列并返回小游戏大厅");
    if (c.seconds > 1) clock.setAmount(c.seconds);
    if (c.seconds != 0) {
      tool(p, 3, clock);
      tool(p, 6, dye);
      tool(p, 8, door);
    }
    p.spigot()
        .sendMessage(
            net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
            net.md_5.bungee.api.chat.TextComponent.fromLegacyText(line));
    if (p.getOpenInventory().getTopInventory().getHolder() instanceof Panel panel
        && panel.session == s) {
      var inv = panel.inv;
      String title = Panel.title(s);
      if (!panel.title.equals(title)) {
        panel.title = title;
        p.getOpenInventory().setTitle(title);
      }
      var summary =
          item(
              Material.CLOCK,
              null,
              "§b§l" + r.label + "  §8·  §f" + r.id,
              line,
              info,
              "§7取消准备或人员变化会停止倒计时");
      if (c.seconds > 1) summary.setAmount(c.seconds);
      set(inv, 4, summary);
      int i = 0;
      ItemStack[] grid = new ItemStack[27];
      for (UUID uid : c.joined.keySet()) {
        Player other = Bukkit.getPlayer(uid);
        boolean done = c.ready.contains(uid);
        int row = i / 7, amount = Math.min(7, n - 7 * row), pos = i % 7;
        int col = amount <= 4 ? 4 - (amount - 1) + pos * 2 : 1 + (7 - amount) / 2 + pos;
        int slot = 9 * (n <= 7 ? 1 : row) + col;
        grid[slot] =
            item(
                done ? Material.LIME_WOOL : Material.YELLOW_WOOL,
                null,
                (done ? "§a✔ " : "§7○ ")
                    + (other == null ? "离线" : other.getName())
                    + (uid.equals(p.getUniqueId()) ? " §b· 你" : ""),
                done ? "§a已经准备" : "§e等待准备");
        if (n <= 7) {
          grid[slot - 9] =
              item(
                  Material.PLAYER_HEAD,
                  null,
                  "§f" + (other == null ? "离线" : other.getName()),
                  done ? "§a已经准备" : "§e等待准备");
          grid[slot + 9] =
              item(
                  done ? Material.LIME_STAINED_GLASS_PANE : Material.YELLOW_STAINED_GLASS_PANE,
                  null,
                  done ? "§a已准备" : "§e等待准备");
        }
        i++;
      }
      for (i = 0; i < 27; i++) if (i % 9 != 0 && i % 9 != 8) set(inv, 9 + i, grid[i]);
      set(inv, 40, dye);
      set(inv, 43, door);
      set(
          inv,
          41,
          item(
              Material.WRITABLE_BOOK,
              null,
              "§f§l等朋友加入",
              "§7不点准备即可一直等候",
              "§7满员也需要所有人确认",
              "§7有人退出时全员需重新准备"));
      boolean team = r.bed != null || LobbyDirectory.rooms("duo").contains(r.id);
      boolean kit = r.cmd.equals("sw") || r.cmd.equals("pvp");
      set(
          inv,
          37,
          team
              ? item(Material.BLUE_BANNER, "team", "§b§l选择队伍", "§7和朋友选择同一支队伍")
              : item(Material.NAME_TAG, null, "§b个人赛", "§7本房间无需手动选队"));
      if (kit) set(inv, 38, item(Material.NETHER_STAR, "kit", "§e§l选择职业", "§7点击打开职业菜单"));
      set(inv, 49, item(Material.ARROW, "close", "§f收起菜单", "§7保留准备状态，右键时钟再次打开"));
    }
  }

  private void open(Player p, Session s) {
    s.shown.add(p.getUniqueId());
    Panel panel = new Panel(s);
    var pane = item(Material.BLACK_STAINED_GLASS_PANE, null, " ");
    var accent = item(Material.CYAN_STAINED_GLASS_PANE, null, " ");
    for (int i = 0; i < 54; i++)
      if (i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8 || i == 36 || i == 44)
        panel.inv.setItem(
            i, i == 3 || i == 5 || i == 48 || i == 50 || i == 18 || i == 26 ? accent : pane);
    p.openInventory(panel.inv);
    draw(p, s);
  }

  private void act(Player p, String action, Session expected) {
    if (!p.isOnline() || action == null) return;
    UUID uid = p.getUniqueId();
    Session s = users.get(uid);
    if (s == null) {
      strip(p);
      p.sendMessage("§7请先进入小游戏等待区。");
      return;
    }
    if (expected != null && s != expected) return;
    try {
      refresh(s.room.id);
    } catch (Exception e) {
      owner.getLogger().warning(e.toString());
      return;
    }
    if (users.get(uid) != s || s.clock.seconds == 0 || tick - clicks.getOrDefault(uid, -20L) < 4)
      return;
    clicks.put(uid, tick);
    switch (action) {
      case "menu" -> open(p, s);
      case "ready" -> {
        s.clock.toggle(uid);
        p.playSound(
            p.getLocation(), Sound.UI_BUTTON_CLICK, .6f, s.clock.ready.contains(uid) ? 1.4f : .9f);
        tell(
            s,
            "§f"
                + p.getName()
                + (s.clock.ready.contains(uid) ? " §a已准备" : " §6取消了准备")
                + " §7("
                + s.clock.ready.size()
                + "/"
                + s.clock.joined.size()
                + ")");
        try {
          refresh(s.room.id);
        } catch (Exception e) {
          owner.getLogger().warning(e.toString());
        }
        if (users.get(uid) == s) draw(p, s);
      }
      case "close" -> p.closeInventory();
      case "leave" -> {
        p.closeInventory();
        p.performCommand(s.room.cmd.equals("hg") ? "hg lobby" : s.room.cmd + " leave");
      }
      case "team" -> {
        s.shown.remove(uid);
        p.closeInventory();
        p.performCommand(s.room.bed != null ? "bwteam" : "sw team");
      }
      case "kit" -> {
        s.shown.remove(uid);
        p.closeInventory();
        p.performCommand(s.room.cmd + " kit");
      }
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void click(InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player p)) return;
    var holder = e.getView().getTopInventory().getHolder();
    String action = key(e.getCurrentItem());
    if (!(holder instanceof Panel)
        && action == null
        && key(e.getCursor()) == null
        && (e.getHotbarButton() < 0 || key(p.getInventory().getItem(e.getHotbarButton())) == null))
      return;
    e.setCancelled(true);
    if (action == null || !(e.getClick() == ClickType.LEFT || e.getClick() == ClickType.RIGHT))
      return;
    var s = holder instanceof Panel panel ? panel.session : users.get(p.getUniqueId());
    Bukkit.getScheduler().runTask(owner, () -> act(p, action, s));
  }

  @EventHandler
  public void drag(InventoryDragEvent e) {
    if (e.getView().getTopInventory().getHolder() instanceof Panel || key(e.getOldCursor()) != null)
      e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void use(PlayerInteractEvent e) {
    if (e.getHand() != EquipmentSlot.HAND || !e.getAction().name().startsWith("RIGHT_")) return;
    var action = key(e.getItem());
    if (action == null) return;
    e.setCancelled(true);
    act(e.getPlayer(), action, null);
  }

  @EventHandler
  public void drop(PlayerDropItemEvent e) {
    if (key(e.getItemDrop().getItemStack()) != null) e.setCancelled(true);
  }

  @EventHandler
  public void swap(PlayerSwapHandItemsEvent e) {
    if (key(e.getMainHandItem()) != null || key(e.getOffHandItem()) != null) e.setCancelled(true);
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    Player p = e.getPlayer();
    UUID uid = p.getUniqueId();
    clicks.remove(uid);
    Session s = users.remove(uid);
    if (s != null) {
      s.clock.ready.remove(uid);
      s.welcomed.remove(uid);
      s.shown.remove(uid);
      strip(p);
    }
  }

  @EventHandler
  public void join(PlayerJoinEvent e) {
    strip(e.getPlayer());
  }
}
