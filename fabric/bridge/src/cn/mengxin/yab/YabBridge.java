package cn.mengxin.yab;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.*;

import com.google.gson.*;
import java.io.*;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import kotlin.jvm.JvmClassMappingKt;
import me.jfenn.bingo.api.BingoApi;
import me.jfenn.bingo.common.card.*;
import me.jfenn.bingo.common.card.objective.*;
import me.jfenn.bingo.common.game.GameOverService;
import me.jfenn.bingo.common.options.BingoGoal;
import me.jfenn.bingo.common.ready.*;
import me.jfenn.bingo.common.scoring.GameMessage;
import me.jfenn.bingo.common.state.*;
import me.jfenn.bingo.common.team.*;
import me.jfenn.bingo.platform.IPlayerManager;
import me.jfenn.bingo.platform.item.IItemStack;
import me.jfenn.bingo.platform.scope.BingoKoin;
import me.jfenn.bingo.platform.text.IText;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.*;
import net.minecraft.server.MinecraftServer;
import org.slf4j.*;

/**
 * Pinned integration with the YAB 2.9.6 runtime. The game owns the cards, team membership,
 * captures, time, win decisions and ready/reset lifecycle. This adapter only projects the current
 * match onto an older client display.
 */
public final class YabBridge implements DedicatedServerModInitializer {
  private static final Logger LOG = LoggerFactory.getLogger("MX-YAB");
  private static final class_2960 CHANNEL = new class_2960("mengxin:bingo"),
      ROUTE = new class_2960("mengxin:route");
  private static final Path OUT = FabricLoader.getInstance().getGameDir().resolve("mx-results");
  private static final Gson JSON = new Gson();
  private static final String CLOSE = "{\"type\":\"close\"}";
  private static final List<String> COLORS =
      List.of("red", "blue", "green", "yellow", "orange", "aqua", "pink", "gray");
  private static final String[] NAMES = {"红队", "蓝队", "绿队", "黄队", "橙队", "青队", "粉队", "灰队"};
  private static final String[] DYES = {
    "red", "blue", "lime", "yellow", "orange", "cyan", "pink", "gray"
  };
  private static final String[] FORMATS = {"§c", "§9", "§a", "§e", "§6", "§b", "§d", "§7"};
  private static final int[] TEAM_SLOTS = {10, 12, 14, 16, 28, 30, 32, 34};
  private static final String TAG = "MengXinBingoRoom";
  private final Map<String, String[]> labels = new HashMap<>();
  private final Map<UUID, Client> clients = new HashMap<>();
  private final Map<UUID, Long> waiting = new LinkedHashMap<>();
  private final Map<UUID, int[]> streaks = new HashMap<>();
  private final Map<String, String> icons = new HashMap<>();
  // The lobby menu spans the x=0 chunk boundary. An idle lobby otherwise
  // unloads one half before the other and YAB recreates the same handles.
  private static final class_3230<Integer> MENU_TICKET =
      class_3230.method_20628("mx_yab_menu", Integer::compare, 140);
  // Vanilla creates a new server player at the dimension spawn even when
  // the player has a separate return point. Let the chunk scheduler warm
  // both sites before a death; do not call getChunk on the server thread.
  private static final class_3230<Integer> RETURN_TICKET =
      class_3230.method_20628("mx_yab_respawn", Integer::compare, 140);

  private static void reserve(class_3218 world, class_2338 pos) {
    if (world != null && pos != null)
      world.method_14178().method_17297(RETURN_TICKET, new class_1923(pos), 1, 1);
  }

  private void reserveReturns(MinecraftServer s) {
    var players = s.method_3760().method_14571();
    if (players.isEmpty()) return;
    var overworld = s.method_30002();
    if (overworld != null) reserve(overworld, overworld.method_43126());
    for (var p : players) {
      var pos = p.method_26280();
      if (pos == null || p.method_7325()) continue;
      var level = s.method_3847(p.method_26281());
      if (level == null || "bingo:lobby".equals(level.method_27983().method_29177().toString()))
        continue;
      reserve(level, pos);
    }
  }

  private static final class_1923 MENU_CHUNK = new class_1923(0, -1);
  private UUID game, recorded;
  private GameState phase;
  private long tick, logAt;

  private static class Client {
    long last = -100;
    int track = -1;
    boolean active, spectator, rich;
    String hotkey = "B";
    String bits;
  }

  private record Row(String name, String done, int lines, int streak, int best, String color) {}

  private record Note(int time, String name, String text, int index, String kind) {}

  private record MatchEntry(
      UUID id, String name, BingoTeam team, BingoCard card, String done, int lines, boolean won) {}

  private static class Frame {
    String type = "state", round, you, rival, difficulty;
    int elapsed, remain, tracked = -1, goal;
    boolean ending, queued, spectator, preview;
    int[] counts = new int[25];
    String[] items = new String[25],
        labels = new String[25],
        hints = new String[25],
        kinds = new String[25];
    List<Row> players = new ArrayList<>();
    List<Note> events = new ArrayList<>();
  }

  private static <T> T resolve(MinecraftServer server, Class<T> type) {
    return BingoKoin.INSTANCE
        .getScope(server)
        .get(JvmClassMappingKt.getKotlinClass(type), null, null);
  }

  private static UUID id(class_3222 p) {
    return p.method_7334().getId();
  }

  private static void send(class_3222 p, class_2960 channel, String text) {
    var buf = PacketByteBufs.create();
    buf.writeBytes(text.getBytes(UTF_8));
    ServerPlayNetworking.send(p, channel, buf);
  }

  private static void chat(class_3222 p, String text) {
    p.method_43502(class_2561.method_43470(text), false);
  }

  private void error(Throwable t) {
    if (tick >= logAt) {
      logAt = tick + 200;
      LOG.error("YAB integration error", t);
    }
  }

