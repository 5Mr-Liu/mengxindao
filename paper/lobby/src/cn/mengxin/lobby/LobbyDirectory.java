package cn.mengxin.lobby;

import cn.mengxin.ui.GameUi;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

/**
 * Keep Bukkit/world queries on the main thread. PlaceholderAPI and open menus read one immutable
 * view and cannot race a join or world unload.
 */
final class LobbyDirectory {
  private static final Map<String, List<String>> MODES =
      Map.of(
          "bw",
          List.of(
              "bw4a",
              "bw4b",
              "bw4c",
              "bw4d",
              "bw8a",
              "bw8b",
              "bw8c",
              "bw8d",
              "mengxin1",
              "mengxin2"),
          "sw",
          List.of("sw3", "sw4", "sw5", "sw6", "sw7", "sw8", "sw1", "sw2"),
          "pvp",
          List.of("pvp1", "pvp2"),
          "tntrun",
          List.of("tr1", "tr2"),
          "bingo",
          List.of("bingo1", "bingo2", "bingo3", "bingo4"),
          "hg",
          List.of("hg1"));
  static final Map<String, List<String>> GROUPS =
      Map.of(
          "bw4",
          MODES.get("bw").subList(0, 4),
          "bw8",
          MODES.get("bw").subList(4, 8),
          "duel",
          MODES.get("bw").subList(8, 10),
          "solo",
          MODES.get("sw").subList(0, 4),
          "duo",
          MODES.get("sw").subList(4, 6),
          "small",
          MODES.get("sw").subList(6, 8));

  static List<String> rooms(String mode) {
    return GROUPS.getOrDefault(mode, MODES.getOrDefault(mode, List.of()));
  }

  static String mode(String group) {
    return switch (group) {
      case "bw4", "bw8", "duel" -> "bw";
      case "solo", "duo", "small" -> "sw";
      default -> group;
    };
  }

  private static final Map<String, String> PLUGINS =
      Map.of(
          "sw",
          "MengXinSkyWars",
          "pvp",
          "MengXinPvP",
          "tntrun",
          "MengXinTntRun",
          "bingo",
          "MengXinBingo");
  private final MengXinLobby owner;
  private final Set<String> warned = new java.util.HashSet<>();

  private record View(Map<String, Room> rooms, int online, int limit) {}

  private volatile View view = new View(Map.of(), 0, 0);
  private static final Room ABSENT = new Room("OFFLINE", 0, 0);

  private record Room(String state, int playing, int capacity) {
    boolean accepts() {
      return (state.equals("WAITING") || state.equals("STARTING")) && playing < capacity;
    }

    String status() {
      if (state.equals("OFFLINE")) return "&8暂未开放";
      if (state.equals("RESETTING")) return "&6正在重置";
      String label =
          switch (state) {
            case "WAITING" -> playing == 0 ? "&a可加入" : "&a等人中";
            case "STARTING" -> "&e倒计时";
            case "PREPARING" -> "&e准备中";
            case "RUNNING", "PLAYING" -> "&c进行中";
            case "ENDING", "RESTARTING" -> "&6结算中";
            default -> "&7准备中";
          };
      if (playing >= capacity && (state.equals("WAITING") || state.equals("STARTING")))
        label = "&6已满员";
      return label + "  &f" + playing + "&7/" + capacity;
    }
  }

  LobbyDirectory(MengXinLobby owner) {
    this.owner = owner;
  }

