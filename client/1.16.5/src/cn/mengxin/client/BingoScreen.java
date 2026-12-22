package cn.mengxin.client;

import static cn.mengxin.client.Style.tr;

import cn.mengxin.client.Bridge.*;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.*;
import net.minecraft.*;

final class BingoScreen extends class_437 {
  private final class_310 client = class_310.method_1551();
  private final class_327 font = client.field_1772;
  private static final int WHITE = 0xfff5f5f5,
      YELLOW = 0xfff4f289,
      CYAN = 0xff9cdee0,
      GREEN = 0xff96fe87,
      GREY = 0xffbbbbbd;
  private static final Map<String, class_1799> stacks = new HashMap<>();
  private class_2960 scene;
  private static final Map<String, class_2960> sprites = new HashMap<>();
  private int height = 874, dy, xm, ym, mode, offset, scoreRow;
  private float sx, sy, ox, oy;
  private final Prefs pref = Bridge.prefs;
  private boolean confirm, saved = true;
  private long lastSave;
  private boolean dragging;
  private int maxOffset, thumbTop, thumbHeight, grab;
  private long settledAt;
  private boolean ended;
  private String selected;
  private int listStart;
  private Player rival;
  private String watch;
  private class_4587 m;
  private State s;
  private Player self;

  BingoScreen(boolean scores) {
    super(new class_2585("宾果"));
    mode = scores ? 1 : 0;
  }

  public boolean method_25421() {
    return false;
  }

  public void method_25432() {
    scene = null;
  }

  private void fill(int x, int y, int w, int h, int color) {
    class_332.method_25294(m, x, y, x + w, y + h, color);
  }

  private void pose(double x, double y, float scale, float degrees, double z) {
    m.method_22903();
    m.method_22904(x, y, z);
    if (degrees != 0) {
      float a = (float) Math.toRadians(degrees);
      m.method_22907(new class_1158(0, 0, (float) Math.sin(a / 2), (float) Math.cos(a / 2)));
    }
    m.method_22905(scale, scale, 1);
  }

  private void blit(class_2960 tex, int x, int y, int u, int v, int w, int h, int tw, int th) {
    RenderSystem.enableBlend();
    RenderSystem.defaultBlendFunc();
    RenderSystem.color4f(1, 1, 1, 1);
    client.method_1531().method_22813(tex);
    class_332.method_25290(m, x, y, (float) u, (float) v, w, h, tw, th);
  }

  private void sprite(String key, int x, int y, int w, int h, int sourceWidth, int sourceHeight) {
    class_2960 texture = sprites.computeIfAbsent(key, Style::sprite);
    m.method_22903();
    m.method_22904(x, y, 0);
    m.method_22905(w / (float) sourceWidth, h / (float) sourceHeight, 1);
    blit(texture, 0, 0, 0, 0, sourceWidth, sourceHeight, sourceWidth, sourceHeight);
    m.method_22909();
  }

  private void button(boolean next, int x, int y, int w, int h) {
    String key = next ? "button_game_continue" : "button_game_generic";
    if (next && (!s.ending && !s.preview || s.queued || s.spectator)) key += "_inactive";
    else if (over(x, y, w, h)) key += "_focused";
    sprite(key, x, y, w, h, 200, next ? 40 : 20);
  }

  private void write(String str, int col) {
    font.method_1729(m, str, 0, 0, col);
  }

  private float fit(String str, float scale, float maxWidth) {
    return Math.min(scale, maxWidth / Math.max(1, font.method_1727(str)));
  }

  private float line(String str, float x, float y, float scale, int col) {
    pose(x, y, scale, 0, 0);
    write(str, col);
    m.method_22909();
    return x + font.method_1727(str) * scale;
  }

  private void center(
      String str, float x, float y, float scale, int col, float angle, boolean shadow) {
    pose(x, y, scale, angle, 1);
    m.method_22904(-font.method_1727(str) * .5, -4, 0);
    if (shadow) {
      m.method_22904(.7, .7, 0);
      write(str, 0xff23232b);
      m.method_22904(-.7, -.7, .1);
    }
    write(str, col);
    m.method_22909();
  }