  @Override
  public void onInitializeServer() {
    Path file = FabricLoader.getInstance().getConfigDir().resolve("mengxin-yab/task-labels.tsv");
    if (Files.isRegularFile(file))
      try {
        for (String line : Files.readAllLines(file, UTF_8)) {
          String[] t = line.replace("\ufeff", "").split("\t", 3);
          if (t.length == 3 && !t[0].isBlank() && !t[0].startsWith("#")) labels.put(t[0], t);
        }
      } catch (IOException e) {
        LOG.error("Cannot load {}", file, e);
      }
    Path symbols = file.resolveSibling("task-icons.tsv");
    if (Files.isRegularFile(symbols))
      try {
        for (String line : Files.readAllLines(symbols, UTF_8)) {
          String[] t = line.replace("\ufeff", "").split("\t", 2);
          if (t.length == 2 && simplify(t[1]).matches("[a-z0-9_]{1,70}"))
            icons.put(t[0], simplify(t[1]));
        }
      } catch (IOException e) {
        LOG.error("Cannot load {}", symbols, e);
      }
    LOG.info("Bridge installed, {} labels and {} icons", labels.size(), icons.size());
    ServerPlayConnectionEvents.JOIN.register(
        (h, out, s) -> waiting.put(id(h.field_14140), tick + 25));
    ServerPlayConnectionEvents.DISCONNECT.register(
        (h, s) -> {
          UUID uid = id(h.field_14140);
          clients.remove(uid);
          waiting.remove(uid);
          admitted.remove(uid);
          notified.remove(uid);
          if (electorate.contains(uid)) cancelVote(s, "有参赛玩家离开");
        });
    ServerPlayNetworking.registerGlobalReceiver(
        CHANNEL,
        (s, p, h, buf, response) -> {
          int n = buf.readableBytes();
          if (n < 2 || n > 128) return;
          String raw = buf.toString(buf.readerIndex(), n, UTF_8);
          s.execute(
              () -> {
                if (s.method_3760().method_14602(id(p)) != p) return;
                try {
                  request(s, p, raw);
                } catch (JsonParseException
                    | IllegalStateException
                    | NumberFormatException ignored) {
                } catch (Exception e) {
                  error(e);
                }
              });
        });
    UseItemCallback.EVENT.register(
        (user, world, hand) -> {
          var held = user.method_5998(hand);
          return new class_1271<>(selector(user, held), held);
        });
    UseBlockCallback.EVENT.register(
        (user, world, hand, hit) -> selector(user, user.method_5998(hand)));
    UseEntityCallback.EVENT.register(
        (user, world, hand, target, hit) -> selector(user, user.method_5998(hand)));
    CommandRegistrationCallback.EVENT.register(
        (d, a, env) -> {
          for (String name : List.of("mxteam", "join"))
            d.register(
                class_2170
                    .method_9247(name)
                    .executes(
                        ctx -> {
                          var p = ctx.getSource().method_9207();
                          show(p, 0);
                          return 1;
                        }));
          d.register(
              class_2170
                  .method_9247("mxend")
                  .executes(
                      ctx -> {
                        var p = ctx.getSource().method_9207();
                        show(p, 3);
                        return 1;
                      }));
          d.register(
              class_2170
                  .method_9247("mxroom")
                  .executes(
                      ctx -> {
                        show(ctx.getSource().method_9207(), 0);
                        return 1;
                      }));
          for (String tab : List.of("board", "scores"))
            d.register(
                class_2170
                    .method_9247("mx" + tab)
                    .executes(
                        ctx -> {
                          var p = ctx.getSource().method_9207();
                          var c = clients.get(id(p));
                          if (c != null && c.active)
                            send(p, CHANNEL, "{\"type\":\"open\",\"tab\":\"" + tab + "\"}");
                          else show(p, tab.equals("board") ? 1 : 2);
                          return 1;
                        }));
        });
    ServerTickEvents.END_SERVER_TICK.register(
        s -> {
          tick++;
          for (var p : s.method_3760().method_14571()) {
            if (p.field_7512 instanceof RoomMenu m)
              try {
                m.updateMenu(p);
              } catch (Exception e) {
                p.method_7346();
                error(e);
              }
          }
          if (tick % 5 == 0)
            try {
              update(s);
            } catch (Exception | LinkageError e) {
              error(e);
            }
        });
    ServerLifecycleEvents.SERVER_STOPPING.register(
        s -> {
          if (phase == GameState.POSTGAME && game != null && !game.equals(recorded))
            try {
              update(s);
            } catch (Exception e) {
              error(e);
            }
          try {
            Files.deleteIfExists(OUT.resolve("room.state"));
          } catch (IOException e) {
            error(e);
          }
          clients.clear();
          waiting.clear();
        });
  }

  private static class_1799 item(String key, String label, String... lore) {
    var type = class_7923.field_41178.method_10223(new class_2960(key));
    var stack = new class_1799(type);
    if (stack.method_7960())
      stack = new class_1799(class_7923.field_41178.method_10223(new class_2960("paper")));
    stack.method_7977(class_2561.method_43470(label));
    if (lore.length > 0) {
      var lines = new class_2499();
      for (var line : lore)
        lines.add(class_2519.method_23256(JSON.toJson(Map.of("text", line, "italic", false))));
      stack.method_7911("display").method_10566("Lore", lines);
    }
    return stack;
  }

  private static boolean isSelector(class_1799 stack) {
    // YAB's lobby inventory cleanup can zero a stack but retain its NBT.
    if (stack.method_7960()) return false;
    var tag = stack.method_7969();
    return tag != null && "team".equals(tag.method_10558(TAG));
  }

  private static boolean inRoom(class_3222 p, BingoState state) {
    return state.isLobbyMode()
        && state.getState() == GameState.PREGAME
        && p.method_5805()
        && !p.method_7325()
        && "bingo:lobby".equals(p.method_51469().method_27983().method_29177().toString());
  }

  private void compass(class_3222 p, boolean give) {
    var inv = p.method_31548();
    boolean found = false;
    for (int i = 0; i < inv.method_5439(); i++)
      if (isSelector(inv.method_5438(i))) {
        if (give && !found) {
          found = true;
          continue;
        }
        inv.method_5447(i, class_1799.field_8037);
      }
    if (!give || found || isSelector(p.field_7512.method_34255())) return;
    for (int i : new int[] {4, 8, 7, 6, 5, 3, 2})
      if (inv.method_5438(i).method_7960()) {
        var stack = item("compass", "§b宾果 §f· §e选择队伍与准备", "§7右键打开菜单  /mxteam");
        stack.method_7948().method_10582(TAG, "team");
        inv.method_5447(i, stack);
        return;
      }
  }

  // YAB can rebuild a returning player's hotbar after our join callback.
  // Only repair our own tagged item in an empty slot, and discard dropped copies.
  private void syncTools(MinecraftServer server, BingoState state) {
    for (var world : server.method_3738()) {
      if (!"bingo:lobby".equals(world.method_27983().method_29177().toString())) continue;
      var discarded = new ArrayList<class_1542>();
      for (var e : world.method_27909())
        if (e instanceof class_1542 drop && isSelector(drop.method_6983())) discarded.add(drop);
      for (var drop : discarded) drop.method_31472();
    }
    for (var p : server.method_3760().method_14571())
      if (!waiting.containsKey(id(p)) && p.field_7512 == p.field_7498 && inRoom(p, state))
        compass(p, true);
  }

  private class_1269 selector(class_1657 user, class_1799 held) {
    if (!(user instanceof class_3222 p) || !isSelector(held)) return class_1269.field_5811;
    if (p.field_7512 == p.field_7498) show(p, 0);
    return class_1269.field_5812;
  }

  private static boolean playable(BingoState state) {
    return state.getState() == GameState.PREGAME
        || state.getState() == GameState.PLAYING
        || state.getState() == GameState.POSTGAME;
  }

  // A vote belongs to one specific match and one set of online competitors.
  // End only from the server tick, after menu packets and roster changes settle.
  private static final long GRACE_NS = Duration.ofSeconds(60).toNanos();
  private final Set<UUID> votes = new HashSet<>(), notified = new HashSet<>();
  private Set<UUID> electorate = Set.of();
  private long voteDeadline, emptyDeadline, retryAfter;
  private boolean resetting;

  private static boolean competitor(class_3222 p, BingoState state) {
    UUID uid = id(p);
    return !p.method_7325()
        && !state.getPlayersSpectatingIds().contains(uid)
        && state.getTeams().values().stream().anyMatch(t -> onTeam(t, uid));
  }

  private static Set<UUID> eligible(MinecraftServer server, BingoState state) {
    Set<UUID> result = new HashSet<>();
    for (var p : server.method_3760().method_14571()) if (competitor(p, state)) result.add(id(p));
    return result;
  }

  private static void notice(MinecraftServer s, String message) {
    for (var p : s.method_3760().method_14571()) chat(p, "§6宾果 §f" + message);
  }

  private void cancelVote(MinecraftServer s, String reason) {
    if (!votes.isEmpty() && reason != null) notice(s, "§e" + reason + "，已取消结束投票。");
    votes.clear();
    electorate = Set.of();
    voteDeadline = 0;
  }

  private boolean validVote(MinecraftServer s, BingoState state, long now) {
    if (votes.isEmpty()) return false;
    if (now - voteDeadline >= 0) cancelVote(s, "投票超时");
    else if (!electorate.equals(eligible(s, state))) cancelVote(s, "在线参赛人员发生变化");
    return !votes.isEmpty();
  }

