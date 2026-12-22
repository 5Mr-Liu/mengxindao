package cn.mengxin.voice;

import com.alessiodp.parties.api.Parties;
import com.andrei1058.bedwars.api.BedWars;
import fr.xephi.authme.api.v3.AuthMeApi;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;
import me.aymanisam.hungergames.HungerGames;
import me.aymanisam.hungergames.handlers.GameSequenceHandler;
import me.aymanisam.hungergames.handlers.TeamsHandler;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

public final class VoiceMenu extends JavaPlugin implements Listener {
  static final String CH = "mengxin:voice";
  final Map<UUID, String[]> views = new HashMap<>();
  private long warning;

  public void onEnable() {
    var m = getServer().getMessenger();
    m.registerOutgoingPluginChannel(this, CH);
    m.registerIncomingPluginChannel(
        this,
        CH,
        (channel, p, b) -> {
          String data = new String(b, StandardCharsets.UTF_8);
          if (data.equals("O")) {
            open(p);
            return;
          }
          String[] f = data.split("\t", -1);
          if (f.length == 7 && f[0].equals("R")) {
            views.put(p.getUniqueId(), f);
            Inventory inv = p.getOpenInventory().getTopInventory();
            if (inv.getHolder() instanceof Panel) draw(p, inv);
          }
        });
    Bukkit.getPluginManager().registerEvents(this, this);
    getCommand("mxvoice")
        .setExecutor(
            (s, c, n, a) -> {
              if (s instanceof Player p) open(p);
              return true;
            });
    Bukkit.getScheduler()
        .runTaskTimer(
            this,
            () -> {
              for (Player p : Bukkit.getOnlinePlayers()) {
                try {
                  state(p);
                } catch (Exception | LinkageError failure) {
                  send(p, "X");
                  if (System.currentTimeMillis() > warning) {
                    warning = System.currentTimeMillis() + 30000;
                    getLogger().warning("Voice paused: " + failure);
                  }
                }
              }
            },
            1,
            5);
  }

  @EventHandler
  public void quit(PlayerQuitEvent e) {
    views.remove(e.getPlayer().getUniqueId());
  }

  boolean auth(Player p) {
    return Bukkit.getPluginManager().getPlugin("AuthMe") == null
        || Bukkit.getPluginManager().isPluginEnabled("AuthMe")
            && AuthMeApi.getInstance().isAuthenticated(p);
  }

  void send(Player p, String text) {
    p.sendPluginMessage(this, CH, text.getBytes(StandardCharsets.UTF_8));
  }

  void state(Player p) throws Exception {
    if (!auth(p)) {
      send(p, "X");
      return;
    }
    var party = Parties.getApi().getPartyOfPlayer(p.getUniqueId());
    String roster =
        party == null
            ? ""
            : party.getMembers().stream().map(UUID::toString).collect(Collectors.joining(","));
    send(p, "S\t" + (party == null ? "" : party.getId()) + "\t" + game(p) + "\t" + roster);
  }

