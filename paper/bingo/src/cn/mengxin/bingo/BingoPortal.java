package cn.mengxin.bingo;

import cn.mengxin.ui.GameUi;
import cn.mengxin.ui.Stats;
import fr.xephi.authme.api.v3.AuthMeApi;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

public final class BingoPortal extends JavaPlugin implements Listener {
  private static final String CH = "mengxin:route";
  private static final String PREFIX = "§6宾果 §8· §f";
  private final Map<Player, String> requests = new IdentityHashMap<>();

  private Path queue, file;
  private Stats stats;
  private long lastError;

  public void onEnable() {
    queue =
        Path.of(getConfig().getString("bridge-directory", "network/fabric/mx-results"))
            .toAbsolutePath()
            .normalize();
    root = queue.getParent().getParent();
    file = getDataFolder().toPath().resolve("stats.yml");
    stats = new Stats(file.toFile());
    var messenger = getServer().getMessenger();
    messenger.registerOutgoingPluginChannel(this, CH);
    messenger.registerIncomingPluginChannel(
        this,
        CH,
        (channel, p, data) -> {
          if (data.length != 39 || !p.isOnline()) return;
          if (!new String(data, StandardCharsets.UTF_8).equals(requests.get(p))) return;
          requests.remove(p);
          var auth = AuthMeApi.getInstance();
          if (!auth.isAuthenticated(p) && auth.isRegistered(p.getName())) auth.forceLogin(p);
          p.sendMessage(PREFIX + "已返回小游戏大厅。");
        });
    getServer().getPluginManager().registerEvents(this, this);
    sync();
    getServer().getScheduler().runTaskTimer(this, this::sync, 10, 10);
    getLogger().info("已接入联机 Bingo 服务。");
  }

  @EventHandler
  public void join(PlayerJoinEvent e) {
    Player p = e.getPlayer();
    Bukkit.getScheduler()
        .runTaskLater(
            this,
            () -> {
              if (!p.isOnline()) return;
              String nonce = "return " + UUID.randomUUID().toString().replace("-", "");
              requests.put(p, nonce);
              p.sendPluginMessage(this, CH, nonce.getBytes(StandardCharsets.UTF_8));
              Bukkit.getScheduler().runTaskLater(this, () -> requests.remove(p), 100);
            },
            16);
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    requests.remove(e.getPlayer());
    waits.remove(e.getPlayer().getUniqueId());
    transfers.remove(e.getPlayer().getUniqueId());
  }

  private final Room[] rooms = new Room[5];
  private final Map<UUID, Wait> waits = new LinkedHashMap<>();
  private final Map<UUID, Long> transfers = new HashMap<>();

  private Path root;
  private int cycle;
  private final Map<UUID, Integer> lastRoom =
      new LinkedHashMap<>(64, 0.75f, true) {
        protected boolean removeEldestEntry(Map.Entry<UUID, Integer> e) {
          return size() > 512;
        }
      };

  private record Wait(int slot, long since) {}

  private record Room(
      int number,
      String phase,
      int online,
      int cap,
      String game,
      boolean late,
      Set<String> members,
      int active,
      String host,
      int ready) {
    String title() {
      return "宾果 0" + number;
    }

    boolean running() {
      return phase.equals("RUNNING");
    }

    boolean standBy() {
      return phase.equals("WAITING");
    }

    boolean playing(Player p) {
      return members.contains(p.getUniqueId().toString());
    }

    boolean available() {
      return online < cap;
    }

    boolean canAdd() {
      return late && active > 0 && members.size() < cap;
    }

    boolean boot() {
      return phase.equals("BOOTING");
    }

    boolean idle() {
      return phase.equals("IDLE");
    }

    boolean locked() {
      return phase.equals("OFFLINE") || phase.equals("BUSY");
    }

    String status() {
      return switch (phase) {
        case "WAITING" -> online == 0 ? "§a可加入" : "§a等待准备";
        case "RUNNING" -> late && canAdd() ? "§e允许中途加入" : "§6进行中";
        case "STARTING", "PREPARING" -> "§6正在开局";
        case "ENDING" -> "§d正在结算";
        case "BOOTING" -> "§e正在启动";
        case "IDLE" -> "§b空闲 · 可开房";
        case "BUSY" -> "§c资源不足，稍后再试";
        default -> "§8暂不可用";
      };
    }

    String legacy() {
      return (idle() ? "WAITING" : boot() ? "PREPARING" : locked() ? "OFFLINE" : phase)
          + "|"
          + online
          + "|"
          + cap;
    }
  }

