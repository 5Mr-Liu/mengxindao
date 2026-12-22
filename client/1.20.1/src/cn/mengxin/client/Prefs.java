package cn.mengxin.client;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;

/** Private to this game instance. No preference is sent to the server. */
final class Prefs {
  private static final Path FILE =
      FabricLoader.getInstance().getConfigDir().resolve("mengxin-bingo/display.json");
  boolean auto = true,
      time = true,
      others = true,
      fx = true,
      sound = true,
      stars = true,
      scoreboard = false;
  int corner = 1, size = 1, shortcut = 0;
  private static final String SHORTCUTS = " BGKVJ";

  int key() {
    if (shortcut == 0) return Bridge.xaero() ? 'G' : 'B';
    return shortcut > 0 && shortcut < SHORTCUTS.length() ? SHORTCUTS.charAt(shortcut) : -1;
  }

  String keyName() {
    return key() < 0 ? "仅指令" : String.valueOf((char) key());
  }

  static Prefs load() {
    if (Files.isRegularFile(FILE))
      try (Reader r = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
        Prefs p = Bridge.JSON.fromJson(r, Prefs.class);
        if (p != null
            && p.corner >= 0
            && p.corner <= 4
            && p.size >= 0
            && p.size <= 2
            && p.shortcut >= 0
            && p.shortcut <= SHORTCUTS.length()) return p;
      } catch (IOException | RuntimeException ignored) {
      }
    return new Prefs();
  }

  boolean save() {
    Path tmp = FILE.resolveSibling("display.json.tmp");
    try {
      Files.createDirectories(FILE.getParent());
      Files.write(tmp, Bridge.JSON.toJson(this).getBytes(StandardCharsets.UTF_8));
      Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
      return true;
    } catch (IOException e) {
      return false;
    }
  }

  void click() {
    if (!sound) return;
    class_310
        .method_1551()
        .method_1483()
        .method_4873(class_1109.method_47978(class_3417.field_15015, 1f));
  }

  private String yn(boolean on) {
    return on ? "开" : "关";
  }

  String label(int k) {
    switch (k) {
      case 0:
        return "局内棋盘     " + new String[] {"关闭", "左上", "右上", "左下", "右下"}[corner];
      case 1:
        return "棋盘大小     " + new String[] {"小", "中", "大"}[size];
      case 2:
        return "自动打开     " + yn(auto);
      case 3:
        return "显示时间     " + yn(time);
      case 4:
        return "对手记录     " + yn(others);
      case 5:
        return "任务动效     " + yn(fx);
      case 6:
        return "按钮音效     " + yn(sound);
      case 7:
        return "任务星标     " + yn(stars);
      case 8:
        return "侧边计分板     " + yn(scoreboard);
      case 9:
        return "联机快捷键     " + (shortcut == 0 ? "自动 · " : "") + keyName();
      default:
        return "返回棋盘";
    }
  }

  void change(int k) {
    switch (k) {
      case 0:
        corner = (corner + 1) % 5;
        break;
      case 1:
        size = (size + 1) % 3;
        break;
      case 2:
        auto = !auto;
        break;
      case 3:
        time = !time;
        break;
      case 4:
        others = !others;
        break;
      case 5:
        fx = !fx;
        break;
      case 6:
        sound = !sound;
        break;
      case 7:
        stars = !stars;
        break;
      case 8:
        scoreboard = !scoreboard;
        break;
      case 9:
        shortcut = (shortcut + 1) % (SHORTCUTS.length() + 1);
        break;
      default:
        break;
    }
  }
}