  String game(Player p) throws ReflectiveOperationException {
    var pm = Bukkit.getPluginManager();
    if (pm.isPluginEnabled("BedWars1058")) {
      var bw = Bukkit.getServicesManager().load(BedWars.class);
      var a = bw.getArenaUtil().getArenaByPlayer(p);
      if (a != null) {
        String base = "bw/" + a.getArenaName() + "/";
        if (a.isSpectator(p)) return base + "spec\t起床战争 · 观战";
        var team = a.getTeam(p);
        if (team == null) return "\t起床等待室";
        return base + team.getName() + "\t起床战争 · " + team.getName();
      }
    }
    for (String name : List.of("MengXinSkyWars", "MengXinArcade", "MengXinPvP", "MengXinTntRun")) {
      var mod = pm.getPlugin(name);
      if (mod == null || !mod.isEnabled()) continue;
      if (name.equals("MengXinPvP") || name.equals("MengXinTntRun")) {
        if (!Boolean.TRUE.equals(mod.getClass().getMethod("occupied", Player.class).invoke(mod, p)))
          continue;
        if (name.equals("MengXinPvP")) return "-\t决斗 · 单人对战";
        var arena = mod.getClass().getMethod("byPlayer", Player.class).invoke(mod, p);
        return "room/tnt/" + arena.getClass().getField("id").get(arena) + "\tTNT 跑 · 同房";
      }
      String side = (String) mod.getClass().getMethod("voiceSide", Player.class).invoke(mod, p);
      if (!side.isEmpty()) return side;
    }
    String w = p.getWorld().getName();
    if (w.equals("hg1")
        && pm.isPluginEnabled("HungerGames")
        && Boolean.TRUE.equals(HungerGames.gameStarted.get(w))) {
      var alive = GameSequenceHandler.playersAlive.get(w);
      if (alive == null || !alive.contains(p)) return "hg/" + w + "/spec\t饥饿游戏 · 观战";
      var teams = TeamsHandler.teams.get(w);
      if (teams != null)
        for (int i = 0; i < teams.size(); i++)
          if (teams.get(i).contains(p)) return "hg/" + w + "/" + i + "\t饥饿游戏 · 第 " + (i + 1) + " 队";
      return "-\t饥饿游戏 · 单人对战";
    }
    return p.getGameMode() == GameMode.SPECTATOR ? "-\t观战隔离" : "\t大厅";
  }

  static final class Panel implements InventoryHolder {
    final Inventory inv = Bukkit.createInventory(this, 45, "§8云庭  §3◆  §8队伍语音");

    public Inventory getInventory() {
      return inv;
    }
  }

  void open(Player p) {
    if (!auth(p)) return;
    Panel panel = new Panel();
    draw(p, panel.inv);
    p.openInventory(panel.inv);
  }

  void item(Inventory inv, int slot, Material mat, String title, String... lore) {
    var i = new ItemStack(mat);
    var meta = i.getItemMeta();
    meta.setDisplayName(title);
    meta.setLore(Arrays.asList(lore));
    i.setItemMeta(meta);
    inv.setItem(slot, i);
  }