  private void title(String str, int x, int y) {
    center(str, x, y, 2.72f, WHITE, 0, true);
  }

  private void head(String name, float x, float y, int side) {
    class_640 p = client.method_1562().method_2874(name);
    if (p == null) return;
    pose(x, y, side / 8f, 0, 2);
    blit(p.method_2968(), 0, 0, 8, 8, 8, 8, 64, 64);
    blit(p.method_2968(), 0, 0, 40, 8, 8, 8, 64, 64);
    m.method_22909();
  }

  private void item(int slot, int cx, int cy, int side) {
    if (slot < 0 || slot >= 25) return;
    String id = s.items[slot];
    if (s.kinds != null && "hidden".equals(s.kinds[slot])) {
      sprite("image_hidden", cx - side / 2, cy - side / 2, side, side, 16, 16);
      return;
    }
    class_1799 stack = stacks.get(id);
    if (stack == null) {
      if (stacks.size() > 384) stacks.clear();
      stack = new class_1799((class_1792) class_2378.field_11142.method_10223(new class_2960(id)));
      stacks.put(id, stack);
    }
    int x = cx - side / 2, y = cy - side / 2;
    RenderSystem.pushMatrix();
    RenderSystem.translated(ox + x * sx, oy + y * sy, 0);
    RenderSystem.scalef(sx * side / 16f, sy * side / 16f, 1);
    client.method_1480().method_4010(stack, 0, 0);
    RenderSystem.popMatrix();
  }

  private boolean over(int x, int y, int w, int h) {
    return xm >= x && ym >= y && xm < x + w && ym < y + h;
  }

  private void outline(int x, int y, int w, int h, int c) {
    fill(x, y, w, 2, c);
    fill(x, y + h - 2, w, 2, c);
    fill(x, y, 2, h, c);
    fill(x + w - 2, y, 2, h, c);
  }

  private void tab(int n, String str, int x) {
    boolean selected = mode == n;
    int y = selected ? 0 : 11;
    fill(x, y, 512, 65 - y, 0xff192133);
    fill(x + 3, y + 3, 506, 60 - y, 0xffacb5c3);
    fill(
        x + 6,
        y + 6,
        500,
        55 - y,
        selected ? 0xff67738a : over(x, y, 512, 65 - y) ? 0xff363c49 : 0xff11131a);
    if (selected) {
      fill(x + 6, 59, 500, 7, 0xff67738a);
      fill(x + 231, 60, 50, 3, WHITE);
    }
    title(str, x + 256, selected ? 34 : 39);
  }

  private static String two(int k) {
    return k < 10 ? "0" + k : "" + k;
  }

  private static String clock(int sec) {
    return sec / 3600 + ":" + two(sec / 60 % 60) + ":" + two(sec % 60);
  }

  private boolean won(Player p) {
    if (p != null && s.ending)
      for (Event e : s.events) if (e.kind.equals("win") && e.name.equals(p.name)) return true;
    return false;
  }

  private void star(int x, int y, int size) {
    if (!pref.stars) return;
    pose(x - 3, y - 2, 1, 0, 248);
    sprite("image_frame_advancement", 0, 0, size * 3, size * 3, 20, 20);
    m.method_22909();
  }