  private Room read(String mode, String id) {
    try {
      if (mode.equals("bw")) {
        if (!Bukkit.getPluginManager().isPluginEnabled("BedWars1058")) return ABSENT;
        var api = Bukkit.getServicesManager().load(com.andrei1058.bedwars.api.BedWars.class);
        var arena = api == null ? null : api.getArenaUtil().getArenaByName(id);
        if (arena == null) return new Room("RESETTING", 0, 0);
        return new Room(
            arena.getStatus().name().toUpperCase(Locale.ROOT),
            arena.getPlayers().size(),
            arena.getMaxPlayers());
      }
      if (mode.equals("hg")) {
        Plugin game = Bukkit.getPluginManager().getPlugin("HungerGames");
        World w = Bukkit.getWorld(id);
        if (game == null || !game.isEnabled()) return ABSENT;
        if (w == null) return new Room("PREPARING", 0, 6);
        boolean busy =
            Boolean.TRUE.equals(
                game.getClass()
                    .getMethod("isGameStartingOrStarted", String.class)
                    .invoke(null, id));
        return new Room(busy ? "RUNNING" : "WAITING", w.getPlayers().size(), 6);
      }
      Plugin game = Bukkit.getPluginManager().getPlugin(PLUGINS.get(mode));
      if (game == null || !game.isEnabled()) return ABSENT;
      // Only primitive data crosses the independent plugin classloaders.
      Object value = game.getClass().getMethod("lobbyStatus", String.class).invoke(game, id);
      if (!(value instanceof String raw) || raw.isEmpty()) return ABSENT;
      String[] args = raw.split("\\|");
      if (args.length != 3 || args[0].equalsIgnoreCase("DISABLED")) return ABSENT;
      int cap = Math.min(Bukkit.getMaxPlayers(), Integer.parseInt(args[2]));
      return new Room(args[0].toUpperCase(Locale.ROOT), Integer.parseInt(args[1]), cap);
    } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
      if (warned.add(mode)) owner.getLogger().warning("无法读取 " + mode + " 房间状态，继续支持手动选图。" + e);
      return ABSENT;
    }
  }

  void refresh() {
    Map<String, Room> rooms = new HashMap<>();
    MODES.forEach((mode, ids) -> ids.forEach(id -> rooms.put(id, read(mode, id))));
    view = new View(Map.copyOf(rooms), Bukkit.getOnlinePlayers().size(), Bukkit.getMaxPlayers());
  }

  /**
   * Re-read rooms at decision time: a second simultaneous click should fill the queue the first
   * player just started. Randomize only exact ties.
   */
  String quick(String group) {
    String mode = mode(group);
    String best = null, resetting = null;
    int highest = -1, ties = 0;
    for (String id : rooms(group)) {
      Room r = read(mode, id);
      if (mode.equals("bw") && (r.state.equals("RESTARTING") || r.state.equals("RESETTING")))
        resetting = id;
      if (!r.accepts()) continue;
      if (r.playing > highest) {
        best = id;
        highest = r.playing;
        ties = 1;
      } else if (r.playing == highest && ThreadLocalRandom.current().nextInt(++ties) == 0)
        best = id;
    }
    return best != null ? best : resetting;
  }

  String sign(String mode) {
    View snap = view;
    int free = 0, queued = 0;
    for (String id : rooms(mode)) {
      Room r = snap.rooms.getOrDefault(id, ABSENT);
      if (r.accepts()) {
        free++;
        queued += r.playing;
      }
    }
    if (queued > 0) return "&e" + queued + " 人等候";
    return free > 0 ? "&a" + free + " 图可选" : "&6进行中";
  }

  String sidebar(String mode) {
    View snap = view;
    int playing = 0, active = 0;
    for (String id : rooms(mode)) {
      Room r = snap.rooms.getOrDefault(id, ABSENT);
      if (!r.state.equals("OFFLINE")) active++;
      playing += r.playing;
    }
    if (active == 0) return "&8维护中";
    if (playing == 0) return "&a可加入";
    return "&b" + playing + " 人";
  }

  String summary(String mode) {
    View s = view;
    int occupied = 0, queues = 0, available = 0, active = 0;
    for (String id : rooms(mode)) {
      Room room = s.rooms.getOrDefault(id, ABSENT);
      if (!room.state.equals("OFFLINE")) active++;
      occupied += room.playing;
      if (room.accepts()) {
        available++;
        queues += room.playing;
      }
    }
    if (active == 0) return "&8暂未开放";
    if (queues > 0) return "&a" + queues + " 人等开局";
    if (available == 0) return "&e暂无空位";
    return "&b" + occupied + " 人  &8·  &a" + available + (mode.equals("bingo") ? " 间可选" : " 图可选");
  }

  String room(String id) {
    return view.rooms.getOrDefault(id, ABSENT).status();
  }

  int online() {
    return view.online;
  }

  int limit() {
    return view.limit;
  }

  String placeholder(String key) {
    if (key.equals("online")) return String.valueOf(online());
    if (key.equals("limit")) return String.valueOf(limit());
    if (key.startsWith("room_")) return GameUi.color(room(key.substring(5)));
    if (key.startsWith("mode_")) return GameUi.color(summary(key.substring(5)));
    return null;
  }
}