  private boolean canEnd(class_3222 p, BingoState state) {
    if (resetting
        || state.getState() != GameState.PLAYING
        || !state.isLobbyMode()
        || game == null
        || !game.equals(state.getGameId())) {
      chat(p, "§e只能在宾果对局进行中发起投票。");
      return false;
    }
    if (!competitor(p, state)) {
      chat(p, "§e只有本局参赛玩家可以投票。");
      return false;
    }
    return true;
  }

  private void vote(class_3222 p, BingoState state, boolean yes) {
    if (!canEnd(p, state)) return;
    MinecraftServer server = p.field_13995;
    long now = System.nanoTime();
    boolean active = validVote(server, state, now);
    if (!yes) {
      if (active) cancelVote(server, "有玩家选择继续游戏");
      return;
    }
    if (!active) {
      electorate = eligible(server, state);
      if (!electorate.contains(id(p))) return;
      voteDeadline = now + GRACE_NS;
    }
    if (!votes.add(id(p))) {
      chat(p, "§e你已经同意结束本局。");
      return;
    }
    if (votes.size() < electorate.size())
      notice(
          server,
          "§e"
              + p.method_7334().getName()
              + " 同意结束本局 ("
              + votes.size()
              + "/"
              + electorate.size()
              + ")，§b/mxend §f参与投票。");
  }

  private void handleEnd(MinecraftServer s, BingoState state, boolean changed) {
    if (changed) {
      emptyDeadline = retryAfter = 0;
      notified.clear();
      cancelVote(s, null);
    }
    if ((phase != GameState.PLAYING && phase != GameState.POSTGAME)
        || game == null
        || !state.isLobbyMode()
        || resetting) return;
    if (phase == GameState.POSTGAME && !s.method_3760().method_14571().isEmpty()) {
      emptyDeadline = 0;
      return;
    }
    var online = s.method_3760().method_14571();
    long now = System.nanoTime();
    if (!online.isEmpty()) {
      if (emptyDeadline != 0) LOG.info("Cancelled empty-room timer for {}", game);
      emptyDeadline = 0;
      for (var p : online)
        if (competitor(p, state) && notified.add(id(p)))
          chat(p, "§6宾果 §b/hub §f个人返回大厅 · §c/mxend §f投票结束整局。§7全员离开 60 秒后换局。");
    } else if (emptyDeadline == 0) {
      emptyDeadline = now + GRACE_NS;
      LOG.info("Empty room for game {}, allowing 60s to reconnect", game);
    }
    boolean agreed = validVote(s, state, now) && votes.containsAll(electorate);
    boolean empty = online.isEmpty() && now - emptyDeadline >= 0;
    if ((!agreed && !empty) || (retryAfter != 0 && now - retryAfter < 0)) return;
    resetting = true;
    try {
      var service = resolve(s, me.jfenn.bingo.common.autorestart.ResetService.class);
      LOG.info(
          "Ending unfinished game {} by {} ({} online, {} votes)",
          game,
          empty ? "empty room" : "unanimous vote",
          online.size(),
          votes.size());
      for (var p : online) {
        if (p.field_7512 instanceof RoomMenu) p.method_7346();
        var c = clients.get(id(p));
        if (c != null && c.active) {
          send(p, CHANNEL, CLOSE);
          c.active = false;
        }
      }
      service.resetGame();
      if (state.getState() != GameState.PREGAME)
        throw new IllegalStateException("YAB did not enter the lobby");
      for (var p : online) waiting.put(id(p), tick + 25);
      notice(s, "§a已全票通过，本局作废，不计胜负。请重新选队准备。");
    } catch (Exception | LinkageError e) {
      LOG.error("Unable to reset unfinished game {}", game, e);
      retryAfter = now + GRACE_NS;
      notice(s, "§c换局未完成，请联系管理员。");
    } finally {
      resetting = false;
      emptyDeadline = 0;
      cancelVote(s, null);
    }
  }

  private void show(class_3222 p, int page) {
    var state = resolve(p.field_13995, BingoState.class);
    if (!playable(state)) {
      chat(p, "§e正在切换场地，请稍后重试。");
      return;
    }
    if (page == 3 && !canEnd(p, state)) return;
    if (page == 0 && state.getState() == GameState.PLAYING) {
      show(p, 2);
      return;
    }
    if (page == 0 && !inRoom(p, state)) {
      chat(p, "§e只能在开局前的宾果大厅选择队伍。");
      return;
    }
    p.method_17355(
        new class_747(
            (sync, inv, human) -> new RoomMenu(sync, inv, p, state, page),
            class_2561.method_43470(
                "宾果 0" + ROOM + "  ·  " + List.of("选择队伍", "任务棋盘", "本局得分", "结束整局？").get(page))));
  }

  private static int color(BingoTeam team) {
    return COLORS.indexOf(team.getId().replaceFirst("^.*:", "").replaceFirst("^bingo_", ""));
  }

  private static boolean onTeam(BingoTeam team, UUID uid) {
    return team.getPlayers().stream().anyMatch(member -> uid.equals(member.getUuid()));
  }

  // An inventory-backed view of the actual YAB room. Only the server performs
  // an action and it does so on the next tick, after the slot packet completes.
  public static void viewerClick(class_3222 p, class_2813 packet) {
    if (!(p.field_7512 instanceof RoomMenu m) || m.field_7763 != packet.method_12194()) return;
    int k = packet.method_12192();
    if (k == 47 || k == 51 || k == 53 || k == 49 && m.page == 1)
      m.method_7593(k, packet.method_12193(), packet.method_12195(), p);
  }

  private final class RoomMenu extends class_1707 {
    private final class_1277 view;
    private final int page;
    private final GameState opened;
    private int pending = -1, follow = 0;

    RoomMenu(int sync, class_1661 inv, class_3222 p, BingoState state, int page) {
      this(sync, inv, p, state, page, new class_1277(54));
    }

    RoomMenu(
        int sync, class_1661 inv, class_3222 p, BingoState state, int page, class_1277 contents) {
      super(class_3917.field_17327, sync, inv, contents, 6);
      this.view = contents;
      this.page = page;
      opened = state.getState();
      fill(p, state);
    }

    @Override
    public class_1799 method_7601(class_1657 user, int slot) {
      return class_1799.field_8037;
    }

    @Override
    public void method_7593(int slot, int button, class_1713 action, class_1657 user) {
      if (action == class_1713.field_7790
          && (button == 0 || button == 1)
          && slot >= 0
          && slot < 54
          && pending < 0
          && user.field_7512 == this
          && !view.method_5438(slot).method_7960()) pending = slot;
      method_34252();
    }

    private void put(int slot, String key, String name, String... lines) {
      view.method_5447(slot, item(key, name, lines));
    }