  private void populated(Player p, int x, int y, boolean small) {
    long t = System.nanoTime();
    long[] flash = p == null ? null : Bridge.flashes.get(p.name);
    long[] strokes = p == null ? null : Bridge.strokes.get(p.name);
    boolean[] lit = new boolean[25];
    if (pref.fx && strokes != null)
      for (int j = 0; j < 12; j++) {
        long dt = t - strokes[j];
        if (strokes[j] != 0 && dt > 0 && dt < 1350000000L)
          for (int i : Bridge.lines[j]) lit[i] = true;
      }
    for (int i = 0; i < 25; i++) {
      int xx = x + (i % 5) * 55, yy = y + (i / 5) * 55 + 1;
      boolean done = p != null && p.done.charAt(i) == '1';
      if (done) fill(xx, yy, 50, 50, lit[i] ? 0xffb5ff77 : 0xff82fc69);
      if (!small && over(xx, yy, 50, 50)) fill(xx, yy, 50, 50, 0x55ffffff);
      if (lit[i]) outline(xx, yy, 50, 50, 0xfffff9ad);
      if (p == self && s.tracked == i && !done) outline(xx, yy, 50, 50, 0xffffdf5b);
      int side = 44;
      if (pref.fx && flash != null && flash[i] != 0) {
        double dt = (t - flash[i]) / 550000000d;
        if (dt > 0 && dt < 1) side += (int) (7 * Math.sin(dt * Math.PI));
      }
      item(i, xx + 25, yy + 25, side);
      if (s.special(i)) star(xx - 1, yy - 2, 18);
      if (s.counts != null && i < s.counts.length && s.counts[i] > 1) {
        String num = Integer.toString(s.counts[i]);
        int x0 = xx + 49 - num.length() * 12;
        line(num, x0 + 2, yy + 32, 2.02f, 0xff121222);
        line(num, x0, yy + 30, 2.02f, WHITE);
      }
    }
  }

  void overlay(class_4587 ctx) {
    m = ctx;
    s = Bridge.state;
    self = s.find(s.you);
    int w = client.method_22683().method_4486(), h = client.method_22683().method_4502();
    float k = new float[] {.58f, .76f, .94f}[pref.size];
    sx = sy = Math.min(w / 1920f, h / 960f) * k;
    int x = pref.corner == 2 || pref.corner == 4 ? (int) (w / sx) - 365 : 24;
    int y = pref.corner >= 3 ? (int) (h / sy) - 534 : 24;
    m.method_22903();
    m.method_22905(sx, sy, 1);
    sprite(skin(self, "yellow"), x, y, 336, 364, 122, 132);
    String title =
        s.preview ? self.name : self.count() + "/25   " + self.lines + "/" + s.target() + "  线";
    line(title, x + 33, y + 32, fit(title, 2.35f, 185), ink(self));
    populated(self, x + 33, y + 60, true);
    String extra =
        s.preview
            ? (s.queued ? "已准备，等待其他玩家" : "/ready  准备   ·   " + pref.keyName() + "  棋盘")
            : s.tracked >= 0 && s.tracked < 25 ? "追踪  " + s.labels[s.tracked] : s.rules();
    float scale = fit(extra, 2.78f, 319);
    fill(x + 4, y + 368, 327, 43, 0xbb101219);
    center(extra, x + 167, y + 390, scale, WHITE, 0, false);
    m.method_22909();
  }

  private static String skin(Player p, String defaultSkin) {
    if (p != null
        && p.color != null
        && p.color.matches("red|blue|aqua|yellow|gray|green|orange|pink")) return "card_" + p.color;
    return "card_" + defaultSkin;
  }

  private static int ink(Player p) {
    String color = p == null ? "" : p.color;
    return "red".equals(color) || "gray".equals(color) || "green".equals(color)
        ? 0xfff7d873
        : 0xff302331;
  }

  private void board(Player p, int x, boolean mine) {
    int y = 347 + dy;
    boolean win = won(p);
    String label = p == null ? "待加入" : p.name;
    line(label, x, y - 28, fit(label, 2.22f, 191), ink(p));
    if (win) {
      double progress = Math.min(1.0, (System.nanoTime() - settledAt) / 850000000d);
      float bounce = pref.fx ? (float) (.38 * Math.sin(progress * Math.PI)) : 0;
      center(tr("card.winner"), x + 248, y - 51, 2.35f + bounce, 0xffc3f1b4, 14, true);
    }

    populated(p, x, y, false);
  }

