package cn.mengxin.arcade;

import static cn.mengxin.arcade.Menu.item;

import cn.mengxin.ui.*;
import java.io.File;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.boss.*;
import org.bukkit.entity.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;

abstract class Room {
  enum State {
    WAITING,
    PLAYING,
    RESULTS
  }

  final Arcade a;
  final String id, title, description;
  final int min, max, center;
  final Material icon;
  final List<String> rules;
  final Stats stats;
  final BossBar bar;
  final Set<Player> members = new LinkedHashSet<>(),
      ready = new HashSet<>(),
      alive = new LinkedHashSet<>(),
      again = new HashSet<>();
  final Set<Entity> entities = new HashSet<>();
  final Map<Block, BlockData> changed = new LinkedHashMap<>();
  final Set<Chunk> pinned = new HashSet<>();

  void pin(Block b) {
    hold(b.getChunk());
  }

  void hold(Chunk c) {
    if (pinned.add(c)) c.addPluginChunkTicket(a);
  }

  final Random rng = new Random();
  State state = State.WAITING;
  int countdown = -1, elapsed, results;
  String result = "";

  Room(
      Arcade a,
      String id,
      String title,
      Material icon,
      int min,
      int max,
      int center,
      String description,
      String... how) {
    this.a = a;
    this.id = id;
    this.title = title;
    this.icon = icon;
    this.min = min;
    this.max = max;
    this.center = center;
    this.description = description;
    this.rules = List.of(how);
    stats = new Stats(new File(a.getDataFolder(), id + ".yml"));
    bar = Bukkit.createBossBar(title, BarColor.BLUE, BarStyle.SOLID);
  }

  abstract String scene();

  abstract Location spawn(int i);

  abstract void start();

  void departed(Player p) {}

  abstract void update();

  abstract List<String> details(Player p);

  abstract void removed(Player p);

  void cleanup() {}

  void option(Menu m, Player p) {}

  void tool(Player p, int slot) {}

  void hit(Player attacker, Player v, EntityDamageByEntityEvent e) {}

  boolean shoot(Player p, EntityShootBowEvent e) {
    return false;
  }

  boolean inventory(Player p, InventoryClickEvent e) {
    return false;
  }

  boolean place(Player p, BlockPlaceEvent e) {
    return false;
  }

  boolean breakable(Player p, Block b) {
    return false;
  }

  boolean interact(Player p, PlayerInteractEvent e, boolean right) {
    return false;
  }

  boolean playing(Player p) {
    return state == State.PLAYING && alive.contains(p);
  }

  int limit(String k, int fallback) {
    return Math.max(3, a.getConfig().getInt("limits." + k, fallback));
  }

  String clock(int ticks) {
    int s = Math.max(0, (ticks + 19) / 20);
    return "%d:%02d".formatted(s / 60, s % 60);
  }

  Location pos(int x, double y, int z) {
    Location l = new Location(a.world, center + x + .5, y, z + .5);
    if (x != 0 || z != 0) l.setDirection(new org.bukkit.util.Vector(-x, 0, -z));
    return l;
  }

  void warp(Player p, Location loc) {
    if (!a.teleport(p, loc))
      throw new IllegalStateException("Teleport rejected for " + p.getName());
  }

  void change(Block b, Material material) {
    pin(b);
    changed.computeIfAbsent(b, k -> k.getBlockData());
    b.setType(material, false);
  }

  void say(String s) {
    for (Player p : members) p.sendMessage("§3◆ §f" + s);
  }

  void sound(Sound sound, float pitch) {
    for (Player p : members) p.playSound(p.getLocation(), sound, .65f, pitch);
  }

  void headline(String s, String sub) {
    for (Player p : members) p.sendTitle(s, sub, 3, 28, 5);
  }

  void meter(String s, double fraction, BarColor color) {
    bar.setTitle(s);
    bar.setColor(color);
    bar.setProgress(Math.max(0, Math.min(1, fraction)));
  }

  String status() {
    return switch (state) {
      case WAITING ->
          (countdown < 0 ? "等待准备" : "即将开局") + "  §f" + members.size() + " / " + max + " 人";
      case PLAYING -> "进行中  §f" + alive.size() + " 人";
      case RESULTS -> "正在结算";
    };
  }