    private void fill(class_3222 p, BingoState state) {
      var uid = id(p);
      boolean lobby = inRoom(p, state), end = opened == GameState.POSTGAME;
      view.method_5448();
      boolean playing = state.getTeams().values().stream().anyMatch(t -> onTeam(t, uid));
      if (page == 3) {
        boolean active = !votes.isEmpty(), agreed = votes.contains(uid);
        int n = eligible(p.field_13995, state).size();
        long left =
            active
                ? Math.max(0, (voteDeadline - System.nanoTime() + 999999999L) / 1000000000L)
                : 60;
        put(
            13,
            "clock",
            active ? "§e结束投票  " + votes.size() + "/" + n + "  ·  " + left + " 秒" : "§e结束本局？",
            "§7需要所有在线参赛玩家同意，限时 60 秒",
            "§7本局将作废，不计胜负，所有人回宾果准备区");
        put(
            21,
            agreed ? "lime_dye" : "lime_wool",
            agreed ? "§a已同意" : "§a确认结束整局",
            n == 1 ? "§e只有你在线参赛，确认后立即换局" : "§7同意结束并重新选队");
        put(23, "red_wool", "§c继续游戏", active ? "§7否决本次投票" : "§7关闭窗口，保留本局");
        return;
      }
      if (page == 0) {
        put(
            4,
            "clock",
            lobbyProgress,
            "§f点击羊毛选队，同色组队",
            "§7全员准备后倒计时 5 秒，取消准备可等朋友",
            "§7右下角的门返回小游戏大厅");
        for (int i = 0; i < COLORS.size(); i++) {
          final int pos = i;
          var t =
              state.getTeams().values().stream()
                  .filter(v -> color(v) == pos)
                  .findFirst()
                  .orElse(null);
          boolean mine = t != null && onTeam(t, uid);
          var names = new ArrayList<String>();
          if (t != null)
            for (var player : t.getPlayers())
              names.add(
                  (resolve(p.field_13995, ReadyTimerState.class).isReady(player.getUuid())
                          ? "§a✔ "
                          : "§7○ ")
                      + player.getName());
          String title =
              FORMATS[i] + NAMES[i] + " §7· " + names.size() + " 人" + (mine ? "  §a✔ 当前队伍" : "");
          names.add(mine ? "§a你已在本队" : "§e点击加入" + NAMES[i]);
          put(TEAM_SLOTS[i], DYES[i] + "_wool", title, names.toArray(String[]::new));
        }
      } else if (!playing && opened == GameState.PREGAME) {
        put(22, "name_tag", lobby ? "§e请先加入队伍" : "§7当前没有个人棋盘");
      } else if (opened == GameState.PREGAME
          && (!state.getOptions().getShowPreviewCard()
              || state.getCards().isEmpty()
              || state.getActiveCard().getOptions().isHiddenItemsMode())) {
        put(22, "book", "§e本局不开启棋盘预览");
      } else {
        var info = end ? state.getGameOverInfo$bingo_common() : null;
        var rows = entries(state, info);
        var own = rows.stream().filter(r -> uid.equals(r.id)).findFirst().orElse(null);
        if (own == null && !rows.isEmpty()) {
          var side = new ArrayList<MatchEntry>();
          var seen = new HashSet<String>();
          for (var row : rows) if (seen.add(row.team.getId())) side.add(row);
          own = side.get(Math.floorMod(follow, side.size()));
          int i = color(own.team);
          if (page == 1)
            put(
                49,
                "ender_eye",
                "§b观战 · " + (i >= 0 ? FORMATS[i] + NAMES[i] : own.name),
                "§e点击切换队伍",
                "§7显示该队实时进度");
        }
        if (own == null || game == null) put(22, "clock", "§7正在生成棋盘");
        else if (page == 1) {
          var frame = render(own, rows, state, info);
          for (int i = 0; i < 25; i++) {
            boolean done = own.done.charAt(i) == '1';
            put(
                2 + 9 * (i / 5) + i % 5,
                done ? "lime_stained_glass_pane" : frame.items[i],
                (done ? "§a✔ " : "§f") + frame.labels[i],
                "§7" + frame.hints[i]);
          }
        } else {
          rows.sort(
              Comparator.comparingInt(MatchEntry::lines)
                  .reversed()
                  .thenComparing(MatchEntry::name));
          int n = 0;
          for (var row : rows) {
            int i = color(row.team);
            if (i < 0 || n >= 35) continue;
            int count = (int) row.done.chars().filter(x -> x == '1').count();
            put(
                1 + n % 7 + 9 * (n / 7),
                DYES[i] + "_wool",
                FORMATS[i] + row.name + (row.won ? " §6胜利" : ""),
                "§f" + NAMES[i] + "  §a" + count + "/25 项  §e" + row.lines + " 条连线");
            n++;
          }
        }
      }
      if (playing && (lobby || opened == GameState.PLAYING)) {
        boolean leader = uid.equals(host);
        put(
            46,
            late ? "lime_concrete" : "red_concrete",
            late ? "§a中途加入 · 已开启" : "§c中途加入 · 已关闭",
            leader ? "§e你是房主，点击切换" : "§7由房主切换",
            "§7开启后，新玩家可加入人数较少的队伍",
            "§7共享该队的棋盘进度，不影响原队员重连");
      }
      if (lobby && page != 0) put(45, "compass", "§b选择队伍");
      if (page != 1) put(47, "filled_map", "§b查看棋盘");
      if ((lobby || end) && playing && !p.method_7325()) {
        boolean ready = resolve(p.field_13995, ReadyTimerState.class).isReady(uid);
        put(
            49,
            ready ? "orange_dye" : "lime_dye",
            ready ? "§e取消准备" : end ? "§a下一轮" : "§a准备开局",
            lobby ? lobbyProgress : "§7本局已结束",
            ready ? "§7撤回个人准备" : "§7至少 2 人，全员准备后倒计时 5 秒");
      }
      if (opened == GameState.PLAYING && playing && competitor(p, state))
        put(
            49,
            "redstone",
            votes.isEmpty() ? "§c投票结束整局" : "§e结束投票  " + votes.size() + "/" + electorate.size(),
            "§7点击查看并确认  /mxend",
            "§7全票通过后回宾果准备区，本局不计胜负");
      put(52, "note_block", "§b队伍语音  §7/yy", "§7等待时可跨服聊天，开局跟随本队", "§e点击打开语音控制");
      if (page != 2) put(51, "gold_ingot", "§6查看得分");
      put(53, "oak_door", "§c返回小游戏大厅", "§7仅自己离开。进行中的房间空置 60 秒后换局");
    }

    void updateMenu(class_3222 p) {
      if (pending < 0 && tick % 10 != 0) return;
      var state = resolve(p.field_13995, BingoState.class);
      if (state.getState() != opened || page == 0 && !inRoom(p, state)) {
        p.method_7346();
        return;
      }
      int slot = pending;
      pending = -1;
      if (slot < 0) {
        fill(p, state);
        return;
      }
      if (page == 3) {
        if (slot == 21 || slot == 23) {
          p.method_7346();
          vote(p, state, slot == 21);
        }
        return;
      }
      if (slot == 52) {
        p.method_7346();
        send(p, VOICE, "U\topen");
        return;
      }
      if (slot == 46 && (opened == GameState.PREGAME || opened == GameState.PLAYING)) {
        if (!id(p).equals(host) || !competitor(p, state)) {
          chat(p, banner() + "§e只有当前房主可以切换。");
          return;
        }
        late = !late;
        notice(p.field_13995, "§f房主已" + (late ? "§a允许" : "§c关闭") + "§f本局中途加入");
        fill(p, state);
        return;
      }
      if (slot == 49
          && page == 1
          && !roster(state).contains(id(p))
          && opened != GameState.PREGAME) {
        follow++;
        fill(p, state);
        return;
      }
      if (slot == 49 && opened == GameState.PLAYING) {
        p.method_7346();
        show(p, 3);
        return;
      }
      String cmd = null;
      if (page == 0 && inRoom(p, state))
        for (int i = 0; i < TEAM_SLOTS.length; i++)
          if (slot == TEAM_SLOTS[i]) {
            for (var t : state.getTeams().values())
              if (color(t) == i && onTeam(t, id(p))) {
                chat(p, "§a你已在" + NAMES[i] + "，可点击下方染料准备。");
                return;
              }
            cmd = "join " + COLORS.get(i);
          }
      if (slot == 49
          && (inRoom(p, state) || opened == GameState.POSTGAME)
          && !p.method_7325()
          && state.getTeams().values().stream().anyMatch(t -> onTeam(t, id(p)))) cmd = "ready";
      if (cmd != null) {
        p.method_7346();
        p.field_13995.method_3734().method_44252(p.method_5671(), cmd);
      } else if (slot == 45 || slot == 47 || slot == 51) {
        p.method_7346();
        show(p, slot == 45 ? 0 : slot == 47 ? 1 : 2);
      } else if (slot == 53) {
        p.method_7346();
        send(p, ROUTE, "lobby");
      }
    }
  }