  void draw(Player p, Inventory inv) {
    var a =
        views.getOrDefault(
            p.getUniqueId(), new String[] {"R", "auto", "正在同步…", "等待代理连接", "", "false", "false"});
    boolean listen = Boolean.parseBoolean(a[5]);
    for (int i = 0; i < 45; i++)
      if (i < 9 || i >= 36 || i % 9 == 0 || i % 9 == 8)
        item(inv, i, Material.GRAY_STAINED_GLASS_PANE, " ");
    for (int i : new int[] {1, 7, 37, 43}) item(inv, i, Material.CYAN_STAINED_GLASS_PANE, " ");
    item(
        inv,
        4,
        Material.NOTE_BLOCK,
        "§b§l" + a[2],
        "§f" + a[3],
        "§7" + (listen ? "仅收听" : "允许发言") + "  §8·  §7状态自动刷新",
        "§7比赛时锁定本方，观战独立");
    String[] modes = {"auto", "party", "team", "off"}, titles = {"智能切换", "好友队伍", "游戏阵营", "断开语音"};
    Material[] icons = {Material.COMPASS, Material.ENDER_PEARL, Material.SHIELD, Material.BARRIER};
    String[][] desc = {
      {"有阵营时自动跟随本队", "离开比赛后自动回到好友队伍"},
      {"大厅与宾果等候区可跨服通话", a[6].equals("true") ? "已加入好友队伍" : "先点下方的组队按钮"},
      {"对战中只与本方交流", "休闲小游戏可主动加入同房频道"},
      {"停止发送，同时停止收听", "点任意频道即可恢复"}
    };
    for (int i = 0; i < 4; i++) {
      boolean chosen = a[1].equals(modes[i]);
      int k = 10 + 2 * i;
      item(
          inv,
          k,
          icons[i],
          (chosen ? "§a§l✔ " : "§b§l") + titles[i],
          "§7" + desc[i][0],
          "§7" + desc[i][1],
          "",
          chosen ? "§a当前偏好" : "§e点击切换");
      item(
          inv,
          k + 9,
          chosen ? Material.LIME_STAINED_GLASS_PANE : Material.LIGHT_GRAY_STAINED_GLASS_PANE,
          (chosen ? "§a已选  " : "§7选择  ") + titles[i]);
    }
    item(
        inv,
        28,
        Material.WRITABLE_BOOK,
        "§e§l组队",
        "§7/party create 队名",
        "§7/party invite 玩家",
        "§7/party accept",
        "§e点击打开队伍操作");
    var names = new ArrayList<String>();
    if (a[4].isEmpty()) names.add("§7暂无已连接成员");
    else for (String s : a[4].split(",")) names.add("§a● §f" + s);
    item(inv, 30, Material.PLAYER_HEAD, "§b§l频道成员", names.toArray(String[]::new));
    item(
        inv,
        32,
        listen ? Material.RED_DYE : Material.LIME_DYE,
        listen ? "§6仅收听" : "§a允许发言",
        "§7只影响服务器转发，不改变设备状态",
        listen ? "§e点击恢复发言" : "§e点击切换为仅收听");
    item(
        inv,
        34,
        Material.BOOK,
        "§e§l按键与自动语音",
        "§7按 V 打开 Plasmo Voice 设置",
        "§7选择激活方式并绑定说话键",
        "§7也可选语音激活并调整灵敏度",
        "§7原版客户端可正常游戏，语音需模组",
        "§e点击查看操作提示");
    item(inv, 40, Material.OAK_DOOR, "§c关闭面板", "§7任意房间输入 /yy 重新打开");
  }

  @EventHandler
  public void click(InventoryClickEvent e) {
    if (!(e.getView().getTopInventory().getHolder() instanceof Panel)) return;
    e.setCancelled(true);
    if (!(e.getWhoClicked() instanceof Player p)) return;
    int slot = e.getRawSlot();
    Bukkit.getScheduler()
        .runTask(
            this,
            () -> {
              if (!(p.getOpenInventory().getTopInventory().getHolder() instanceof Panel)) return;
              String cmd =
                  switch (slot) {
                    case 10, 19 -> "auto";
                    case 12, 21 -> "party";
                    case 14, 23 -> "team";
                    case 16, 25 -> "off";
                    case 32 -> "listen";
                    case 34 -> "help";
                    default -> "";
                  };
              if (!cmd.isEmpty()) send(p, "U\t" + cmd);
              if (slot == 28 || slot == 34 || slot == 40) p.closeInventory();
              if (slot == 28) {
                var line =
                    net.kyori.adventure.text.Component.text(
                        "组队  ", net.kyori.adventure.text.format.NamedTextColor.AQUA);
                String[] titles = {"建队", "邀请", "接受邀请", "查看成员", "离开队伍"};
                String[] actions = {
                  "/party create ", "/party invite ", "/party accept", "/party info", "/party leave"
                };
                for (int i = 0; i < titles.length; i++)
                  line =
                      line.append(
                          net.kyori.adventure.text.Component.text(
                                  " [" + titles[i] + "] ",
                                  net.kyori.adventure.text.format.NamedTextColor.YELLOW)
                              .clickEvent(
                                  i < 2 || i == 4
                                      ? net.kyori.adventure.text.event.ClickEvent.suggestCommand(
                                          actions[i])
                                      : net.kyori.adventure.text.event.ClickEvent.runCommand(
                                          actions[i])));
                p.sendMessage(line);
              }
            });
  }

  @EventHandler
  public void drag(InventoryDragEvent e) {
    if (e.getView().getTopInventory().getHolder() instanceof Panel) e.setCancelled(true);
  }
}