  public boolean occupied(Player player) {
    return false;
  }

  public String lobbyStatus(String id) {
    if (!id.matches("bingo[1-4]")) return "";
    Room r = rooms[id.charAt(5) - 48];
    return r == null ? "OFFLINE|0|8" : r.legacy();
  }

  private Path dir(int n) {
    return n == 1 ? queue : root.resolve("fabric" + n).resolve("mx-results");
  }

  private boolean fresh(Path f, long max) throws IOException {
    return Files.isRegularFile(f)
        && System.currentTimeMillis() - Files.getLastModifiedTime(f).toMillis() < max;
  }

  private Room poll(int i) throws IOException {
    var folder = dir(i);
    var f = folder.resolve("room.state");
    if (i != 1 && fresh(folder.resolve("stopping"), 25000))
      return new Room(i, "OFFLINE", 0, 8, "", false, Set.of(), 0, "", 0);
    if (fresh(f, 12000)) {
      String[] raw = Files.readString(f).strip().split("\\|", -1);
      if (raw.length == 9 && raw[3].matches("[a-f0-9-]{36}")) {
        var members =
            raw[5].isEmpty() ? Set.<String>of() : new HashSet<>(Arrays.asList(raw[5].split(",")));
        return new Room(
            i,
            raw[0],
            Integer.parseInt(raw[1]),
            Integer.parseInt(raw[2]),
            raw[3],
            raw[4].equals("1"),
            members,
            Integer.parseInt(raw[6]),
            raw[7],
            Integer.parseInt(raw[8]));
      }
    }
    String mode = "OFFLINE";
    if (i != 1 && fresh(root.resolve("pool.alive"), 12000)) {
      mode =
          fresh(folder.resolve("busy"), 30000)
              ? "BUSY"
              : fresh(folder.resolve("start"), 180000) || fresh(folder.resolve("starting"), 180000)
                  ? "BOOTING"
                  : fresh(folder.resolve("backend"), 10000)
                      ? "OFFLINE"
                      : fresh(root.resolve("pool.low"), 8000) ? "BUSY" : "IDLE";
    }
    return new Room(i, mode, 0, 8, "", false, Set.of(), 0, "", 0);
  }

  private void sync() {
    try {
      for (int i = 1; i <= 4; i++) {
        rooms[i] = poll(i);
        if (cycle % 4 == 0 && Files.isDirectory(dir(i))) drain(dir(i));
        if (cycle % 120 == 0 && Files.isDirectory(dir(i)))
          try (var ds = Files.newDirectoryStream(dir(i), "in-*.ticket")) {
            for (Path path : ds) if (!fresh(path, 60000)) Files.deleteIfExists(path);
          }
      }
      cycle++;
      for (var u : new ArrayList<>(waits.keySet())) {
        Player p = Bukkit.getPlayer(u);
        Wait w = waits.get(u);
        if (p == null || !GameUi.inHub(p) || !GameUi.current(p).isEmpty()) {
          waits.remove(u);
          continue;
        }
        Room r = rooms[w.slot];
        if (r.standBy()) {
          waits.remove(u);
          enter(p, r.number, false);
          continue;
        }
        if (r.locked() || System.currentTimeMillis() - w.since > 170000 || !r.boot() && !r.idle()) {
          waits.remove(u);
          p.sendMessage(PREFIX + "§e开房暂未完成，请重新选房。");
          continue;
        }
        if (cycle % 10 == 0)
          p.sendMessage(PREFIX + "0" + w.slot + " 号房启动中，完成后自动加入。§7/bingo cancel 取消");
      }
      transfers.entrySet().removeIf(e -> e.getValue() < System.currentTimeMillis());
      for (Player p : Bukkit.getOnlinePlayers())
        if (p.getOpenInventory().getTopInventory().getHolder() instanceof Browser ui) fill(ui, p);
    } catch (Exception ex) {
      if (System.currentTimeMillis() - lastError > 60000) {
        getLogger().warning("宾果房间同步异常 " + ex);
        lastError = System.currentTimeMillis();
      }
    }
  }

