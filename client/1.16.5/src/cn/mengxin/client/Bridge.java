package cn.mengxin.client;

import com.google.gson.Gson;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import net.minecraft.*;
import org.lwjgl.glfw.GLFW;

public final class Bridge {
  static final boolean nativeYab =
      net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("yet-another-minecraft-bingo");

  public static boolean xaero() {
    net.fabricmc.loader.api.FabricLoader f = net.fabricmc.loader.api.FabricLoader.getInstance();
    return f.isModLoaded("xaerominimapfair")
        || f.isModLoaded("xaerominimap")
        || f.isModLoaded("xaerobetterpvp");
  }

  static final Gson JSON = new Gson();
  static final Prefs prefs = Prefs.load();
  static final java.util.Map<String, long[]> flashes = new java.util.HashMap<>();
  static final java.util.Map<String, long[]> strokes = new java.util.HashMap<>();
  static final int[][] lines = new int[12][5];

  static {
    for (int i = 0; i < 5; i++) {
      for (int j = 0; j < 5; j++) {
        lines[i][j] = i * 5 + j;
        lines[i + 5][j] = j * 5 + i;
      }
      lines[10][i] = 6 * i;
      lines[11][i] = 4 + 4 * i;
    }
  }

  static boolean complete(String bits, int[] seq) {
    for (int i : seq) if (bits.charAt(i) != '1') return false;
    return true;
  }

  private static void delta(State old, State now) {
    long t = System.nanoTime();
    for (Player p : now.players) {
      Player last = old.find(p.name);
      if (last == null || last.done.equals(p.done)) continue;
      long[] slots = flashes.computeIfAbsent(p.name, k -> new long[25]);
      long[] wins = strokes.computeIfAbsent(p.name, k -> new long[12]);
      for (int i = 0; i < 25; i++)
        if (last.done.charAt(i) == '0' && p.done.charAt(i) == '1') slots[i] = t;
      for (int j = 0; j < 12; j++)
        if (!complete(last.done, lines[j]) && complete(p.done, lines[j])) wins[j] = t;
    }
  }

  static class Player {
    String name, done, color;
    int lines, streak, best;

    int count() {
      return done.replace("0", "").length();
    }
  }

  static class Event {
    int time, index;
    String name, text, kind;
  }

  static class State {
    String type, tab, round, you, rival;
    String difficulty;
    int goal;
    String[] kinds;

    boolean special(int i) {
      return i >= 0
          && i < 25
          && kinds != null
          && kinds.length == 25
          && "objective".equals(kinds[i]);
    }

    int target() {
      return goal < 1 || goal > 12 ? 12 : goal;
    }

    String rules() {
      return (difficulty == null ? "经典" : difficulty)
          + "   ·   "
          + (target() == 12 ? "完成整盘" : target() + " 条连线获胜");
    }

    int elapsed, remain, tracked;
    boolean ending, queued, spectator, preview;
    int[] counts;
    String[] items, labels, hints;
    Player[] players;
    Event[] events;

    Player find(String name) {
      for (Player p : players) if (p.name.equals(name)) return p;
      return null;
    }

    boolean valid() {
      if (round == null
          || items.length != 25
          || labels.length != 25
          || hints.length != 25
          || players.length > 20
          || events.length > 112
          || kinds != null && kinds.length != 25) return false;
      for (int i = 0; i < 25; i++)
        if (!items[i].matches("[a-z0-9_]{1,70}") || labels[i] == null || hints[i] == null)
          return false;
      for (Player p : players) if (p.name == null || !p.done.matches("[01]{25}")) return false;
      for (Event e : events)
        if (e.text == null || e.name == null || e.kind == null || e.index >= 25) return false;
      return find(you) != null;
    }
  }

  private static class Packet {
    final class_634 from;
    final String data;

    Packet(class_634 c, String d) {
      from = c;
      data = d;
    }
  }

  private static final ArrayBlockingQueue<Packet> queue = new ArrayBlockingQueue<>(64);

  public static void receive(class_634 c, String msg) {
    queue.offer(new Packet(c, msg));
  }

  static class_634 conn;
  static State state;
  static int age, delay = -1, idle;
  static boolean showScores, held;
  private static BingoScreen overlay;

  public static boolean hud() {
    return state != null && prefs.corner != 0;
  }

  public static boolean hideSidebar() {
    return state != null && !prefs.scoreboard;
  }