  private void request(MinecraftServer s, class_3222 p, String raw) {
    UUID uid = id(p);
    Client c = clients.get(uid);
    if (c != null && tick - c.last < 3) return;
    JsonObject j = JsonParser.parseString(raw).getAsJsonObject();
    if (!j.has("action") || !j.get("action").isJsonPrimitive()) return;
    String action = j.get("action").getAsString();
    if ("hello".equals(action)) {
      if (c == null) {
        c = new Client();
        clients.put(uid, c);
        LOG.info("Match UI connected: {}", p.method_7334().getName());
      }
      c.rich = j.has("v") && j.get("v").isJsonPrimitive() && "21".equals(j.get("v").getAsString());
      if (c.rich && j.has("key") && j.get("key").isJsonPrimitive()) {
        String key = j.get("key").getAsString();
        c.hotkey = key.matches("[BGKVJ]") ? key : "/mxboard";
      }
      return;
    }
    if (c == null) return;
    c.last = tick;
    if ("leave".equals(action)) {
      send(p, CHANNEL, CLOSE);
      send(p, ROUTE, "lobby");
      return;
    }
    if (!c.active || c.spectator) return;
    var state = resolve(s, BingoState.class);
    if ("track".equals(action)
        && state.getState() == GameState.PLAYING
        && j.has("index")
        && j.get("index").isJsonPrimitive()) {
      String index = j.get("index").getAsString();
      if (!index.matches("[0-9]|1[0-9]|2[0-4]")) return;
      int i = Integer.parseInt(index);
      if (c.bits != null && c.bits.charAt(i) == '0') c.track = c.track == i ? -1 : i;
    }
    if (("next".equals(action) && state.getState() == GameState.POSTGAME)
        || ("ready".equals(action) && state.getState() == GameState.PREGAME)) {
      var timer = resolve(s, ReadyTimerState.class);
      if (!timer.isReady(uid)) s.method_3734().method_44252(p.method_5671(), "ready");
    }
  }

  // Use the YAB timer and team membership for both the native client and the chest view.
  private String lobbyProgress = "§e等待组队";
  private int previousReady = -1, previousSize = -1;

  private void roomProgress(MinecraftServer server, BingoState state) {
    var online = server.method_3760().method_14571();
    var timer = resolve(server, ReadyTimerState.class);
    var roster = eligible(server, state);
    int count = roster.size(), cap = server.method_3802();
    int ready = (int) roster.stream().filter(timer::isReady).count();
    boolean changed = previousReady != ready || previousSize != count;
    previousReady = ready;
    previousSize = count;
    if (timer.isRunning() && ready == 0 && waiting.isEmpty()) {
      resolve(server, ReadyService.class).reset();
      LOG.info("Bingo waiting for a new ready vote");
    }
    boolean confirmed = count >= 2 && ready == count && timer.isRunning();
    long seconds = confirmed ? Math.max(0, (timer.remainingTime().toMillis() + 999) / 1000) : 0;
    lobbyProgress =
        "§b宾果 0"
            + ROOM
            + " §f"
            + count
            + "§7/"
            + cap
            + " 人  §a"
            + ready
            + "§7/"
            + count
            + " 就绪  §8┃ "
            + (confirmed ? "§e" + seconds + " 秒" : count < 2 ? "§f等候另一名玩家" : "§f等待全员准备");
    if (changed || tick % 20 == 0)
      for (var p : online)
        if (inRoom(p, state))
          p.method_43502(class_2561.method_43470(lobbyProgress + "  §7右键指南针"), true);
  }

  private static final int ROOM = Integer.getInteger("mx.room", 1);
  private UUID host;
  private boolean late;
  private final Map<UUID, Long> admitted = new HashMap<>();

  private String banner() {
    return "§6宾果 0" + ROOM + " §8┃ §f";
  }

  private Set<UUID> roster(BingoState state) {
    Set<UUID> list = new LinkedHashSet<>();
    for (var t : state.getTeams().values()) for (var m : t.getPlayers()) list.add(m.getUuid());
    return list;
  }

  private void election(MinecraftServer server, BingoState state) {
    var online = server.method_3760().method_14571();
    if (phase == GameState.PREGAME && online.isEmpty()) {
      host = null;
      late = false;
    }
    if (phase != GameState.PREGAME && phase != GameState.PLAYING) return;
    var active = online.stream().filter(p -> competitor(p, state)).toList();
    if (active.isEmpty()) {
      host = null;
      return;
    }
    if (active.stream().noneMatch(p -> id(p).equals(host))) {
      var leader = active.get(0);
      host = id(leader);
      chat(leader, banner() + "§e你是房主。§f/mxroom §7可切换中途加入，当前" + (late ? "§a开启" : "§c关闭"));
    }
  }

  private void enterRound(MinecraftServer server, BingoState state) {
    if (phase != GameState.PLAYING) return;
    for (var it = waiting.entrySet().iterator(); it.hasNext(); ) {
      var slot = it.next();
      UUID u = slot.getKey();
      if (tick < slot.getValue()) continue;
      var p = server.method_3760().method_14602(u);
      it.remove();
      if (p == null) continue;
      if (competitor(p, state)) {
        try {
          Files.deleteIfExists(OUT.resolve("in-" + u + ".ticket"));
        } catch (IOException ex) {
          error(ex);
        }
        chat(p, banner() + "§a已接入本局，§f/mxroom §7打开房间菜单。");
        continue;
      }
      var ticket = OUT.resolve("in-" + u + ".ticket");
      String kind = "";
      try {
        if (Files.isRegularFile(ticket)) {
          String[] fields = Files.readString(ticket).trim().split(" ");
          Files.deleteIfExists(ticket);
          if (fields.length == 3
              && fields[1].equals(String.valueOf(game))
              && Long.parseLong(fields[2]) >= System.currentTimeMillis()) kind = fields[0];
        }
      } catch (IOException | NumberFormatException ex) {
        error(ex);
      }
      final boolean rejoin = roster(state).contains(u);
      if (kind.equals("watch") || (!rejoin && (!kind.equals("late") || !late))) {
        if (!kind.equals("watch") && !rejoin) {
          chat(p, banner() + "§e本局已锁定，请重新选择房间。");
          send(p, ROUTE, "lobby");
        } else chat(p, banner() + "§b正在观战 §7· /mxscores 查看得分，/hub 返回大厅");
        continue;
      }
      // Never hand the player the administrative join permission. Only select
      // a real team with an existing card, using the server's own player name.
      var team =
          state.getTeams().values().stream()
              .filter(t -> color(t) >= 0 && !t.getPlayers().isEmpty())
              .filter(t -> !rejoin || onTeam(t, u))
              .min(
                  Comparator.comparingInt((BingoTeam t) -> t.getPlayers().size())
                      .thenComparingInt(YabBridge::color))
              .orElse(null);
      String name = p.method_7334().getName();
      if (team == null || !name.matches("[a-zA-Z0-9_]{1,16}")) {
        chat(p, banner() + "§e没有可以加入的队伍，已返回大厅。");
        send(p, ROUTE, "lobby");
        continue;
      }
      String target = COLORS.get(color(team));
      server.method_3734().method_44252(server.method_3739(), "join " + target + " " + name);
      admitted.put(u, tick + 200);
      LOG.info(
          "Room {} requested {} for {} team {}",
          ROOM,
          rejoin ? "reconnect" : "late entry",
          name,
          target);
    }
    for (var it = admitted.entrySet().iterator(); it.hasNext(); ) {
      var slot = it.next();
      var p = server.method_3760().method_14602(slot.getKey());
      if (p == null) {
        it.remove();
        continue;
      }
      if (competitor(p, state)) {
        chat(p, banner() + "§a已加入队伍，进度与队友共享。§f/mxboard §7查看本局棋盘。");
        LOG.info("Room {} confirmed playing {}", ROOM, p.method_7334().getName());
        it.remove();
      } else if (tick > slot.getValue()) {
        chat(p, banner() + "§e加入未完成，已返回大厅，请重新选房。");
        send(p, ROUTE, "lobby");
        it.remove();
      }
    }
  }