  private void drain(Path queue) throws Exception {
    List<File> files = new ArrayList<>();
    try (DirectoryStream<Path> ds = Files.newDirectoryStream(queue, "*.txt")) {
      for (Path f : ds)
        if (f.getFileName().toString().matches("[a-fA-F0-9-]{36}\\.txt")) files.add(f.toFile());
    }
    files.sort(Comparator.comparingLong(File::lastModified));
    if (!files.isEmpty()) importResult(files.get(0).toPath());
  }

  private boolean valid(Player p) {
    return p.isOnline()
        && p.hasPermission("mxbingo.play")
        && AuthMeApi.getInstance().isAuthenticated(p)
        && GameUi.available(p);
  }

  private static void publish(Path file, String text) throws IOException {
    Files.createDirectories(file.getParent());
    var tmp = file.resolveSibling(file.getFileName() + ".part");
    Files.writeString(tmp, text);
    Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
  }

  private void enter(Player p, int number, boolean watch) {
    if (!valid(p)) return;
    UUID uid = p.getUniqueId();
    long now = System.currentTimeMillis();
    if (transfers.getOrDefault(uid, 0L) > now) return;
    try {
      Room r = rooms[number] = poll(number);
      if (watch && !r.running()) {
        p.sendMessage(PREFIX + "§e本房尚未开局，暂时不能观战。");
        return;
      }
      if (r.locked()) {
        p.sendMessage(PREFIX + r.status() + " §7请选择其他房间。");
        return;
      }
      if (r.idle() || r.boot()) {
        if (r.idle()) {
          publish(dir(number).resolve("start"), String.valueOf(now));
          rooms[number] = poll(number);
        }
        waits.put(uid, new Wait(number, now));
        p.sendMessage(PREFIX + "§e" + r.title() + " 启动中，完成后自动入场。§7/bingo cancel 取消");
        open(p);
        return;
      }
      if (!r.available()) {
        p.sendMessage(PREFIX + "§e该房间在线人数已满，请换房。");
        return;
      }
      String kind = "play";
      if (r.running()) {
        if (r.playing(p)) {
          if (watch) {
            p.sendMessage(PREFIX + "§e你已是本局队员，请点击上方房间重连。");
            return;
          }
          kind = "resume";
        } else if (watch) kind = "watch";
        else if (r.canAdd()) kind = "late";
        else {
          p.sendMessage(PREFIX + "§e本局暂不接收新队员，可选择下方观战或快速匹配。");
          return;
        }
      } else if (!r.standBy()) {
        p.sendMessage(PREFIX + "§e正在切换对局，请稍后再试。");
        return;
      }
      waits.remove(uid);
      publish(
          dir(number).resolve("in-" + uid + ".ticket"), kind + " " + r.game + " " + (now + 30000));
      if (!watch) lastRoom.put(uid, number);
      transfers.put(uid, now + 3500);
      p.closeInventory();
      p.sendMessage(
          PREFIX
              + (watch
                  ? "§b正在观战 "
                  : kind.equals("resume")
                      ? "§a正在重连 "
                      : kind.equals("late") ? "§a正在中途加入 " : "§a正在加入 ")
              + r.title());
      p.sendPluginMessage(
          this, CH, (number == 1 ? "bingo" : "bingo" + number).getBytes(StandardCharsets.UTF_8));
    } catch (IOException e) {
      getLogger().warning("进入宾果失败 " + e);
      p.sendMessage(PREFIX + "§c房间状态更新失败，请重试。");
    }
  }