  private void boards() {
    int t = s.elapsed;
    center(
        t / 3600 + "h " + two(t / 60 % 60) + "m " + two(t % 60) + "s",
        200,
        194 + dy,
        3.95f,
        0xffc2f5b7,
        -14,
        true);
    center(tr("stats.game_duration"), 211, 229 + dy, 2.66f, WHITE, -14, true);
    center("" + self.streak, 1061, 195 + dy, 3.85f, 0xffeebacc, 14, true);
    center(tr("stats.win_streak"), 1049, 228 + dy, 2.68f, WHITE, 14, true);
    center(
        String.format(tr("stats.win_streak.max"), self.best),
        1041,
        262 + dy,
        2.4f,
        0xffd3b2ee,
        14,
        true);

    rival = s.find(watch);
    if (rival == null || rival == self) rival = s.find(s.rival);
    if (rival == null || rival == self)
      for (Player p : s.players)
        if (p != self) {
          rival = p;
          break;
        }
    if (rival == self) rival = null;
    sprite(skin(self, "yellow"), 294, 287 + dy, 336, 364, 122, 132);
    sprite(skin(rival, "aqua"), 630, 287 + dy, 336, 364, 122, 132);
    board(self, 327, true);
    board(rival, 663, false);
    if (!s.ending) {
      center(s.rules(), 631, 695 + dy, 2.64f, WHITE, 0, true);
      if (s.tracked >= 0 && s.tracked < 25) {
        String text = s.labels[s.tracked] + "     " + s.hints[s.tracked];
        center(text, 631, 742 + dy, fit(text, 2.5f, 1040), YELLOW, 0, true);
      } else if (s.kinds != null)
        center(
            s.preview ? "开局前预览    更改规则或刷新后棋盘会更新" : "★  进度或挑战     点击格子查看追踪提示",
            631,
            742 + dy,
            2.35f,
            YELLOW,
            0,
            true);
    }
  }

  private Player[] ranking() {
    Player[] rows = s.players.clone();
    Arrays.sort(
        rows,
        (a, b) -> {
          int c = Boolean.compare(won(b), won(a));
          if (c == 0) c = Integer.compare(b.lines, a.lines);
          if (c == 0) c = Integer.compare(b.count(), a.count());
          return c;
        });
    return rows;
  }

  private void panel(String label) {
    fill(119, 153 + dy, 1027, 552, 0xe0111520);
    outline(119, 153 + dy, 1027, 552, 0xffaab5c9);
    title(label, 632, 200 + dy);
    fill(168, 236 + dy, 926, 2, 0x667c8ba5);
  }

  private void scores() {
    panel("本轮得分      " + s.rules() + "      " + clock(s.elapsed));
    int y = 264 + dy;
    line("排名", 171, y, 2.45f, GREY);
    line("玩家", 309, y, 2.45f, GREY);
    line("任务", 620, y, 2.45f, GREY);
    line("连线", 780, y, 2.45f, GREY);
    line("连胜", 903, y, 2.45f, GREY);
    line("最佳", 1012, y, 2.45f, GREY);
    Player[] list = ranking();
    for (int i = scoreRow; i < Math.min(list.length, scoreRow + 5); i++) {
      Player p = list[i];
      int base = y + 47 + (i - scoreRow) * 63;
      fill(
          158,
          base - 10,
          949,
          57,
          over(158, base - 10, 949, 57) ? 0x77586d91 : p == self ? 0x553c6174 : 0x222d3749);
      int col = won(p) ? YELLOW : p == self ? GREEN : WHITE;
      line("#" + (i + 1), 184, base + 6, 2.6f, col);
      head(p.name, 259, base, 35);
      line(p.name, 309, base + 6, fit(p.name, 2.63f, 287), col);
      line(p.count() + " / 25", 620, base + 6, 2.5f, col);
      line(p.lines + " / " + s.target(), 780, base + 6, 2.5f, col);
      line("" + p.streak, 920, base + 6, 2.5f, col);
      line("" + p.best, 1030, base + 6, 2.5f, col);
      fill(309, base + 38, 280, 3, 0xff495269);
      if (p.count() > 0) fill(309, base + 38, p.count() * 280 / 25, 3, 0xff89d799);
    }
    if (list.length < 4) {
      int total = 0, won = 0;
      for (int i = 0; i < 25; i++)
        if (s.special(i)) {
          total++;
          if (self.done.charAt(i) == '1') won++;
        }
      center("我的进度", 632, 548 + dy, 2.5f, WHITE, 0, false);
      center(
          "收集  "
              + (self.count() - won)
              + " / "
              + (25 - total)
              + "        动作  "
              + won
              + " / "
              + total
              + "        连线  "
              + self.lines
              + " / "
              + s.target(),
          632,
          592 + dy,
          2.68f,
          GREEN,
          0,
          false);
    }
    center(
        "点击玩家查看对方棋盘" + (list.length > 5 ? "    滚轮翻页" : ""), 632, 663 + dy, 2.28f, GREY, 0, false);
  }