  private String roomSnapshot(MinecraftServer s, BingoState state, String status) {
    var all = roster(state);
    var playing = eligible(s, state);
    var leader = host == null ? null : s.method_3760().method_14602(host);
    String names = all.stream().map(UUID::toString).collect(Collectors.joining(","));
    return status
        + "|"
        + s.method_3760().method_14571().size()
        + "|"
        + s.method_3802()
        + "|"
        + game
        + "|"
        + (late ? 1 : 0)
        + "|"
        + names
        + "|"
        + playing.size()
        + "|"
        + (leader == null ? "" : leader.method_7334().getName())
        + "|"
        + Math.max(0, previousReady);
  }

  private void assign(MinecraftServer server, BingoState state) {
    if (phase != GameState.PREGAME || waiting.isEmpty() || !state.isLobbyMode()) return;
    var teams = resolve(server, TeamService.class);
    var manager = resolve(server, IPlayerManager.class);
    Map<String, Integer> counts = new HashMap<>();
    for (var t : state.getTeams().values())
      counts.put(t.getId().replace("bingo_", ""), t.getPlayers().size());
    for (var it = waiting.entrySet().iterator(); it.hasNext(); ) {
      var slot = it.next();
      if (slot.getValue() > tick) continue;
      var p = server.method_3760().method_14602(slot.getKey());
      if (p == null) {
        it.remove();
        continue;
      }
      // Keep players' cameras clear when YAB sends an entire party to one point.
      var players = server.method_3760().method_14571();
      if (players.stream().anyMatch(other -> other != p && p.method_5858(other) < 0.81)) {
        for (int dx : new int[] {1, -1, 2, -2, 3, -3}) {
          double x = Math.floor(p.method_23317()) + dx + 0.5,
              y = p.method_23318(),
              z = p.method_23321();
          var feet = class_2338.method_49637(x, y, z);
          var level = p.method_37908();
          if (level.method_22347(feet)
              && level.method_22347(feet.method_10069(0, 1, 0))
              && !level.method_22347(feet.method_10069(0, -1, 0))
              && players.stream()
                  .noneMatch(other -> other != p && other.method_5649(x, y, z) < 0.81)) {
            p.method_5859(x, y, z);
            break;
          }
        }
      }
      var who = manager.forPlayer(p);
      if (!teams.isTeamChosen(who) && !state.getPlayersSpectatingIds().contains(slot.getKey())) {
        var color =
            COLORS.stream()
                .min(Comparator.comparingInt(k -> counts.getOrDefault(k, 0)))
                .orElse("red");
        // The command is asynchronous. Reserve the slot before handling the
        // other connections in this batch, including a simultaneous reset.
        counts.merge(color, 1, Integer::sum);
        server.method_3734().method_44252(p.method_5671(), "join " + color);
        LOG.info("Requested YAB team {} for {}", color, who.getPlayerName());
      }
      var client = clients.get(slot.getKey());
      try {
        Files.deleteIfExists(OUT.resolve("in-" + slot.getKey() + ".ticket"));
      } catch (IOException ex) {
        error(ex);
      }
      if (inRoom(p, state)) compass(p, true);
      chat(
          p,
          banner()
              + "右键指南针或 §b/mxteam §f选队，§b/mxroom §f看人数，§a/ready §f准备，§e"
              + (client == null ? "/mxboard" : client.hotkey)
              + " §f查看棋盘，§b/hub §f返回。");
      chat(p, "§7对准大厅按钮或队伍牌按左键。靠近后也可空手右键。");
      it.remove();
    }
  }

  private String lastSnapshot;
  private long lastPublication;

  private void publishRoom(MinecraftServer server, BingoState state, String status, boolean changed)
      throws IOException {
    // The portal checks freshness for 12s. Publish changed states on the normal
    // scan and keep an unchanged state alive without rewriting it every half second.
    String next = roomSnapshot(server, state, status);
    long now = System.nanoTime();
    if (!changed && next.equals(lastSnapshot) && now - lastPublication < 2_000_000_000L) return;
    atomic("room.state", next);
    lastSnapshot = next;
    lastPublication = now;
  }

  private static final class_2960 VOICE = new class_2960("mengxin:voice");

  private static void voice(class_3222 p, BingoState state) {
    UUID u = id(p);
    String side = "\t宾果等待室";
    if (state.getPlayersSpectatingIds().contains(u) || p.method_7325()) side = "spec\t宾果 · 观战";
    else {
      for (var t : state.getTeams().values())
        if (onTeam(t, u)) {
          int index = color(t);
          side =
              (state.getState() == GameState.PREGAME ? "wait/" : "team/")
                  + t.getId()
                  + "\t宾果 · "
                  + (index >= 0 ? NAMES[index] : t.getId());
          break;
        }
      if (state.getState() == GameState.PLAYING && side.startsWith("\t")) side = "-\t宾果 · 等待分队";
    }
    send(p, VOICE, "S\t\t" + side + "\t");
  }