  void panel(Player p) {
    boolean in = members.contains(p);
    if (!in && !a.hub(p)) return;
    if (in && state == State.PLAYING && special(p)) return;
    Menu m = new Menu(45, "§8街机 §3◆ §8" + ChatColor.stripColor(title) + "  ·  " + scene());
    var hint = new ArrayList<String>();
    hint.add("§7" + description);
    hint.add("§8" + min + "–" + max + " 人   ·   " + scene());
    hint.add("");
    for (String rule : rules) hint.add("§f" + rule);
    hint.add("");
    hint.add("§7对局菜单 /arcade   离开 /leave");
    m.put(4, item(icon, title, hint.toArray(String[]::new)), null);
    var list = new ArrayList<String>();
    for (Player q : members)
      list.add(
          (state == State.WAITING
                  ? (ready.contains(q) ? "§a✔ " : "§7○ ")
                  : (alive.contains(q) ? "§a• " : "§7◇ "))
              + q.getName());
    m.put(11, item(Material.PLAYER_HEAD, "§b" + status(), list.toArray(String[]::new)), null);
    var me = stats.get(p.getUniqueId());
    var board =
        new ArrayList<>(
            List.of(
                "§7参赛 §f" + me.games + "   §7胜场 §e" + me.wins + "   §7最高连胜 §6" + me.bestStreak,
                "",
                "§6胜场榜"));
    int rank = 0;
    for (var e : stats.top("wins", 5))
      board.add("§e" + (++rank) + "  §f" + e.name + "  §6" + e.wins);
    m.put(15, item(Material.GOLDEN_HELMET, "§6我的战绩", board.toArray(String[]::new)), null);
    if (!in) {
      m.put(
          22,
          item(
              state == State.WAITING ? Material.LIME_DYE : Material.CLOCK,
              state == State.WAITING ? "§a加入房间" : "§e请等待本局结束",
              "§7全员准备后倒计时 5 秒",
              "§7当前地图  §f" + scene()),
          () -> join(p));
      m.put(40, item(Material.ARROW, "§b其他街机游戏"), () -> a.directory(p));
    } else {
      if (state == State.WAITING) {
        m.put(22, readyButton(p), () -> ready(p));
        option(m, p);
      } else if (state == State.RESULTS) {
        m.put(13, item(Material.NETHER_STAR, "§6" + result), null);
        m.put(
            22,
            item(
                again.contains(p) ? Material.YELLOW_DYE : Material.LIME_DYE,
                again.contains(p) ? "§e取消再来一局" : "§a再来一局",
                "§7结算后回到准备室，需重新准备"),
            () -> toggleAgain(p));
      } else if (!alive.contains(p)) {
        int i = 19;
        for (Player target : alive) {
          if (i % 9 == 8) i += 2;
          m.put(
              i++,
              item(Material.ENDER_EYE, "§b观战  §f" + target.getName()),
              () -> {
                if (members.contains(p) && !alive.contains(p) && playing(target))
                  warp(p, target.getLocation().clone().add(0, 1, 0));
              });
        }
      } else m.put(22, item(Material.EMERALD, "§a继续游戏", "§7" + scene()), () -> {});
      m.put(40, item(Material.RED_BED, "§c退出并返回大厅"), () -> leave(p));
    }
    m.show(p);
  }

  boolean special(Player p) {
    return false;
  }

  ItemStack readyButton(Player p) {
    return ready.contains(p)
        ? item(Material.YELLOW_DYE, "§e取消准备", "§7取消后立即停止倒计时")
        : item(Material.LIME_DYE, "§a准备就绪", "§7所有人都准备后才会开始");
  }

  Location waiting(Player p) {
    int index = Math.max(0, new ArrayList<>(members).indexOf(p));
    if (id.equals("pillars")) return spawn(index);
    if (id.equals("mystery"))
      return pos(-6 + index % 6 * 2, 60.15, index / 6 * 2)
          .setDirection(new org.bukkit.util.Vector(1, 0, 0));
    var point = spawn(0).add(index % 4 * 2 - 3, 0, index / 4 * 2 - 2);
    point.setDirection(new org.bukkit.util.Vector(-.3 * (index % 4 - 1.5), 0, 1));
    return point;
  }