  private void choices() {
    panel(tr("card.settings_button"));
    for (int i = 0; i < 10; i++) {
      int y = 251 + dy + i / 2 * 76, x = 162 + i % 2 * 480;
      button(false, x, y, 460, 68);
      center(pref.label(i), x + 230, y + 35, 2.57f, WHITE, 0, true);
    }
    String desc =
        lastSave != 0 && System.nanoTime() - lastSave < 1600000000L
            ? (saved ? "显示设置已保存" : "无法写入设置，本次仍有效")
            : Bridge.xaero() ? "已识别小地图    自动键位 G    点击上方可改键" : "点击切换选项    /mxboard 随时打开双盘";
    center(desc, 632, 661 + dy, 2.32f, saved ? GREY : YELLOW, 0, false);
  }

  private void options() {
    if (mode == 3) {
      choices();
      return;
    }
    if (mode == 4) {
      goals();
      return;
    }
    panel("更多");
    String[] opts = {"查看得分", "任务清单", "返回棋盘", confirm ? "确认离开本轮" : "离开本轮"};
    for (int i = 0; i < 4; i++) {
      int y = 258 + dy + i * 90;
      button(false, 299, y, 664, 78);
      center(opts[i], 632, y + 40, 2.72f, i == 3 ? 0xffffc9b1 : WHITE, 0, true);
    }
    center("★  标记动作任务，可在任务清单查看条件", 632, 651 + dy, 2.38f, GREY, 0, false);
  }

  private int[] sequence() {
    Integer[] ids = new Integer[25];
    for (int i = 0; i < 25; i++) ids[i] = i;
    Arrays.sort(
        ids,
        (a, b) -> {
          int order = Character.compare(self.done.charAt(a), self.done.charAt(b));
          return order != 0 ? order : Boolean.compare(s.special(b), s.special(a));
        });
    int[] out = new int[25];
    for (int i = 0; i < 25; i++) out[i] = ids[i];
    return out;
  }

  private void goals() {
    panel("任务清单     " + s.rules());
    int[] rows = sequence();
    for (int j = 0; j < 6; j++) {
      int n = j + listStart, i = rows[n], y = 251 + dy + j * 62;
      boolean done = self.done.charAt(i) == '1';
      fill(158, y, 949, 56, over(158, y, 949, 56) ? 0x77586d91 : 0x70363f56);
      item(i, 193, y + 28, 40);
      line("" + (char) ('A' + i % 5) + (1 + i / 5), 237, y + 18, 2.4f, GREY);
      line(s.labels[i], 293, y + 17, fit(s.labels[i], 2.55f, 228), s.special(i) ? YELLOW : WHITE);
      line(s.hints[i], 535, y + 18, fit(s.hints[i], 2.38f, 430), WHITE);
      line(
          done
              ? "已完成"
              : s.preview
                  ? "预览"
                  : s.ending ? "未完成" : s.spectator ? "观战中" : s.tracked == i ? "追踪中" : "追踪",
          995,
          y + 18,
          2.32f,
          done ? GREEN : s.tracked == i ? YELLOW : CYAN);
    }
    center(
        "滚轮翻页    " + (listStart + 1) + "–" + (listStart + 6) + " / 25      点击未完成任务追踪",
        632,
        661 + dy,
        2.26f,
        GREY,
        0,
        false);
  }