  private void update(MinecraftServer server) throws IOException {
    var state = resolve(server, BingoState.class);
    if (state == null) return;
    var online = server.method_3760().method_14571();
    for (var player : online) voice(player, state);
    boolean changed = phase != state.getState() || !Objects.equals(game, state.getGameId());
    phase = state.getState();
    if (phase == GameState.PREGAME && state.isLobbyMode() && (changed || tick % 60 == 0)) {
      for (var level : server.method_3738()) {
        if ("bingo:lobby".equals(level.method_27983().method_29177().toString()))
          level.method_14178().method_17297(MENU_TICKET, MENU_CHUNK, 3, 1);
      }
    }
    if (changed) {
      if (phase == GameState.PREGAME || phase == GameState.POSTGAME) {
        late = false;
        host = null;
        admitted.clear();
      }
      LOG.info("Phase {} game {} ({} online)", phase, state.getGameId(), online.size());
      if (!Objects.equals(game, state.getGameId()) || phase == GameState.PREGAME) {
        streaks.clear();
        for (var c : clients.values()) {
          c.track = -1;
          c.bits = null;
        }
      }
      game = state.getGameId();
      if (phase == GameState.PREGAME) for (var p : online) waiting.putIfAbsent(id(p), tick + 25);
      else for (var p : online) compass(p, false);
    }
    if (phase != GameState.POSTGAME && (changed || tick % 40 == 0)) reserveReturns(server);
    election(server, state);
    enterRound(server, state);
    if (changed || tick % 10 == 0) {
      String status =
          switch (phase) {
            case PREGAME -> "WAITING";
            case STARTING, COUNTDOWN -> "STARTING";
            case PLAYING -> "RUNNING";
            case POSTGAME -> "ENDING";
            default -> "PREPARING";
          };
      try {
        publishRoom(server, state, status, changed);
      } catch (IOException e) {
        error(e);
      }
    }
    handleEnd(server, state, changed);
    if (phase != state.getState() || !Objects.equals(game, state.getGameId())) return;
    boolean preview =
        phase == GameState.PREGAME
            && state.isLobbyMode()
            && state.getOptions().getShowPreviewCard()
            && !state.getCards().isEmpty()
            && !state.getActiveCard().getOptions().isHiddenItemsMode();
    if (phase == GameState.PREGAME) {
      // Keep ready resets and team assignment, skip UI work only in a settled empty room.
      if (online.isEmpty()
          && waiting.isEmpty()
          && previousReady == 0
          && previousSize == 0
          && tick % 20 != 0) return;
      assign(server, state);
      if (state.isLobbyMode()) roomProgress(server, state);
    } else {
      previousSize = previousReady = -1;
    }
    if (phase == GameState.PREGAME && tick % 20 == 0 && !online.isEmpty()) syncTools(server, state);
    if (phase != GameState.PLAYING && phase != GameState.POSTGAME && !preview) {
      for (var p : online) {
        var c = clients.get(id(p));
        if (c != null && c.active) {
          send(p, CHANNEL, CLOSE);
          c.active = false;
        }
      }
      return;
    }
    if (game == null) return;
    boolean ending = phase == GameState.POSTGAME;
    if (!ending && clients.isEmpty()) return;
    var info = ending ? state.getGameOverInfo$bingo_common() : null;
    int elapsed = preview ? 0 : seconds(info == null ? state.ingameDuration() : info.getDuration());
    List<MatchEntry> entries = entries(state, info);
    if (entries.isEmpty()) {
      for (var p : online) {
        var c = clients.get(id(p));
        if (c != null && c.active) {
          send(p, CHANNEL, CLOSE);
          c.active = false;
        }
      }
      return;
    }
    if (ending && info != null && !game.equals(recorded)) writeResult(entries, elapsed);
    if (clients.isEmpty()) return;
    var timer = ending || preview ? resolve(server, ReadyTimerState.class) : null;
    boolean allReady = false;
    if (timer != null && timer.isRunning()) {
      var current = eligible(server, state);
      allReady = current.size() >= 2 && current.stream().allMatch(timer::isReady);
    }
    for (var p : online) {
      var uid = id(p);
      var c = clients.get(uid);
      if (c == null) continue;
      var own = entries.stream().filter(r -> r.id.equals(uid)).findFirst().orElse(null);
      boolean spectator = own == null;
      if (preview && (!c.rich || spectator)) {
        if (c.active) {
          send(p, CHANNEL, CLOSE);
          c.active = false;
        }
        continue;
      }
      if (spectator) own = entries.get(0);
      if (own.card == null || own.card.getEntries().size() != 25) {
        if (c.active) {
          send(p, CHANNEL, CLOSE);
          c.active = false;
        }
        continue;
      }
      if (tick % 20 != 0
          && !changed
          && c.active
          && c.spectator == spectator
          && Objects.equals(own.done, c.bits)
          && tick - c.last > 5) continue;
      if (spectator) c.track = -1;
      Frame f = render(own, entries, state, info);
      f.spectator = spectator;
      c.spectator = spectator;
      f.elapsed = elapsed;
      f.ending = ending;
      f.preview = preview;
      if (preview) {
        f.round = "lobby-" + game;
        f.events.clear();
      }
      if (timer != null) {
        f.queued = timer.isReady(uid);
        f.remain = allReady ? seconds(timer.remainingTime()) : 0;
      }
      if (c.track >= 0 && own.done.charAt(c.track) == '1') c.track = -1;
      f.tracked = c.track;
      if (!c.rich && f.events.size() > 40) f.events.subList(40, f.events.size()).clear();
      String payload = JSON.toJson(f);
      while (payload.getBytes(UTF_8).length > 30000 && f.events.size() > 1) {
        f.events.subList(Math.max(1, f.events.size() - 10), f.events.size()).clear();
        payload = JSON.toJson(f);
      }
      send(p, CHANNEL, payload);
      c.active = true;
      c.bits = own.done;
    }
  }

  private static int seconds(Duration d) {
    return d == null ? 0 : (int) Math.min(Integer.MAX_VALUE, Math.max(0, d.toSeconds()));
  }

  // The Kotlin team key is a value class. Its getters have a mangled JVM
  // name, inaccessible in Java source. Use only the two public accessors.
  private static final ClassValue<Map<String, Method>> KEY_ACCESSORS =
      new ClassValue<>() {
        @Override
        protected Map<String, Method> computeValue(Class<?> type) {
          Map<String, Method> table = new HashMap<>();
          for (Method m : type.getMethods()) {
            int dash = m.getName().indexOf('-');
            if (dash > 0 && m.getParameterCount() == 0 && m.getReturnType() == String.class)
              table.putIfAbsent(m.getName().substring(0, dash), m);
          }
          return Map.copyOf(table);
        }
      };

  private static String key(Object obj, String prefix) {
    if (obj == null) return null;
    Method m = KEY_ACCESSORS.get(obj.getClass()).get(prefix);
    if (m != null)
      try {
        return (String) m.invoke(obj);
      } catch (ReflectiveOperationException ignored) {
      }
    return null;
  }

  private static List<MatchEntry> entries(BingoState state, GameOverService.GameOverInfo info) {
    List<MatchEntry> result = new ArrayList<>();
    String winKey = key(info, "getWinningTeamKey");
    for (var pair : state.getTeams().entrySet()) {
      var team = pair.getValue();
      if (team.getPlayers().isEmpty()) continue;
      BingoCard card =
          state.getState() == GameState.PREGAME ? state.getActiveCard() : state.getCard(team);
      if (!team.getCompletedCards().isEmpty() && state.getState() == GameState.POSTGAME)
        card = team.getCompletedCards().get(team.getCompletedCards().size() - 1).getCard();
      if (card == null) card = state.getActiveCard();
      StringBuilder done = new StringBuilder();
      if (card != null)
        for (var cell : card.getEntries()) {
          var obj = card.getObjectives().get(cell.getObjectiveId());
          done.append(obj != null && obj.getTeamsAchieved().containsKey(pair.getKey()) ? '1' : '0');
        }
      if (done.length() != 25) continue;
      int lines = card.countLines(team);
      boolean win = team.isWinner() || pair.getKey().getId().equals(winKey);
      for (var player : team.getPlayers())
        result.add(
            new MatchEntry(
                player.getUuid(), player.getName(), team, card, done.toString(), lines, win));
    }
    return result;
  }

  private static String simplify(String id) {
    return id == null ? "" : id.replaceFirst("^minecraft:", "");
  }

  private static String icon(IItemStack stack) {
    if (stack == null || stack.isEmpty()) return "";
    String id = simplify(stack.getIdentifier().toString());
    return id.matches("[a-z0-9_]{1,70}") ? id : "";
  }

  private static String text(IText value) {
    return value == null ? "" : value.getValue().method_10858(64);
  }

  private void cell(Frame f, BingoCard card, int i) {
    var e = card.getEntries().get(i);
    var o = card.getObjectives().get(e.getObjectiveId());
    var display = e.getDisplay();
    if (display == null && o != null) display = o.getDisplay();
    String item = display == null ? "" : icon(display.getItem());
    String id = e.getObjectiveId();
    boolean simple = o instanceof BingoObjective.ItemEntry;
    f.counts[i] = simple ? Math.max(1, ((BingoObjective.ItemEntry) o).getItemCount()) : 1;
    String task = simple ? ((BingoObjective.ItemEntry) o).getItemId() : id;
    item = icons.getOrDefault(id, icons.getOrDefault(task, item));
    if (item.isEmpty() && simple) item = simplify(task);
    String[] trans = labels.get(id);
    if (trans == null) trans = labels.get(task);
    if (trans == null) trans = labels.get(simplify(task));
    String label = display == null ? "" : text(display.getName());
    String hint =
        display == null
            ? ""
            : display.getLore().stream().map(YabBridge::text).collect(Collectors.joining(" "));
    if (trans != null) {
      label = trans[1];
      hint = trans[2];
    }
    if (label.isBlank()) label = simplify(task).replace('_', ' ');
    if (hint.isBlank()) hint = simple ? "取得物品后由服务器自动判定" : "达成目标后由服务器自动判定";
    if (simple && ((BingoObjective.ItemEntry) o).getItemCount() > 1) {
      int amount = ((BingoObjective.ItemEntry) o).getItemCount();
      label += " ×" + amount;
    }
    f.items[i] = item.matches("[a-z0-9_]{1,70}") ? item : "paper";
    f.labels[i] = label;
    f.hints[i] = hint.length() > 90 ? hint.substring(0, 90) : hint;
    f.kinds[i] = simple && !id.contains("challenge/") ? "item" : "objective";
  }