  void waitingTools(Player p) {
    var inv = p.getInventory();
    inv.setItem(0, readyButton(p));
    inv.setItem(4, item(Material.BOOK, "§b房间菜单 §7· 规则与玩家"));
    inv.setItem(8, item(Material.RED_BED, "§c返回大厅"));
  }

  void buttons(Player p, int slot) {
    if (state == State.WAITING) {
      if (slot == 0) ready(p);
      if (slot == 4) panel(p);
      if (slot == 8) leave(p);
    } else if (state == State.RESULTS) {
      if (slot == 0) toggleAgain(p);
      if (slot == 4) panel(p);
      if (slot == 8) leave(p);
    } else if (playing(p)) tool(p, slot);
  }

  boolean cancelPending(Player p) {
    return a.pending.remove(p, this);
  }

  void join(Player p) {
    if (!a.hub(p) || a.pending.containsKey(p)) return;
    Location target = id.equals("mystery") ? pos(-2, 60, 0) : spawn(0);
    int cx = target.getBlockX() >> 4, cz = target.getBlockZ() >> 4;
    var tasks = new ArrayList<java.util.concurrent.CompletableFuture<Chunk>>();
    for (int x = cx - 1; x <= cx + 1; x++)
      for (int z = cz - 1; z <= cz + 1; z++)
        if (!a.world.isChunkLoaded(x, z)) tasks.add(a.world.getChunkAtAsync(x, z, true, true));
    if (tasks.isEmpty()) {
      enter(p);
      return;
    }
    a.pending.put(p, this);
    p.sendActionBar("§b正在加载  §f" + scene());
    java.util.concurrent.CompletableFuture.allOf(
            tasks.toArray(java.util.concurrent.CompletableFuture[]::new))
        .whenComplete(
            (v, ex) -> {
              if (a.isEnabled())
                a.later(
                    () -> {
                      if (!cancelPending(p) || !p.isOnline()) return;
                      if (ex != null) {
                        p.sendMessage("§c载入失败，请重试。");
                        return;
                      }
                      enter(p);
                    });
            });
  }

  private void enter(Player p) {
    if (!a.hub(p) || state != State.WAITING || members.size() >= max) {
      p.sendMessage("§e房间暂时无法加入。");
      return;
    }
    if (!Snapshot.capture(a, p)) {
      p.sendMessage("§c无法安全暂存背包，请先清空鼠标上的物品。");
      return;
    }
    members.add(p);
    a.active.put(p, this);
    try {
      Snapshot.clear(p);
      p.getInventory().setHeldItemSlot(0);
      p.setScoreboard(Bukkit.getScoreboardManager().getNewScoreboard());
      warp(p, waiting(p));
      bar.addPlayer(p);
      waitingTools(p);
      interrupt();
      prepareArena();
      say("§b" + p.getName() + " §7进入房间  §f" + members.size() + "/" + max);
      p.sendTitle(title, "§f" + scene() + "  §7·  §a右键绿染料准备", 5, 45, 8);
      for (String s : rules) p.sendMessage("§7› §f" + s);
      p.sendMessage("§b/arcade §7房间菜单  §f/leave §7离开");
      refresh();
    } catch (Exception ex) {
      leave(p);
      throw ex;
    }
  }

  private final Map<Long, java.util.concurrent.CompletableFuture<Chunk>> preparing =
      new HashMap<>();

  private void prepare(int ox, int radius) {
    for (int x = (ox - radius) >> 4; x <= (ox + radius) >> 4; x++)
      for (int z = (-radius) >> 4; z <= radius >> 4; z++) {
        long key = Chunk.getChunkKey(x, z);
        if (preparing.containsKey(key)) continue;
        var future = a.world.getChunkAtAsync(x, z, true);
        preparing.put(key, future);
        future.thenAccept(
            chunk -> {
              if (chunk != null && preparing.get(key) == future && !members.isEmpty()) hold(chunk);
            });
      }
  }

  void prepareArena() {
    int range =
        switch (id) {
          case "mystery" -> 54;
          case "tag" -> 25;
          case "build" -> 22;
          case "pillars" -> 27;
          default -> 14;
        };
    prepare(center, range);
    if (this instanceof Mystery m && m.wantsMall()) prepare(1024, 62);
    if (id.equals("build"))
      for (int i = 1; i < members.size(); i++) prepare(center + i * 256, range);
  }

