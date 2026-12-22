package cn.mengxin.beds;

import com.andrei1058.bedwars.api.BedWars;
import com.andrei1058.bedwars.api.arena.*;
import com.andrei1058.bedwars.api.arena.team.*;
import com.andrei1058.bedwars.api.events.gameplay.*;
import com.andrei1058.bedwars.api.events.player.*;
import com.andrei1058.bedwars.api.events.server.*;
import com.andrei1058.bedwars.shop.ShopManager;
import com.andrei1058.bedwars.shop.quickbuy.PlayerQuickBuyCache;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class MengXinBeds extends JavaPlugin implements Listener {
  static final String TAG = "§6起床战争 §8» §f";
  static final int[] SLOTS = {10, 12, 14, 16, 28, 30, 32, 34};
  static final Map<String, String> COLORS =
      Map.of(
          "RED", "红队", "BLUE", "蓝队", "GREEN", "绿队", "YELLOW", "黄队", "AQUA", "青队", "WHITE", "白队",
          "PINK", "粉队", "GRAY", "灰队");
  private final Map<UUID, Pick> picks = new HashMap<>();
  private final Map<UUID, Long> lastCheck = new HashMap<>();
  private final Map<IArena, Warm> warming = new IdentityHashMap<>();
  private final java.util.concurrent.atomic.AtomicInteger reads =
      new java.util.concurrent.atomic.AtomicInteger();
  private int turn;

  private record Cell(int x, int z) {}

  private static final class Warm {
    final World world;
    final ArrayDeque<Cell> cells;

    Warm(IArena a) {
      world = a.getWorld();
      var known = new LinkedHashSet<Cell>();
      for (var t : a.getTeams()) {
        for (Location p : List.of(t.getSpawn(), t.getBed(), t.getShop(), t.getTeamUpgrades()))
          known.add(new Cell(p.getBlockX() >> 4, p.getBlockZ() >> 4));
      }
      known.add(new Cell(0, 0));
      for (var t : a.getTeams()) {
        var p = t.getSpawn();
        for (int i = -1; i <= 1; i++)
          for (int j = -1; j <= 1; j++)
            known.add(new Cell((p.getBlockX() >> 4) + i, (p.getBlockZ() >> 4) + j));
      }
      for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) known.add(new Cell(i, j));
      cells = new ArrayDeque<>(known);
    }
  }

  private boolean active(IArena a) {
    return managed(a)
        && a.getStatus() == GameState.starting
        && a.getPlayers().size() >= 2
        && a.getWorld() != null
        && a.getStartingTask() != null
        && a.getStartingTask().getCountdown() <= 8;
  }

  // No plugin tickets. Paper's normal 10 second unload grace covers the countdown.
  // Never generate missing chunks. Futures keep only the global counter, no arena or world.
  private void prefetch() {
    warming
        .entrySet()
        .removeIf(
            entry -> {
              var a = entry.getKey();
              var w = entry.getValue().world;
              return !active(a) || a.getWorld() != w || Bukkit.getWorld(w.getUID()) != w;
            });
    if (warming.isEmpty() || reads.get() >= 4) return;
    var ready = warming.values().stream().filter(w -> !w.cells.isEmpty()).toList();
    if (ready.isEmpty()) return;
    var w = ready.get(Math.floorMod(turn++, ready.size()));
    for (int n = 0; n < 2 && !w.cells.isEmpty() && reads.get() < 4; n++) {
      var cell = w.cells.removeFirst();
      if (w.world.isChunkLoaded(cell.x, cell.z)) continue;
      var counter = reads;
      counter.incrementAndGet();
      try {
        w.world
            .getChunkAtAsync(cell.x, cell.z, false)
            .whenComplete((chunk, err) -> counter.decrementAndGet());
      } catch (RuntimeException ex) {
        counter.decrementAndGet();
        w.cells.clear();
        return;
      }
    }
  }

  private int sequence;
  private NamespacedKey marker;
  private BedWars api;
  private final ITeamAssigner assigner = this::assign;

  private record Pick(IArena room, TeamColor color, int rank) {}

  @Override
  public void onEnable() {
    api = Bukkit.getServicesManager().load(BedWars.class);
    if (api == null) throw new IllegalStateException("BedWars1058 API unavailable");
    marker = new NamespacedKey(this, "choose");
    Bukkit.getPluginManager().registerEvents(this, this);
    for (IArena a : api.getArenaUtil().getArenas()) install(a);
    Bukkit.getScheduler().runTaskTimer(this, this::refresh, 10, 10);
    Bukkit.getScheduler().runTaskTimer(this, this::prefetch, 2, 2);
  }

  @Override
  public void onDisable() {
    warming.clear();
    if (api == null) return;
    for (IArena a : api.getArenaUtil().getArenas())
      if (a.getTeamAssigner() == assigner) a.setTeamAssigner(null);
    for (Player p : Bukkit.getOnlinePlayers()) {
      if (menu(p) != null) p.closeInventory();
      if (isToken(p.getInventory().getItem(1))) p.getInventory().setItem(1, null);
    }
    picks.clear();
    lastCheck.clear();
  }

  static boolean managed(IArena a) {
    return a != null && a.getArenaName().matches("bw[48][a-d]");
  }

  private void border(IArena a, boolean playing) {
    if (a.getWorld() == null) return;
    WorldBorder b = a.getWorld().getWorldBorder();
    b.setCenter(0.0, 0.0);
    b.setSize(playing ? 300.0 : 760.0);
  }

  private void install(IArena a) {
    if (!managed(a)) return;
    if (a.getTeamAssigner() != assigner) a.setTeamAssigner(assigner);
    if (a.getStatus() != GameState.playing && a.getStatus() != GameState.restarting)
      border(a, false);
  }

  private boolean waiting(IArena a) {
    return managed(a)
        && (a.getStatus() == GameState.waiting || a.getStatus() == GameState.starting);
  }

  private IArena room(Player p) {
    return api.getArenaUtil().getArenaByPlayer(p);
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void guardJoin(PlayerCommandPreprocessEvent e) {
    String[] args = e.getMessage().substring(1).trim().toLowerCase(Locale.ROOT).split("\\s+");
    if (args.length < 3 || !args[1].equals("join") || !args[2].matches("bw[48][a-d]|mengxin[12]"))
      return;
    String label = args[0];
    Command cmd = Bukkit.getCommandMap().getCommand(label);
    String name = cmd == null ? label : cmd.getName().toLowerCase(Locale.ROOT);
    if (!name.substring(name.lastIndexOf(':') + 1).matches("bw|bedwars|bedwars1058|bedwar")) return;
    var a = api.getArenaUtil().getArenaByName(args[2]);
    if (a != null
        && a.getStatus() != null
        && a.getStatus() != GameState.restarting
        && a.getPlayers() != null
        && a.getWorld() != null
        && Bukkit.getWorld(a.getWorld().getUID()) == a.getWorld()) return;
    e.setCancelled(true);
    e.getPlayer().sendMessage(TAG + "§e房间正在重置，请稍候再加入。");
  }

  private boolean joined(IArena a, Player p) {
    return waiting(a) && a == room(p) && a.isPlayer(p) && !a.isSpectator(p);
  }

  @EventHandler
  public void enable(ArenaEnableEvent e) {
    install(e.getArena());
  }

  @EventHandler
  public void disable(ArenaDisableEvent e) {
    warming.keySet().removeIf(a -> a.getArenaName().equals(e.getArenaName()));
    picks.values().removeIf(it -> it.room.getArenaName().equals(e.getArenaName()));
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void join(PlayerJoinArenaEvent e) {
    if (e.isCancelled() || e.isSpectator() || !managed(e.getArena())) return;
    final Player p = e.getPlayer();
    final IArena a = e.getArena();
    install(a);
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (!p.isOnline() || !joined(a, p)) return;
              var start = a.getWaitingLocation();
              if (p.getWorld() == start.getWorld()
                  && p.getLocation().distanceSquared(start) < 0.8) {
                int place = a.getPlayers().indexOf(p);
                // The flat wooden landing at the centre of WaitingLobby.
                if (place > 0 && place < 16) {
                  int[][] spots = {
                    {0, 0}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}, {2, 2}, {2, -2}, {-1, 1}, {-1, -1},
                    {1, 1}, {1, -1}, {1, 2}, {1, -2}, {-2, 1}, {-2, -1}, {3, 0}
                  };
                  var target = start.clone().add(spots[place][0], 0, spots[place][1]);
                  if (target.getBlock().isPassable()
                      && target.clone().add(0, 1, 0).getBlock().isPassable()
                      && target.clone().subtract(0, 1, 0).getBlock().getType().isSolid())
                    p.teleport(target);
                }
              }
              token(p);
              p.sendMessage(TAG + "右键第 2 格羊毛或输入 §e/bwteam §f选队。人少时自动平衡，至少分两队。");
              p.sendMessage("§8地图 §7NetherGames · CC BY 4.0 · Java 版适配  §7/bwteam");
            },
            10);
  }

  @EventHandler
  public void leave(PlayerLeaveArenaEvent e) {
    Player p = e.getPlayer();
    UUID id = p.getUniqueId();
    Pick selected = picks.get(id);
    if (selected != null && selected.room == e.getArena()) picks.remove(id);
    lastCheck.remove(id);
    if (!managed(e.getArena())) return;
    if (e.getArena().getPlayers().size() <= 2) warming.remove(e.getArena());
    if (menu(p) != null) p.closeInventory();
    if (isToken(p.getInventory().getItem(1))) p.getInventory().setItem(1, null);
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    picks.remove(e.getPlayer().getUniqueId());
    lastCheck.remove(e.getPlayer().getUniqueId());
  }

  @EventHandler
  public void phase(GameStateChangeEvent e) {
    IArena a = e.getArena();
    if (e.getNewState() != GameState.starting) warming.remove(a);
    if (!managed(a)) return;
    if (e.getNewState() == GameState.starting || e.getNewState() == GameState.waiting) {
      install(a);
      return;
    }
    if (e.getNewState() != GameState.playing && e.getNewState() != GameState.restarting) return;
    picks.values().removeIf(v -> v.room == a);
    // BedWars1058 spawns all players before changing the phase to playing.
    if (e.getNewState() == GameState.playing) border(a, true);
    if (e.getNewState() == GameState.playing)
      for (Player p : a.getPlayers()) {
        p.sendMessage(TAG + "在道具商人身旁右键商人或输入 §e/bwshop §f快捷购买。Shift 点击可调整常用物品。");
      }
  }

  private void assign(IArena a) {
    List<ITeam> teams = List.copyOf(a.getTeams());
    List<Player> players = List.copyOf(a.getPlayers());
    var seats = new ArrayList<Draft.Seat>();
    for (var p : players) {
      UUID uid = p.getUniqueId(), group = uid;
      var party = api.getPartyUtil();
      if (party != null && party.hasParty(p)) {
        List<Player> members = party.getMembers(p);
        if (members != null)
          for (Player mate : members)
            if (mate != null && a.isPlayer(mate) && mate.getUniqueId().compareTo(group) < 0)
              group = mate.getUniqueId();
      }
      Pick click = picks.get(uid);
      int wanted = -1;
      if (click != null && click.room == a)
        for (int i = 0; i < teams.size(); i++)
          if (teams.get(i).getColor() == click.color) wanted = i;
      seats.add(new Draft.Seat(uid, wanted, wanted < 0 ? Integer.MAX_VALUE : click.rank, group));
    }
    var plan = Draft.seats(seats, teams.size(), a.getMaxInTeam());
    for (Player p : players) {
      p.closeInventory();
      if (isToken(p.getInventory().getItem(1))) p.getInventory().setItem(1, null);
      var team = teams.get(plan.get(p.getUniqueId()));
      var event = new TeamAssignEvent(p, team, a);
      Bukkit.getPluginManager().callEvent(event);
      if (event.isCancelled()) continue;
      team.addPlayers(p);
      var old = picks.remove(p.getUniqueId());
      String why = old != null && old.color != team.getColor() ? "本局人数有限，已平衡分配到 " : "已加入 ";
      p.sendMessage(TAG + why + display(team));
      getLogger().info(a.getArenaName() + " " + p.getName() + " -> " + team.getColor().name());
    }
  }

  private static String display(ITeam t) {
    var c = t.getColor();
    return c.chat() + "§l" + COLORS.getOrDefault(c.name(), t.getName());
  }

  private static ItemStack item(Material m, String text, String... lore) {
    ItemStack it = new ItemStack(m);
    var meta = it.getItemMeta();
    meta.setDisplayName(text);
    meta.setLore(Arrays.asList(lore));
    it.setItemMeta(meta);
    return it;
  }

  private boolean isToken(ItemStack i) {
    return i != null
        && i.hasItemMeta()
        && i.getItemMeta().getPersistentDataContainer().has(marker, PersistentDataType.BYTE);
  }

  private void token(Player p) {
    var current = p.getInventory().getItem(1);
    if (current != null && !current.getType().isAir()) return;
    var it =
        item(Material.LIME_WOOL, "§a§l选择队伍 §7· 右键", "§f和好友选择同种颜色", "§7开局将按人数平衡分队", "§e/bwteam");
    var meta = it.getItemMeta();
    meta.getPersistentDataContainer().set(marker, PersistentDataType.BYTE, (byte) 1);
    it.setItemMeta(meta);
    p.getInventory().setItem(1, it);
  }

  private static final class Screen implements InventoryHolder {
    final IArena room;
    final Inventory view;
    final List<ITeam> teams;

    Screen(IArena a) {
      room = a;
      teams = List.copyOf(a.getTeams());
      view = Bukkit.createInventory(this, 54, "§8起床战争 · " + a.getDisplayName());
    }

    @Override
    public Inventory getInventory() {
      return view;
    }
  }

  private static Screen menu(Player p) {
    return p.getOpenInventory().getTopInventory().getHolder() instanceof Screen s ? s : null;
  }

  private void refresh() {
    for (Player p : Bukkit.getOnlinePlayers()) {
      IArena a = room(p);
      Screen ui = menu(p);
      if (joined(a, p)) {
        if (active(a)) warming.computeIfAbsent(a, Warm::new);
        token(p);
        if (ui != null && ui.room == a) fill(p, ui);
        else if (ui != null) p.closeInventory();
        var wait = a.getWaitingLocation();
        var here = p.getLocation();
        if (wait != null
            && here.getWorld() == wait.getWorld()
            && (here.getY() < wait.getY() - 9
                || Math.abs(here.getX() - wait.getX()) > 66
                || Math.abs(here.getZ() - wait.getZ()) > 66)) p.teleport(wait);
      } else if (ui != null) p.closeInventory();
    }
  }

  private List<String> reservations(IArena a, ITeam team) {
    var names = new ArrayList<String>();
    for (Player p : a.getPlayers()) {
      var chosen = picks.get(p.getUniqueId());
      if (chosen != null && chosen.room == a && chosen.color == team.getColor())
        names.add("§f" + p.getName());
    }
    return names;
  }

  private static int pos(Screen ui, int i) {
    return ui.teams.size() == 4 ? 19 + 2 * i : SLOTS[i];
  }

  private void fill(Player p, Screen ui) {
    var a = ui.room;
    var inv = ui.view;
    Pick chosen = picks.get(p.getUniqueId());
    inv.setItem(
        4,
        item(
            Material.WHITE_BED,
            "§e选择你的阵营",
            "§7每队最多 §f" + a.getMaxInTeam() + " §7人  ·  当前 §f" + a.getPlayers().size() + " §7人",
            "§7同色优先组队，人数不足时将平衡分组",
            "§7每局至少两队，先选优先保留"));
    for (int i = 0; i < ui.teams.size(); i++) {
      ITeam t = ui.teams.get(i);
      boolean selected = chosen != null && chosen.room == a && chosen.color == t.getColor();
      var lines = reservations(a, t);
      String label =
          display(t)
              + " §7· "
              + lines.size()
              + "/"
              + a.getMaxInTeam()
              + (selected ? " §a✔ 已选择" : "");
      lines.add(selected ? "§a你已预选此队" : lines.size() >= a.getMaxInTeam() ? "§c预选已满" : "§e点击选择");
      inv.setItem(
          pos(ui, i), item(t.getColor().woolMaterial(), label, lines.toArray(String[]::new)));
    }
    inv.setItem(47, item(Material.COMPASS, "§b自动分队", "§7清除预选，开局时自动安排"));
    inv.setItem(
        49,
        item(
            Material.BOOK,
            "§6地图署名与玩法",
            "§f" + a.getDisplayName() + "  §7·  NetherGames",
            "§7CC BY 4.0 · 转换世界并调整点位",
            "§7点击查看出处、授权与玩法"));
    inv.setItem(51, item(Material.OAK_DOOR, "§f关闭选队", "§7返回候场区，保留选择"));
  }

  private void open(Player p) {
    var a = room(p);
    if (!joined(a, p)) {
      p.sendMessage(TAG + "请先加入四队或八队起床战争，在开局前选队。");
      return;
    }
    if (menu(p) != null) return;
    var screen = new Screen(a);
    fill(p, screen);
    p.openInventory(screen.view);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void use(PlayerInteractEvent e) {
    if (e.getHand() != EquipmentSlot.HAND
        || !e.getAction().name().startsWith("RIGHT_")
        || !isToken(e.getItem())) return;
    e.setCancelled(true);
    open(e.getPlayer());
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void drop(PlayerDropItemEvent e) {
    if (isToken(e.getItemDrop().getItemStack())) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void move(PlayerSwapHandItemsEvent e) {
    if (isToken(e.getMainHandItem()) || isToken(e.getOffHandItem())) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void drag(InventoryDragEvent e) {
    if (e.getView().getTopInventory().getHolder() instanceof Screen || isToken(e.getOldCursor()))
      e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void click(InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player p)) return;
    if (isToken(e.getCurrentItem())
        || isToken(e.getCursor())
        || (e.getHotbarButton() == 1 && isToken(p.getInventory().getItem(1)))) e.setCancelled(true);
    Screen ui = menu(p);
    if (ui == null) return;
    e.setCancelled(true);
    if (!joined(ui.room, p) || e.getClick() != ClickType.LEFT && e.getClick() != ClickType.RIGHT)
      return;
    UUID id = p.getUniqueId();
    int raw = e.getRawSlot();
    if (raw == 47) {
      picks.remove(id);
      p.sendMessage(TAG + "已选择自动分队。");
    } else if (raw == 49) {
      p.sendMessage(TAG + "保护己方床，搭桥收集钻石升级全队，到中岛用绿宝石购买强力道具。");
      p.sendMessage("§7NetherGames 地图已适配 Java 版并调整点位。");
      p.sendMessage("§bhttps://github.com/NetherGamesMC/assets/tree/master/Bedwars");
      p.sendMessage("§bhttps://creativecommons.org/licenses/by/4.0/");
    } else if (raw != 51) {
      int i = 0;
      while (i < ui.teams.size() && pos(ui, i) != raw) i++;
      if (i == ui.teams.size()) return;
      ITeam t = ui.teams.get(i);
      Pick prior = picks.get(id);
      if (prior != null && prior.room == ui.room && prior.color == t.getColor()) {
        p.sendMessage(TAG + "已预选 " + display(t));
        return;
      }
      if (reservations(ui.room, t).size() >= ui.room.getMaxInTeam()) {
        p.sendMessage(TAG + "该队预选已满，请选择其他颜色。");
        return;
      }
      picks.put(id, new Pick(ui.room, t.getColor(), ++sequence));
      p.sendMessage(TAG + "已预选 " + display(t) + "§7，开局时将按人数平衡分组。");
      p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, .5f, 1.15f);
    }
    Bukkit.getScheduler()
        .runTask(
            this,
            () -> {
              if (menu(p) == ui) p.closeInventory();
            });
  }

  private void shop(Player p) {
    var a = room(p);
    if (a == null
        || a.getStatus() != GameState.playing
        || !a.isPlayer(p)
        || a.isSpectator(p)
        || a.isReSpawning(p)
        || p.isDead()
        || a.getTeam(p) == null
        || p.getWorld() != a.getWorld()) {
      p.sendMessage(TAG + "请在对局中前往道具商人。");
      return;
    }
    var location = p.getLocation();
    boolean near =
        a.getTeams().stream()
            .anyMatch(
                t ->
                    !t.getMembers().isEmpty()
                        && t.getShop() != null
                        && location.getWorld() == t.getShop().getWorld()
                        && location.distanceSquared(t.getShop()) <= 16);
    if (!near) {
      p.sendMessage(TAG + "请靠近道具商人后再次购买。");
      return;
    }
    var cache = PlayerQuickBuyCache.getQuickBuyCache(p.getUniqueId());
    if (cache == null) {
      p.sendMessage(TAG + "快捷栏正在载入，请稍后再试。");
      return;
    }
    ShopManager.getShop().open(p, cache, true);
  }

  @Override
  public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
    if (!(sender instanceof Player p)) return true;
    long now = System.nanoTime();
    Long then = lastCheck.get(p.getUniqueId());
    if (then != null && now - then < 200000000L) return true;
    lastCheck.put(p.getUniqueId(), now);
    if (cmd.getName().equals("bwteam")) open(p);
    else shop(p);
    return true;
  }
}