  private int user(String name, int x, int y, int size, float sc, int col) {
    if (name.isEmpty()) return x;
    line("[", x, y, sc, col);
    head(name, x + 10, y - 4, size);
    return (int) line(name + "]", x + size + 16, y, sc, col) + 8;
  }

  private void sidebar() {
    Event top = s.events.length > 0 ? s.events[0] : null;
    boolean win = top != null && "win".equals(top.kind);
    line("BINGO !", 1332, 79, 3.85f, WHITE);
    int x = user(win ? top.name : self.name, 1332, 142, 23, 2.23f, YELLOW);
    String status =
        win
            ? top.text
            : s.preview
                ? (s.queued ? "已准备" : "开局前预览")
                : "任务 " + self.count() + "/25   连线 " + self.lines + "/" + s.target();
    line(status, x, 141, fit(status, 2.45f, 1860 - x), YELLOW);
    int y = 228;
    List<Event> feed = new ArrayList<>();
    for (Event e : s.events)
      if ((!win || e != top) && (pref.others || e.name.equals(s.you) || e.name.isEmpty()))
        feed.add(e);
    if (feed.isEmpty())
      line(s.preview ? "点击准备或输入 /ready，等待队友。" : "完成任务后，进度会记录在这里。", 1315, y, 2.31f, GREY);
    int consumed = 0, fitRows = 0;
    for (int i = feed.size() - 1; i >= 0; i--) {
      int cost = feed.get(i).text.indexOf('[') >= 0 ? 77 : 45;
      if (consumed + cost > height - 530) break;
      consumed += cost;
      fitRows++;
    }
    maxOffset = Math.max(0, feed.size() - Math.max(1, fitRows));
    offset = Math.min(maxOffset, offset);
    for (int i = offset; i < feed.size(); i++) {
      Event e = feed.get(i);
      boolean object = e.index >= 0;
      int idx = e.text.indexOf('[');
      int rows = idx >= 0 ? 2 : 1;
      if (y + 30 * rows > height - 312) break;
      if (object) {
        item(e.index, 1323, y + 24, 46);
        if (s.special(e.index)) star(1301, y, 18);
      } else {
        sprite(
            "lead".equals(e.kind) ? "message_leading" : "message_check",
            1300,
            y - 11,
            46,
            46,
            16,
            16);
      }
      int start = 1353;
      if (pref.time)
        start = (int) line("[" + clock(e.time) + "]", start, y + 3, 1.99f, 0xffb4b5b8) + 8;
      int end = user(e.name, start, y + 3, 22, 2.19f, e.name.equals(s.you) ? YELLOW : CYAN);
      String str = (rows == 2 ? e.text.substring(0, idx) : e.text).trim();
      int plus = str.indexOf("！");
      if (plus > 0) str = str.substring(0, plus + 1);
      line(
          str,
          end,
          y,
          fit(str, 2.65f, 1878 - end),
          "lost".equals(e.kind) ? 0xffff9e9e : object ? WHITE : YELLOW);
      if (rows == 2)
        line(
            e.text.substring(idx),
            1353,
            y + 30,
            fit(e.text.substring(idx), 2.58f, 515),
            s.special(e.index) ? GREEN : WHITE);
      y += rows == 2 ? 77 : 45;
    }
    int track = height - 306;
    thumbHeight =
        Math.min(track, Math.max(88, track * Math.max(1, fitRows) / Math.max(1, feed.size())));
    thumbTop = (track - thumbHeight) * offset / Math.max(1, maxOffset);
    fill(1888, thumbTop, 16, thumbHeight, dragging ? 0xffacb5c3 : 0xff55565b);
    String hint =
        s.spectator
            ? "输入 /hub 返回大厅"
            : s.queued
                ? "已准备，等待其他玩家"
                : s.preview
                    ? (s.remain > 0 ? "距离开局 " + s.remain + " 秒" : "等待玩家准备")
                    : s.ending
                        ? (s.remain > 0
                            ? String.format(
                                tr("lobby.next_round_time_remaining"),
                                s.remain / 60 + ":" + two(s.remain % 60))
                            : "等待下一轮投票")
                        : "本轮结束后可加入下一轮";
    center(hint, 1591, height - 289, 2.49f, 0xffb6b3bf, 0, true);
    button(true, 1296, height - 276, 592, 114);
    button(false, 1296, height - 155, 592, 58);
    button(false, 1296, height - 89, 291, 58);
    button(false, 1595, height - 89, 291, 58);
    title(s.spectator ? "观战中" : s.queued ? "已就绪" : s.preview ? "准备" : "下一轮", 1591, height - 220);
    title(tr("options.more"), 1591, height - 126);
    title(tr("card.close"), 1440, height - 60);
    title(tr("card.settings_button"), 1737, height - 60);
  }