  void interrupt() {
    if (countdown >= 0) say("§e房间发生变化，倒计时已取消。");
    countdown = -1;
  }

  void ready(Player p) {
    if (state != State.WAITING || !members.contains(p)) return;
    if (!ready.add(p)) {
      ready.remove(p);
      interrupt();
    }
    say(
        (ready.contains(p) ? "§a✔ " : "§e○ ")
            + p.getName()
            + (ready.contains(p) ? " 已准备" : " 取消准备")
            + "  §7"
            + ready.size()
            + "/"
            + members.size());
    waitingTools(p);
    refresh();
    if (ready.size() == members.size() && ready.size() >= min) {
      prepareArena();
      countdown = 100;
    }
  }

  void leave(Player p) {
    cancelPending(p);
    if (!members.remove(p)) return;
    if (state == State.PLAYING) stats.resetStreak(p.getUniqueId(), p.getName());
    departed(p);
    a.active.remove(p);
    ready.remove(p);
    again.remove(p);
    bar.removePlayer(p);
    boolean playing = alive.remove(p);
    if (state == State.WAITING) {
      interrupt();
      ready.clear();
      members.forEach(
          q -> {
            waitingTools(q);
            warp(q, waiting(q));
          });
    }
    p.closeInventory();
    GameUi.clearSidebar(p, "mxarc");
    p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    Snapshot.restore(a, p);
    a.teleport(p, Snapshot.hub());
    say("§7" + p.getName() + " 离开房间。");
    if (members.isEmpty()) {
      reset();
      return;
    }
    if (state == State.PLAYING && playing) removed(p);
    refresh();
  }

  void eliminate(Player p, String reason) {
    if (!alive.remove(p)) return;
    Snapshot.clear(p);
    p.setGameMode(GameMode.SPECTATOR);
    p.sendTitle("§c已淘汰", "§f" + reason + " §7· /arcade 观战或退出", 4, 55, 6);
    say("§c" + p.getName() + " §7" + reason + "  §8· §f剩余 " + alive.size() + " 人");
    if (!alive.isEmpty()) warp(p, alive.iterator().next().getLocation().clone().add(0, 1, 0));
    else warp(p, spawn(0));
  }

  void last() {
    if (alive.size() <= 1)
      finish(
          Set.copyOf(alive), alive.isEmpty() ? "无人幸存" : alive.iterator().next().getName() + " 获胜");
  }

  void finish(Set<Player> winners, String message) {
    if (state != State.PLAYING) return;
    state = State.RESULTS;
    results = 240;
    result = message;
    say("§6★ " + message);
    for (Player p : members) {
      if (winners.contains(p)) stats.addWin(p.getUniqueId(), p.getName());
      else stats.resetStreak(p.getUniqueId(), p.getName());
      Snapshot.clear(p);
      p.setAllowFlight(true);
      p.setFlying(true);
      p.getInventory().setItem(0, item(Material.LIME_DYE, "§a再来一局"));
      p.getInventory().setItem(4, item(Material.NETHER_STAR, "§6结算菜单"));
      p.getInventory().setItem(8, item(Material.RED_BED, "§c返回大厅"));
      p.getInventory().setHeldItemSlot(4);
      p.sendTitle(winners.contains(p) ? "§6§l胜利！" : "§b本局结束", "§f" + message, 5, 60, 8);
      if (winners.contains(p))
        p.getWorld()
            .spawnParticle(Particle.TOTEM, p.getLocation().add(0, 1, 0), 60, .6, .7, .6, .2);
    }
    sound(Sound.UI_TOAST_CHALLENGE_COMPLETE, .95f);
    refresh();
  }

  void toggleAgain(Player p) {
    if (!members.contains(p) || state != State.RESULTS) return;
    if (!again.add(p)) again.remove(p);
    p.getInventory()
        .setItem(
            0,
            item(
                again.contains(p) ? Material.YELLOW_DYE : Material.LIME_DYE,
                again.contains(p) ? "§e取消再来一局" : "§a再来一局"));
    say("§b" + p.getName() + (again.contains(p) ? " §a选择再来一局" : " §7选择返回大厅"));
  }

