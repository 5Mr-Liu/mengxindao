package cn.mengxin.lobby;

import java.io.File;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;

/** %mxlobby_room_sw1%, %mxlobby_mode_sw%, %mxlobby_sw_wins% etc. */
public final class MengXinPapi extends PlaceholderExpansion {
  private static final Map<String, String> STATS =
      Map.of(
          "pvp",
          "MengXinPvP",
          "sw",
          "MengXinSkyWars",
          "tnt",
          "MengXinTntRun",
          "bingo",
          "MengXinBingo");
  private final MengXinLobby plugin;

  private record Table(
      long timestamp, long bytes, Map<String, Row> rows, java.util.List<Row> board) {}

  record Row(String name, long wins, long games, long kills, long streak, long beds, long finals) {}

  private long nextBedPoll = 0;
  private boolean sqlWarned;
  private final Map<String, Table> cache = new ConcurrentHashMap<>();

  MengXinPapi(MengXinLobby plugin) {
    this.plugin = plugin;
  }

  @Override
  public String getIdentifier() {
    return "mxlobby";
  }

  @Override
  public String getAuthor() {
    return "mengxin";
  }

  @Override
  public String getVersion() {
    return plugin.getDescription().getVersion();
  }

  @Override
  public boolean persist() {
    return true;
  }

  // The Stats store uses UUIDs at the root. No YAML or file reads on a GUI
  // callback; replace whole immutable tables after an out-of-thread refresh.
  void pollStats() {
    if (System.nanoTime() - nextBedPoll >= 0) {
      nextBedPoll = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
      pollBedWars();
    }
    for (var source : STATS.entrySet()) {
      String id = source.getKey();
      File path =
          new File(
              new File(plugin.getDataFolder().getParentFile(), source.getValue()), "stats.yml");
      if (!path.isFile()) {
        cache.remove(id);
        continue;
      }
      long modified = path.lastModified(), size = path.length();
      Table old = cache.get(id);
      if (old != null && modified == old.timestamp && size == old.bytes) continue;
      if (size == 0) continue;
      try {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(path);
        Map<String, Row> rows = new HashMap<>();
        for (String uuid : yaml.getKeys(false)) {
          var section = yaml.getConfigurationSection(uuid);
          if (section != null)
            rows.put(
                uuid,
                new Row(
                    section.getString("name", "?"),
                    section.getLong("wins"),
                    section.getLong("games"),
                    section.getLong("kills"),
                    section.getLong("bestStreak"),
                    0,
                    0));
        }
        if (modified == path.lastModified() && size == path.length())
          publish(id, modified, size, rows);
      } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException ex) {
        // A concurrent stats save can be in progress. Keep the last good data.
      }
    }
  }

  private void publish(String id, long stamp, long size, Map<String, Row> rows) {
    var board =
        rows.values().stream()
            .filter(r -> r.games() > 0 || r.wins() > 0)
            .sorted(
                java.util.Comparator.comparingLong(Row::wins)
                    .reversed()
                    .thenComparing(java.util.Comparator.comparingLong(Row::kills).reversed())
                    .thenComparing(Row::name, String.CASE_INSENSITIVE_ORDER))
            .limit(10)
            .toList();
    cache.put(id, new Table(stamp, size, Map.copyOf(rows), board));
  }

  private void pollBedWars() {
    File file = new File(plugin.getDataFolder().getParentFile(), "BedWars1058/Cache/shop.db");
    if (!file.isFile()) {
      cache.remove("bw");
      return;
    }
    // Read only the server's established SQLite store. No joins, writes or
    // network calls in the main thread, including on a menu refresh.
    try (var db =
            java.sql.DriverManager.getConnection(
                "jdbc:sqlite:" + file.toURI().toASCIIString() + "?mode=ro&busy_timeout=300");
        var st = db.createStatement();
        var rs =
            st.executeQuery(
                "SELECT uuid,name,wins,games_played,kills,final_kills,beds_destroyed FROM global_stats")) {
      Map<String, Row> data = new HashMap<>();
      while (rs.next()) {
        String name = rs.getString("name"), id = rs.getString("uuid");
        if (id == null || name == null) continue;
        data.put(
            id,
            new Row(
                name,
                rs.getLong("wins"),
                rs.getLong("games_played"),
                rs.getLong("kills") + rs.getLong("final_kills"),
                0,
                rs.getLong("beds_destroyed"),
                rs.getLong("final_kills")));
      }
      publish("bw", file.lastModified(), file.length(), data);
      sqlWarned = false;
    } catch (java.sql.SQLException ex) {
      if (!sqlWarned) plugin.getLogger().warning("起床战绩暂时不可读，稍后自动重试。" + ex.getMessage());
      sqlWarned = true;
    }
  }

  java.util.List<Row> top(String mode) {
    Table table = cache.get(mode);
    return table == null ? java.util.List.of() : table.board;
  }

  Row player(String mode, OfflinePlayer player) {
    Table table = cache.get(mode);
    return player == null || table == null ? null : table.rows.get(player.getUniqueId().toString());
  }

  @Override
  public String onRequest(OfflinePlayer player, String params) {
    String key = params.toLowerCase(Locale.ROOT);
    String match = plugin.directory.placeholder(key);
    if (match != null) return match;
    if (key.equals("player"))
      return player == null || player.getName() == null ? "玩家" : player.getName();
    String[] parts = key.split("_", 2);
    if (parts.length != 2 || (!STATS.containsKey(parts[0]) && !parts[0].equals("bw"))) return null;
    Row row = player(parts[0], player);
    if (row == null) return "0";
    return switch (parts[1]) {
      case "wins" -> String.valueOf(row.wins);
      case "games" -> String.valueOf(row.games);
      case "kills" -> String.valueOf(row.kills);
      case "streak" -> String.valueOf(row.streak);
      case "beds" -> String.valueOf(row.beds);
      case "finals" -> String.valueOf(row.finals);
      default -> null;
    };
  }
}