  public static void draw(class_4587 gui) {
    class_310 mc = class_310.method_1551();
    if (!hud() || mc.field_1755 != null || mc.field_1690.field_1842 || mc.field_1724 == null)
      return;
    if (overlay == null) overlay = new BingoScreen(false);
    overlay.overlay(gui);
  }

  public static boolean visible() {
    return class_310.method_1551().field_1755 instanceof BingoScreen;
  }

  public static boolean inMatch() {
    return state != null;
  }

  static boolean nativeBoard(class_437 page) {
    if (!nativeYab
        || page == null
        || !page.getClass().getName().equals("me.jfenn.bingo.client.impl.screen.ScreenImpl"))
      return false;
    try {
      Object impl = page.getClass().getMethod("getImpl").invoke(page);
      return impl != null
          && impl.getClass()
              .getName()
              .equals("me.jfenn.bingo.client.common.hud.screen.BingoHudScreen");
    } catch (ReflectiveOperationException e) {
      return false;
    }
  }

  public static class_437 route(class_437 requested) {
    if (!inMatch() || !nativeBoard(requested)) return requested;
    delay = -1;
    return new BingoScreen(false);
  }

  private static void send(String channel, String s) {
    if (conn != null)
      conn.method_2883(
          new class_2817(
              new class_2960(channel),
              new class_2540(Unpooled.wrappedBuffer(s.getBytes(StandardCharsets.UTF_8)))));
  }

  static void action(String a) {
    send("mengxin:bingo", "{\"action\":\"" + a + "\"}");
  }

  static void track(int i) {
    send("mengxin:bingo", "{\"action\":\"track\",\"index\":" + i + "}");
  }

  static void close() {
    delay = -1;
    state = null;
    overlay = null;
    flashes.clear();
    strokes.clear();
    if (visible()) class_310.method_1551().method_1507(null);
  }

  static void open(boolean score, int ticks) {
    showScores = score;
    delay = ticks;
  }

  public static void tick() {
    Decor.tick();
    class_310 mc = class_310.method_1551();
    class_634 c = mc.method_1562();
    if (c != conn || mc.field_1724 == null) {
      close();
      conn = c;
      age = 0;
    }
    if (c == null || mc.field_1724 == null) return;
    age++;
    if ((age == 5 || ((state == null || state.preview) && age % 60 == 0)) && Style.available()) {
      send("minecraft:register", "mengxin:bingo");
      send("mengxin:bingo", "{\"action\":\"hello\",\"v\":21,\"key\":\"" + prefs.keyName() + "\"}");
      send("minecraft:register", "mengxin:decor");
      Decor.hello(c);
      send("mengxin:legacy", "16v2");
    }
    if (state != null && ++idle > 300) close();
    for (Packet p; (p = queue.poll()) != null; ) {
      if (p.from != conn) continue;
      try {
        State t = JSON.fromJson(p.data, State.class);
        if ("close".equals(t.type)) {
          close();
          continue;
        }
        if ("open".equals(t.type) && state != null) {
          open("scores".equals(t.tab), 0);
          continue;
        }
        if (!"state".equals(t.type) || !t.valid()) continue;
        boolean first = state == null || !state.round.equals(t.round);
        if (t.ending && (first || !state.ending)) open(false, 0);
        else if (first && !t.preview && prefs.auto) open(false, 40);
        if (first) {
          flashes.clear();
          strokes.clear();
        } else if (prefs.fx) delta(state, t);
        state = t;
        idle = 0;

      } catch (RuntimeException ignored) {
      }
    }
    // A native result packet can arrive a tick before the first bridge frame.
    if (state != null && nativeBoard(mc.field_1755)) mc.method_1507(route(mc.field_1755));
    int bound = prefs.key();
    boolean key =
        bound > 0 && GLFW.glfwGetKey(mc.method_22683().method_4490(), bound) == GLFW.GLFW_PRESS
            || !xaero()
                && !nativeYab
                && GLFW.glfwGetKey(mc.method_22683().method_4490(), GLFW.GLFW_KEY_Y)
                    == GLFW.GLFW_PRESS;
    if (state != null && key && !held) {
      delay = -1;
      if (visible()) mc.method_1507(null);
      else if (mc.field_1755 == null) open(false, 0);
    }
    held = key;
    if (state != null && delay >= 0 && delay-- == 0) {
      if (visible()) ((BingoScreen) mc.field_1755).page(showScores ? 1 : 0);
      else if (mc.field_1755 == null) mc.method_1507(new BingoScreen(showScores));
      else delay = 3;
    }
  }
}
