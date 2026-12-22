package cn.mengxin.ui;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Persist match statistics to YAML. */
public final class Stats {

  public static class Entry {
    public String name = "?";
    public int wins;
    public int games;
    public int kills;
    public int deaths;
    public int streak;
    public int bestStreak;
  }

  private final File file;
  private final Map<UUID, Entry> data = new LinkedHashMap<>();

  public Stats(File file) {
    this.file = file;
    load();
  }

  private void load() {
    if (file == null || !file.exists()) return;
    try {
      YamlConfiguration c = YamlConfiguration.loadConfiguration(file);
      for (String k : c.getKeys(false)) {
        ConfigurationSection s = c.getConfigurationSection(k);
        if (s == null) continue;
        UUID id;
        try {
          id = UUID.fromString(k);
        } catch (Throwable t) {
          continue;
        }
        Entry e = new Entry();
        e.name = s.getString("name", "?");
        e.wins = s.getInt("wins", 0);
        e.games = s.getInt("games", 0);
        e.kills = s.getInt("kills", 0);
        e.deaths = s.getInt("deaths", 0);
        e.streak = s.getInt("streak", 0);
        e.bestStreak = s.getInt("bestStreak", 0);
        data.put(id, e);
      }
    } catch (Throwable ignored) {
    }
  }

  public synchronized void save() {
    try {
      if (file == null) return;
      if (file.getParentFile() != null && !file.getParentFile().exists())
        file.getParentFile().mkdirs();
      YamlConfiguration c = new YamlConfiguration();
      for (Map.Entry<UUID, Entry> en : data.entrySet()) {
        String b = en.getKey().toString();
        Entry e = en.getValue();
        c.set(b + ".name", e.name);
        c.set(b + ".wins", e.wins);
        c.set(b + ".games", e.games);
        c.set(b + ".kills", e.kills);
        c.set(b + ".deaths", e.deaths);
        c.set(b + ".streak", e.streak);
        c.set(b + ".bestStreak", e.bestStreak);
      }
      c.save(file);
    } catch (Throwable ignored) {
    }
  }

  private Entry entry(UUID id, String name) {
    Entry e = data.get(id);
    if (e == null) {
      e = new Entry();
      data.put(id, e);
    }
    if (name != null && !name.isEmpty()) e.name = name;
    return e;
  }

  public synchronized Entry get(UUID id) {
    Entry e = data.get(id);
    return e != null ? e : new Entry();
  }

  public synchronized void addGame(UUID id, String name) {
    entry(id, name).games++;
    save();
  }

  /** Record a win. */
  public synchronized void addWin(UUID id, String name) {
    Entry e = entry(id, name);
    e.wins++;
    e.streak++;
    if (e.streak > e.bestStreak) e.bestStreak = e.streak;
    save();
  }

  public synchronized void addKill(UUID id, String name) {
    entry(id, name).kills++;
    save();
  }

  public synchronized void addDeath(UUID id, String name) {
    Entry e = entry(id, name);
    e.deaths++;
    e.streak = 0;
    save();
  }

  /** Increment the win streak and return its new value. */
  public synchronized int addWinStreak(UUID id, String name) {
    Entry e = entry(id, name);
    e.streak++;
    if (e.streak > e.bestStreak) e.bestStreak = e.streak;
    save();
    return e.streak;
  }

  /** Reset the current win streak. */
  public synchronized void resetStreak(UUID id, String name) {
    Entry e = entry(id, name);
    e.streak = 0;
    save();
  }

  public synchronized Entry byName(String name) {
    if (name == null) return null;
    for (Entry e : data.values()) {
      if (e.name != null && e.name.equalsIgnoreCase(name)) return e;
    }
    return null;
  }

  /** Sort by wins, kills, games, K/D or streak. */
  public synchronized List<Entry> top(String field, int limit) {
    List<Entry> list = new ArrayList<>(data.values());
    Comparator<Entry> cmp;
    if ("kills".equalsIgnoreCase(field)) {
      cmp =
          (a, b) ->
              b.kills != a.kills
                  ? Integer.compare(b.kills, a.kills)
                  : Integer.compare(b.wins, a.wins);
    } else if ("games".equalsIgnoreCase(field)) {
      cmp =
          (a, b) ->
              b.games != a.games
                  ? Integer.compare(b.games, a.games)
                  : Integer.compare(b.wins, a.wins);
    } else if ("kd".equalsIgnoreCase(field)) {
      cmp =
          (a, b) -> {
            double ka = a.deaths == 0 ? a.kills : a.kills / (double) a.deaths;
            double kb = b.deaths == 0 ? b.kills : b.kills / (double) b.deaths;
            return Double.compare(kb, ka);
          };
    } else if ("streak".equalsIgnoreCase(field)) {
      cmp =
          (a, b) ->
              b.bestStreak != a.bestStreak
                  ? Integer.compare(b.bestStreak, a.bestStreak)
                  : Integer.compare(b.wins, a.wins);
    } else {
      cmp =
          (a, b) ->
              b.wins != a.wins
                  ? Integer.compare(b.wins, a.wins)
                  : Integer.compare(b.kills, a.kills);
    }
    list.sort(cmp);
    if (limit > 0 && list.size() > limit) return new ArrayList<>(list.subList(0, limit));
    return list;
  }
}