  private int cell() {
    for (int x : new int[] {327, 663})
      if (over(x, 348 + dy, 270, 270)) {
        int dx = xm - x, yy = ym - 348 - dy;
        if (dx % 55 < 50 && yy % 55 < 50) return dx / 55 + yy / 55 * 5;
      }
    return -1;
  }

  private void tooltip() {
    int i = cell();
    if (i < 0) return;
    int x = Math.min(706, xm + 22), y = ym + 20;
    pose(0, 0, 1, 0, 380);
    fill(x, y, 534, 120, 0xf8151022);
    outline(x, y, 534, 120, 0xff7653a9);
    String t = (s.special(i) ? "★  " : "") + s.labels[i];
    line(t, x + 16, y + 13, fit(t, 2.55f, 505), s.special(i) ? YELLOW : WHITE);
    line(s.hints[i], x + 16, y + 50, fit(s.hints[i], 2.34f, 504), WHITE);
    line(
        self.done.charAt(i) == '1'
            ? "已完成"
            : s.preview
                ? "开局前预览"
                : s.spectator ? "观战中" : s.ending ? "本局未完成" : s.tracked == i ? "点击取消追踪" : "点击追踪",
        x + 16,
        y + 86,
        2.23f,
        GREEN);
    if (rival != null && rival != self)
      line("对手" + (rival.done.charAt(i) == '1' ? "已完成" : "未完成"), x + 326, y + 86, 2.23f, CYAN);
    m.method_22909();
  }

  public void method_25394(class_4587 matrices, int mx, int my, float delta) {
    m = matrices;
    s = Bridge.state;
    if (s == null || field_22789 < 1 || field_22790 < 1) return;
    if (s.ending && !ended) settledAt = System.nanoTime();
    ended = s.ending;
    self = s.find(s.you);
    int h = Math.max(874, Math.min(1800, Math.round(1920f * field_22790 / field_22789)));
    if (scene == null || height != h) {
      method_25432();
      height = h;
      dy = (h - 874) / 2;
      scene =
          Style.scene(h, client.method_22683().method_4489(), client.method_22683().method_4506());
    }
    sx = sy = Math.min(field_22789 / 1920f, field_22790 / (float) height);
    ox = (field_22789 - sx * 1920) * .5f;
    oy = (field_22790 - sy * height) * .5f;
    xm = (int) ((mx - ox) / sx);
    ym = (int) ((my - oy) / sy);
    if (ox > 1 || oy > 1) fill(0, 0, field_22789, field_22790, 0xd9101219);
    m.method_22903();
    m.method_22904(ox, oy, 0);
    m.method_22905(sx, sy, 1);
    blit(scene, 0, 0, 0, 0, 1920, height, 1920, height);
    fill(0, 60, 1265, 3, 0x99b5c4d7);
    fill(0, 63, 1265, 3, 0xff232932);
    tab(0, tr("game.end.tab.cards"), 121);
    tab(1, tr("game.end.tab.scores"), 635);
    if (mode == 0) boards();
    else if (mode == 1) scores();
    else options();
    sidebar();
    if (mode == 0) tooltip();
    m.method_22909();
  }