  void reset() {
    cleanup();
    entities.forEach(Entity::remove);
    entities.clear();
    changed.forEach((b, data) -> b.setBlockData(data, false));
    changed.clear();
    preparing.clear();
    pinned.forEach(c -> c.removePluginChunkTicket(a));
    pinned.clear();
    ready.clear();
    alive.clear();
    again.clear();
    countdown = -1;
    elapsed = 0;
    state = State.WAITING;
  }

  void shutdown() {
    a.pending.clear();
    state = State.RESULTS;
    for (Player p : List.copyOf(members)) leave(p);
    reset();
    bar.removeAll();
  }

  void pulse() {
    if (state == State.WAITING) {
      if (countdown >= 0 && members.size() >= min && ready.containsAll(members)) {
        if (countdown == 100) {
          if (preparing.values().stream()
              .anyMatch(f -> f.isCompletedExceptionally() || f.isCancelled()))
            throw new IllegalStateException("Failed to load arena");
          if (preparing.values().stream().anyMatch(f -> !f.isDone())) {
            meter("§b正在准备地图  §f" + scene(), .9, BarColor.BLUE);
            return;
          }
        }
        if (countdown % 20 == 0 && countdown > 0) {
          headline("§e" + countdown / 20, "§f全员就绪   §7右键可取消");
          sound(Sound.BLOCK_NOTE_BLOCK_PLING, 1.2f);
        }
        if (--countdown == 0) {
          state = State.PLAYING;
          elapsed = 0;
          alive.addAll(members);
          for (var p : members) {
            Snapshot.clear(p);
            p.getInventory().setHeldItemSlot(0);
            stats.addGame(p.getUniqueId(), p.getName());
          }
          start();
          refresh();
          return;
        }
      }
      for (Player p : members) {
        Location anchor = waiting(p);
        if (p.getLocation().distanceSquared(anchor) > 64
            || p.getLocation().getY() < anchor.getY() - 1.2) warp(p, anchor);
      }
    } else if (state == State.RESULTS) {
      if (results == 185) for (Player p : members) panel(p);
      if (--results <= 0) {
        for (Player p : List.copyOf(members)) if (!again.contains(p)) leave(p);
        if (members.isEmpty()) return;
        reset();
        prepareArena();
        for (Player p : members) {
          Snapshot.clear(p);
          p.getInventory().setHeldItemSlot(0);
          warp(p, waiting(p));
          waitingTools(p);
        }
        say("§b新一局 §f· 请重新准备");
      }
    } else {
      elapsed++;
      update();
      for (Player p : members)
        if (!alive.contains(p)
            && state == State.PLAYING
            && p.getLocation().distanceSquared(spawn(0)) > 110 * 110) warp(p, spawn(0));
    }
    if (a.ticks % 10 == 0) refresh();
  }

  void refresh() {
    if (state == State.WAITING)
      meter(
          countdown > 0
              ? "§a全员准备  §f" + ((countdown + 19) / 20) + " 秒"
              : "§b准备 "
                  + ready.size()
                  + " / "
                  + members.size()
                  + "  §f·  "
                  + (members.size() < min ? "还需 " + (min - members.size()) + " 人" : "全员准备后开始"),
          (double) ready.size() / Math.max(1, members.size()),
          BarColor.BLUE);
    if (state == State.RESULTS)
      meter(
          "§6" + result + "  §f·  " + clock(results) + " 后返厅",
          (double) results / 240,
          BarColor.YELLOW);
    for (Player p : members) {
      List<String> l = new ArrayList<>(List.of("§8━━━━━━━━━━━━━", "§7地图  §f" + scene(), " "));
      switch (state) {
        case WAITING -> {
          l.add("§b等待室   §f" + members.size() + " / " + max);
          for (Player q : members) l.add((ready.contains(q) ? "§a✔ " : "§7○ ") + q.getName());
          l.add(" ");
          l.add(ready.contains(p) ? "§a已准备   §7右键取消" : "§e右键绿染料准备");
        }
        case PLAYING -> {
          l.addAll(details(p));
          if (!alive.contains(p)) l.add("§7观战中");
        }
        case RESULTS -> {
          l.add("§6" + result);
          l.add("§f再来一局  §b" + again.size() + " 人");
          l.add("§7返回大厅  §f" + clock(results));
        }
      }
      l.add("§8━━━━━━━━━━━━━");
      l.add("§b/arcade   §7/leave");
      GameUi.sidebar(p, "mxarc", title, l);
    }
  }
}
