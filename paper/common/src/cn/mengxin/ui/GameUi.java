package cn.mengxin.ui;

import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;

public final class GameUi {

  private GameUi() {}

  /** Create or update the sidebar. Lines accept & color codes. */
  @SuppressWarnings("deprecation")
  public static void sidebar(Player p, String key, String title, List<String> lines) {
    ScoreboardManager mgr = Bukkit.getScoreboardManager();
    if (mgr == null) return;
    Scoreboard sb = p.getScoreboard();
    if (sb == null || sb.equals(mgr.getMainScoreboard())) {
      sb = mgr.getNewScoreboard();
      p.setScoreboard(sb);
    }
    String t = color(title);
    Objective obj = sb.getObjective(key);
    if (obj == null) {
      obj = sb.registerNewObjective(key, "dummy", t);
      obj.setDisplaySlot(DisplaySlot.SIDEBAR);
    } else if (!t.equals(obj.getDisplayName())) {
      obj.setDisplayName(t);
    }
    if (obj.getDisplaySlot() != DisplaySlot.SIDEBAR) obj.setDisplaySlot(DisplaySlot.SIDEBAR);
    int count = Math.min(15, lines.size());
    for (int i = 0; i < 15; i++) {
      String marker =
          ChatColor.values()[i].toString()
              + ChatColor.RESET
              + ChatColor.values()[Math.floorMod(key.hashCode(), 16)];
      String name = key + "_" + i;
      org.bukkit.scoreboard.Team team = sb.getTeam(name);
      if (i >= count) {
        if (team != null) {
          sb.resetScores(marker);
          team.unregister();
        }
        continue;
      }
      if (team == null) {
        team = sb.registerNewTeam(name);
        team.addEntry(marker);
      }
      String message = color(lines.get(i));
      if (message.length() > 62) message = message.substring(0, 62).replaceAll("§$", "");
      if (!message.equals(team.getPrefix())) team.setPrefix(message);
      var score = obj.getScore(marker);
      if (!score.isScoreSet() || score.getScore() != 15 - i) score.setScore(15 - i);
    }
  }

  public static void clearSidebar(Player p, String key) {
    ScoreboardManager mgr = Bukkit.getScoreboardManager();
    if (mgr == null) return;
    Scoreboard sb = p.getScoreboard();
    if (sb == null || sb.equals(mgr.getMainScoreboard())) return;
    Objective obj = sb.getObjective(key);
    if (obj == null) return;
    obj.unregister();
    for (int i = 0; i < 15; i++) {
      var team = sb.getTeam(key + "_" + i);
      if (team != null) team.unregister();
    }
    if (sb.getObjectives().isEmpty() && sb.getTeams().isEmpty())
      p.setScoreboard(mgr.getMainScoreboard());
  }

  public static String current(Player p) {
    String[] plugins = {"MengXinBingo", "MengXinPvP", "MengXinSkyWars", "MengXinTntRun"};
    String[] cmds = {"bingo", "pvp", "sw", "tntrun"};
    for (int i = 0; i < plugins.length; i++) {
      var module = Bukkit.getPluginManager().getPlugin(plugins[i]);
      if (module == null || !module.isEnabled()) continue;
      try {
        if (Boolean.TRUE.equals(
            module.getClass().getMethod("occupied", Player.class).invoke(module, p)))
          return cmds[i];
      } catch (ReflectiveOperationException ignored) {
      }
    }
    return "";
  }

  /** The hub spans the protected square. Shared-world arenas begin at x,z >= 196. */
  public static boolean inHub(Player p) {
    var pos = p.getLocation();
    return p.getWorld().getName().equals("world")
        && Math.abs(pos.getBlockX()) <= 140
        && Math.abs(pos.getBlockZ()) <= 140;
  }

  public static boolean available(Player p) {
    String active = current(p);
    if (!active.isEmpty()) {
      p.sendMessage(color("&e你已在对局中，请先输入 &f/" + active + " leave"));
      return false;
    }
    if (!inHub(p)) {
      p.sendMessage(color("&e请先回到大厅再加入游戏。"));
      return false;
    }
    return true;
  }

  public static String color(String s) {
    return s == null ? "" : ChatColor.translateAlternateColorCodes('&', s);
  }

  public static String strip(String s) {
    return ChatColor.stripColor(color(s));
  }
}