  void page(int n) {
    mode = n;
    confirm = false;
    scoreRow = 0;
    listStart = 0;
  }

  private void scrub(double y) {
    offset =
        (int)
            Math.round(
                Math.max(
                        0,
                        Math.min(
                            1, ((y - oy) / sy - grab) / Math.max(1, height - 306 - thumbHeight)))
                    * maxOffset);
  }

  public boolean method_25403(double x, double y, int button, double dx, double dy) {
    if (!dragging || button != 0) return false;
    scrub(y);
    return true;
  }

  public boolean method_25406(double x, double y, int button) {
    dragging = false;
    return false;
  }

  public boolean method_25401(double mx, double my, double amount) {
    if (s == null) return true;
    int d = amount > 0 ? -1 : 1;
    if ((mx - ox) / sx >= 1265) offset = Math.max(0, Math.min(maxOffset, offset + d));
    else if (mode == 4) listStart = Math.max(0, Math.min(19, listStart + 2 * d));
    else if (mode == 1) scoreRow = Math.max(0, Math.min(s.players.length - 5, scoreRow + d));
    return true;
  }

  public boolean method_25402(double mx, double my, int button) {
    if (button != 0 || s == null) return false;
    xm = (int) ((mx - ox) / sx);
    ym = (int) ((my - oy) / sy);
    if (over(1884, 0, 28, height - 306)) {
      dragging = true;
      grab = ym >= thumbTop && ym < thumbTop + thumbHeight ? ym - thumbTop : thumbHeight / 2;
      scrub(my);
      return true;
    }
    pref.click();
    if (over(121, 0, 512, 65)) page(0);
    else if (over(635, 0, 512, 65)) page(1);
    else if (over(1296, height - 276, 592, 114)) {
      if (!s.spectator && !s.queued && (s.ending || s.preview))
        Bridge.action(s.preview ? "ready" : "next");
    } else if (over(1300, height - 154, 585, 55)) page(mode == 2 ? 0 : 2);
    else if (over(1300, height - 87, 283, 54)) client.method_1507(null);
    else if (over(1596, height - 87, 289, 54)) page(mode == 3 ? 0 : 3);
    else if (mode == 0
        && cell() >= 0
        && !s.spectator
        && !s.preview
        && !s.ending
        && self.done.charAt(cell()) != '1') Bridge.track(cell());
    else if (mode == 1) {
      Player[] list = ranking();
      for (int i = scoreRow; i < Math.min(list.length, scoreRow + 5); i++)
        if (over(158, 301 + dy + (i - scoreRow) * 63, 949, 57)) {
          watch = list[i].name;
          page(0);
          break;
        }
    } else if (mode == 2) {
      for (int i = 0; i < 4; i++)
        if (over(299, 258 + dy + i * 90, 664, 78)) {
          if (i == 0) page(1);
          else if (i == 1) page(4);
          else if (i == 2) page(0);
          else if (!confirm) confirm = true;
          else {
            Bridge.action("leave");
            client.method_1507(null);
          }
          break;
        }
    } else if (mode == 3) {
      for (int i = 0; i < 10; i++)
        if (over(162 + i % 2 * 480, 251 + dy + i / 2 * 76, 460, 68)) {
          pref.change(i);
          saved = pref.save();
          lastSave = System.nanoTime();
          offset = 0;
          break;
        }
    } else if (mode == 4) {
      for (int j = 0; j < 6; j++)
        if (over(158, 251 + dy + j * 62, 949, 56)) {
          int i = sequence()[listStart + j];
          if (!s.spectator && !s.preview && !s.ending && self.done.charAt(i) == '0') {
            Bridge.track(i);
            page(0);
          }
          break;
        }
    }
    return true;
  }
}