  private int[] streak(MatchEntry entry, GameOverService.GameOverInfo end) {
    if (end != null) {
      var row = end.getPlayerInfo().get(entry.id);
      if (row != null) return pair(row.getWinStreak(), row.getBestWinStreak());
    }
    return streaks.computeIfAbsent(
        entry.id,
        uuid -> {
          var stats = BingoApi.getPlayerStats(uuid);
          return stats == null ? new int[2] : pair(stats.getWinStreak(), stats.getWinStreakBest());
        });
  }

  private static int[] pair(long current, Long best) {
    return new int[] {(int) current, (int) Math.max(current, best == null ? 0 : best)};
  }

  private Frame render(
      MatchEntry own, List<MatchEntry> all, BingoState state, GameOverService.GameOverInfo info) {
    Frame f = new Frame();
    f.round = game.toString();
    f.you = own.name;
    f.rival = "";
    var opts = own.card.getOptions();
    var goal = opts.getGoal();
    f.goal = goal instanceof BingoGoal.Lines lines ? lines.getLines() : 12;
    f.difficulty =
        opts.isLockoutMode()
            ? "抢占"
            : opts.isInventoryMode() ? "持有" : opts.isHiddenItemsMode() ? "隐藏" : "宾果";
    for (int i = 0; i < 25; i++) {
      if (opts.isHiddenItemsMode() && phase == GameState.PLAYING && own.done.charAt(i) == '0') {
        var entry = own.card.getEntries().get(i);
        var objective = own.card.getObjectives().get(entry.getObjectiveId());
        if (objective == null
            || objective.getTeamsSeen().stream()
                .noneMatch(k -> k.getId().equals(own.team.getId()))) {
          f.items[i] = "barrier";
          f.labels[i] = "未知目标";
          f.hints[i] = "探索并发现隐藏目标";
          f.kinds[i] = "hidden";
          f.counts[i] = 1;
          continue;
        }
      }
      cell(f, own.card, i);
    }
    Map<String, String> names = new HashMap<>();
    List<MatchEntry> sorted = new ArrayList<>(all);
    sorted.sort(Comparator.comparingInt(e -> e == own ? 0 : e.team == own.team ? 2 : 1));
    for (var e : sorted) {
      if (f.players.size() >= 20) break;
      if (f.rival.isEmpty() && e.team != own.team) f.rival = e.name;
      names.putIfAbsent(e.team.getId(), e.name);
      var stats = streak(e, info);
      String color =
          e.team
              .getId()
              .toLowerCase(Locale.ROOT)
              .replaceFirst("^.*:", "")
              .replaceFirst("^bingo_", "");
      f.players.add(
          new Row(
              e.name,
              e.done,
              e.lines,
              stats[0],
              stats[1],
              COLORS.contains(color) ? color : "gray"));
      if (phase == GameState.POSTGAME && e.won)
        f.events.add(
            new Note(
                seconds(info == null ? state.ingameDuration() : info.getDuration()),
                e.name,
                e.lines == 12 ? "完成棋盘！" : "赢得本局！",
                -1,
                "win"));
    }
    if (info != null && f.events.isEmpty())
      f.events.add(new Note(seconds(info.getDuration()), "", "本局结束，平局", -1, "info"));
    List<GameMessage> msgs = new ArrayList<>(state.getGameMessages());
    // A scoring tick can create an item, line and lead change together.
    // Render the result above the objective, including equal timestamps.
    msgs.sort(
        Comparator.comparing(GameMessage::getTimeElapsed)
            .reversed()
            .thenComparingInt(
                m ->
                    m instanceof GameMessage.CardCompleted
                        ? 0
                        : m instanceof GameMessage.LeadingTeam
                            ? 1
                            : m instanceof GameMessage.LineScored ? 2 : 3));
    for (var m : msgs) {
      if (f.events.size() >= 112) break;
      String team = key(m, "getTeam");
      String who = names.getOrDefault(team, team == null ? "" : team);
      int time = seconds(m.getTimeElapsed());
      if (m instanceof GameMessage.ItemScored ev) {
        if (ev.getPlayer() != null) who = ev.getPlayer().getName();
        String item = ev.getImage() == null ? "" : icon(ev.getImage().getItem());
        int slot = -1;
        boolean special =
            ev.getDecoration() != null && "ADVANCEMENT".equals(ev.getDecoration().name());
        for (int pos = 0; pos < 25; pos++) {
          if (!f.items[pos].equals(item)) continue;
          if (slot < 0) slot = pos;
          if (special == "objective".equals(f.kinds[pos])) {
            slot = pos;
            break;
          }
        }
        String title =
            slot >= 0
                ? f.labels[slot]
                : opts.isHiddenItemsMode() && phase == GameState.PLAYING
                    ? "隐藏目标"
                    : text(ev.getItemName());
        f.events.add(
            new Note(
                time,
                who,
                (ev.isLost() ? "失去了物品" : "完成了任务") + " [" + title + "]",
                slot,
                ev.isLost() ? "lost" : "item"));
      } else if (m instanceof GameMessage.LineScored ev) {
        f.events.add(new Note(time, who, "已完成 " + ev.getLines() + " 条连线！", -1, "line"));
      } else if (m instanceof GameMessage.LeadingTeam ev) {
        String score =
            ev.getLines() != null
                ? ev.getLines() + " 条连线"
                : ev.getItems() != null
                    ? ev.getItems() + " 个任务"
                    : ev.getCards() != null ? ev.getCards() + " 张棋盘" : "";
        f.events.add(
            new Note(
                time,
                who,
                (score.isEmpty() ? "" : "以 " + score + " ") + (ev.isTied() ? "并列领先！" : "领先！"),
                -1,
                "lead"));
      } else if (m instanceof GameMessage.CardCompleted) {
        f.events.add(new Note(time, who, "完成了棋盘目标", -1, "info"));
      }
    }
    return f;
  }

  private void writeResult(List<MatchEntry> entries, int elapsed) throws IOException {
    Path saved = OUT.resolve(".last-game");
    if (Files.isRegularFile(saved)
        && game.toString().equals(Files.readString(saved, UTF_8).trim())) {
      recorded = game;
      return;
    }
    StringBuilder rows = new StringBuilder();
    for (var r : entries) {
      if (!r.name.matches("[A-Za-z0-9_]{1,16}")) continue;
      int count = (int) r.done.chars().filter(ch -> ch == '1').count();
      rows.append(r.name)
          .append('\t')
          .append(r.won ? 1 : 0)
          .append('\t')
          .append(count)
          .append('\t')
          .append(r.lines)
          .append('\t')
          .append(elapsed)
          .append('\n');
    }
    if (rows.length() == 0) return;
    atomic(game + ".txt", rows.toString());
    atomic(".last-game", game.toString());
    recorded = game;
    LOG.info("Exported game {} with {} players, duration {}s", game, entries.size(), elapsed);
  }

  private static void atomic(String name, String value) throws IOException {
    Files.createDirectories(OUT);
    Path part = OUT.resolve(name + ".part");
    Files.writeString(part, value, UTF_8);
    try {
      Files.move(part, OUT.resolve(name), ATOMIC_MOVE, REPLACE_EXISTING);
    } catch (AccessDeniedException ex) {
      // A Windows file viewer can briefly hold the heartbeat file. Never drop a result.
      if (!name.equals("room.state")) throw ex;
      Files.deleteIfExists(part);
    }
  }
}