  private void quick(Player p) {
    if (!valid(p)) return;
    int best = 0, max = -1, boot = 0, idle = 0;
    Integer prior = lastRoom.get(p.getUniqueId());
    if (prior != null) {
      Room r = rooms[prior];
      if (r.running() && r.playing(p) && r.available()) {
        enter(p, prior, false);
        return;
      }
    }
    for (int i = 1; i <= 4; i++) {
      Room r = rooms[i];
      if (r.running() && r.playing(p) && r.available()) {
        enter(p, i, false);
        return;
      }
      if (r.standBy() && r.available() && r.online > max) {
        best = i;
        max = r.online;
      }
      if (boot == 0 && r.boot()) boot = i;
      if (idle == 0 && r.idle()) idle = i;
    }
    int pick = best != 0 ? best : boot != 0 ? boot : idle;
    if (pick != 0) enter(p, pick, false);
    else {
      p.sendMessage(PREFIX + "§e暂无等待房，可手动选择允许中途加入的房间。");
      open(p);
    }
  }

  private void cancel(Player p) {
    if (waits.remove(p.getUniqueId()) != null) p.sendMessage(PREFIX + "§7已取消开房等待。");
  }

  private final class Browser implements InventoryHolder {
    private final Inventory inv = Bukkit.createInventory(this, 45, "§8宾果  §5◆ §8选择房间");

    public Inventory getInventory() {
      return inv;
    }
  }

  private ItemStack icon(Material type, String name, String... lore) {
    var it = new ItemStack(type);
    var m = it.getItemMeta();
    m.setDisplayName(name);
    m.setLore(Arrays.asList(lore));
    m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
    it.setItemMeta(m);
    return it;
  }

  private void open(Player p) {
    if (!valid(p)) return;
    if (p.getOpenInventory().getTopInventory().getHolder() instanceof Browser b) {
      fill(b, p);
      return;
    }
    var b = new Browser();
    fill(b, p);
    p.openInventory(b.inv);
  }

  private void fill(Browser b, Player p) {
    var inv = b.inv;
    var w = waits.get(p.getUniqueId());
    inv.setItem(
        4,
        icon(
            Material.COMPASS,
            "§a§l快速匹配",
            "§7优先重连原对局，再匹配等待中的玩家",
            "§7没有空房时自动开房，不会自动进入观战",
            "§e点击开始匹配"));
    for (int i = 1; i <= 4; i++) {
      Room r = rooms[i];
      int slot = 8 + 2 * i;
      boolean back = r.running() && r.playing(p);
      Material tile =
          r.locked()
              ? Material.GRAY_CONCRETE
              : back
                  ? Material.EMERALD_BLOCK
                  : r.idle()
                      ? Material.LIGHT_BLUE_CONCRETE
                      : r.boot()
                          ? Material.CLOCK
                          : r.standBy()
                              ? Material.LIME_CONCRETE
                              : r.running() && r.canAdd()
                                  ? Material.YELLOW_CONCRETE
                                  : Material.ORANGE_CONCRETE;
      String hint =
          r.locked()
              ? "§8暂时不可用"
              : !r.available()
                  ? "§c房间已满"
                  : back
                      ? "§a点击重连，保留棋盘和队伍"
                      : r.idle()
                          ? "§b点击创建新房间"
                          : r.boot()
                              ? "§e点击排队，启动后自动入场"
                              : r.standBy()
                                  ? "§a点击加入等待区"
                                  : r.running() && r.canAdd()
                                      ? "§e点击加入人数较少的队伍"
                                      : r.running() ? "§7已锁定，可点击下方观战" : "§7请等待本轮切换";
      inv.setItem(
          slot,
          icon(
              tile,
              "§f§l" + r.title() + "  " + r.status(),
              "§7在线 §f"
                  + r.online
                  + " / "
                  + r.cap
                  + "   §7参赛 §f"
                  + r.active
                  + (r.standBy() ? "   §7就绪 §a" + r.ready : ""),
              "§7房主 §f" + (r.host.isBlank() ? "等待玩家" : r.host),
              "§7中途加入 " + (r.late ? "§a开启" : "§c关闭"),
              "",
              hint));
      inv.setItem(
          slot + 9,
          icon(
              r.running() ? Material.ENDER_EYE : Material.GRAY_STAINED_GLASS_PANE,
              "§b观战 0" + i,
              (r.running() ? (back ? "§7你是参赛者，请从上方重连" : "§e点击观战，不会加入队伍") : "§8开局后可观战"),
              "§7输入 /hub 返回大厅"));
    }
    for (int k = 27; k < 36; k++) inv.setItem(k, icon(Material.PURPLE_STAINED_GLASS_PANE, " "));
    inv.setItem(36, icon(Material.ARROW, "§b返回小游戏菜单", "§7选择其他玩法"));
    inv.setItem(
        38,
        icon(
            Material.BOOK,
            "§d玩法与房间规则",
            "§75×5 任务棋盘，横、竖、对角线均计分",
            "§7胜利条件以当前房间的开局设置为准",
            "§7右键指南针选队与准备，/mxroom 查看房间",
            "§7房主可切换中途加入，新队员共享队伍进度",
            "§7/mxend 投票结束，/hub 个人离开",
            "§e点击查看常用指令"));
    inv.setItem(
        40,
        w == null
            ? icon(Material.SUNFLOWER, "§e刷新房间", "§7房间状态自动更新")
            : icon(
                Material.BARRIER,
                "§c取消等待 0" + w.slot,
                "§7已等 " + (System.currentTimeMillis() - w.since) / 1000 + " 秒",
                "§e点击取消自动入场"));
    inv.setItem(42, icon(Material.PAPER, "§a我的战绩", "§7所有房间合并统计", "§e点击查看"));
    inv.setItem(44, icon(Material.GOLD_INGOT, "§6宾果排行榜", "§7按获胜场次排名", "§e点击查看"));
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void click(InventoryClickEvent e) {
    if (!(e.getView().getTopInventory().getHolder() instanceof Browser b)) return;
    e.setCancelled(true);
    if (!(e.getWhoClicked() instanceof Player p)
        || e.getClick() != ClickType.LEFT && e.getClick() != ClickType.RIGHT) return;
    int k = e.getRawSlot();
    Bukkit.getScheduler()
        .runTask(
            this,
            () -> {
              if (!p.isOnline() || p.getOpenInventory().getTopInventory() != b.inv || !valid(p))
                return;
              for (int i = 1; i <= 4; i++) {
                if (k == 8 + i * 2 || k == 17 + i * 2) {
                  enter(p, i, k == 17 + i * 2);
                  return;
                }
              }
              if (k == 4) {
                quick(p);
                return;
              }
              if (k == 40) {
                cancel(p);
                sync();
                return;
              }
              if (k == 36 || k == 38 || k == 42 || k == 44) {
                p.closeInventory();
                if (k == 36) {
                  cancel(p);
                  p.performCommand("menu");
                }
                if (k == 38)
                  p.sendMessage(
                      PREFIX
                          + "§b/bingo §f选房  §b/mxroom §f选队和房间设置  §b/ready §f准备  §b/mxboard §f棋盘  §b/mxscores §f得分  §b/mxend §f投票结束  §b/hub §f离开");
                if (k == 42) p.performCommand("bingo stats");
                if (k == 44)
                  p.performCommand(
                      Bukkit.getPluginManager().isPluginEnabled("MengXinLobby")
                          ? "mxplay ranks bingo"
                          : "bingo top");
              }
            });
  }

  @EventHandler
  public void drag(InventoryDragEvent e) {
    if (e.getView().getTopInventory().getHolder() instanceof Browser) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void exitWait(PlayerCommandPreprocessEvent e) {
    Player p = e.getPlayer();
    if (!waits.containsKey(p.getUniqueId())) return;
    String raw = e.getMessage().toLowerCase(Locale.ROOT).strip();
    if (raw.equals("/leave")) {
      cancel(p);
      e.setCancelled(true);
    } else if (raw.equals("/hub")
        || raw.equals("/lobby")
        || raw.startsWith("/mxplay ") && !raw.startsWith("/mxplay bingo")) cancel(p);
  }

  private void importResult(Path f) throws Exception {
    if (Files.isSymbolicLink(f) || Files.size(f) > 16384) throw new IOException("无效结算文件");
    String token = f.getFileName().toString().replace(".txt", "");
    var doc = new YamlConfiguration();
    if (Files.exists(file)) doc.load(file.toFile());
    String marker = "_rounds." + token;
    if (!doc.contains(marker)) {
      Set<UUID> seen = new HashSet<>();
      for (String line : Files.readAllLines(f)) {
        String[] s = line.split("\t");
        if (s.length != 5 || !s[0].matches("[A-Za-z0-9_]{1,16}") || !s[1].matches("[01]"))
          throw new IOException("无效战绩记录");
        UUID id =
            UUID.nameUUIDFromBytes(("OfflinePlayer:" + s[0]).getBytes(StandardCharsets.UTF_8));
        if (!seen.add(id)) continue;
        String k = id + ".";
        boolean win = s[1].equals("1");
        doc.set(k + "name", s[0]);
        doc.set(k + "games", doc.getInt(k + "games") + 1);
        int streak = win ? doc.getInt(k + "streak") + 1 : 0;
        doc.set(k + "streak", streak);
        doc.set(k + "bestStreak", Math.max(streak, doc.getInt(k + "bestStreak")));
        doc.set(k + "wins", doc.getInt(k + "wins") + (win ? 1 : 0));
        doc.set(k + "lastCells", Integer.parseInt(s[2]));
        doc.set(k + "lastLines", Integer.parseInt(s[3]));
        doc.set(k + "lastTime", Integer.parseInt(s[4]));
      }
      doc.set(marker, System.currentTimeMillis());
      var keys = doc.getConfigurationSection("_rounds").getKeys(false);
      if (keys.size() > 512) doc.set("_rounds." + keys.iterator().next(), null);
      Path next = file.resolveSibling("stats.yml.new");
      doc.save(next.toFile());
      Files.move(next, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      stats = new Stats(file.toFile());
      getLogger().info("已同步原模组结算 " + token + " 共 " + seen.size() + " 位玩家");
    }
    Files.move(
        f,
        f.resolveSibling(token + ".done"),
        StandardCopyOption.REPLACE_EXISTING,
        StandardCopyOption.ATOMIC_MOVE);
  }

  @Override
  public boolean onCommand(CommandSender s, Command cmd, String alias, String[] args) {
    String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
    if (sub.equals("stats")) {
      var x =
          args.length > 1
              ? stats.byName(args[1])
              : s instanceof Player p ? stats.get(p.getUniqueId()) : null;
      if (x == null) s.sendMessage(PREFIX + "暂无战绩。");
      else
        s.sendMessage(
            PREFIX
                + "§e"
                + (x.name.equals("?") ? s.getName() : x.name)
                + " §f参赛 "
                + x.games
                + "  §a获胜 "
                + x.wins
                + "  §b连胜 "
                + x.streak
                + "  §6最佳 "
                + x.bestStreak);
    } else if (sub.equals("top")) {
      int rank = 0;
      s.sendMessage(PREFIX + "联机排行榜");
      for (var x : stats.top(args.length > 1 ? args[1] : "wins", 10))
        s.sendMessage(
            "§e"
                + (++rank)
                + "  §f"
                + x.name
                + "   §a"
                + x.wins
                + " 胜  §7"
                + x.games
                + " 局  §b最高连胜 "
                + x.bestStreak);
    } else if (s instanceof Player p) {
      if (Set.of("leave", "cancel").contains(sub)) cancel(p);
      else if (Set.of("j", "join", "spectate", "watch", "quick").contains(sub)) {
        boolean watch = sub.equals("spectate") || sub.equals("watch");
        String pick = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (pick.matches("(bingo)?[1-4]")) enter(p, pick.charAt(pick.length() - 1) - 48, watch);
        else if (watch || !pick.isEmpty()) open(p);
        else quick(p);
      } else open(p);
    } else for (int i = 1; i <= 4; i++) s.sendMessage(rooms[i].title() + " " + rooms[i].legacy());
    return true;
  }
}
