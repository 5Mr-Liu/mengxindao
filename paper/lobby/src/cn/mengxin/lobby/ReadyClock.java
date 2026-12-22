package cn.mengxin.lobby;

import java.util.*;

/** Only the current roster can consent to a start. There is no population timer. */
final class ReadyClock {
  final int cap;
  final Set<UUID> ready = new LinkedHashSet<>();
  final Map<UUID, Long> joined = new LinkedHashMap<>();
  int seconds = -1;
  private long end = -1;

  ReadyClock(int cap) {
    this.cap = cap;
  }

  void sync(Set<UUID> players, long now) {
    boolean left = !players.containsAll(joined.keySet());
    if (left) ready.clear();
    if (!joined.keySet().equals(players)) end = -1;
    joined.keySet().retainAll(players);
    ready.retainAll(players);
    for (UUID id : players) joined.putIfAbsent(id, now);
    if (players.size() < 2 || !ready.equals(players)) {
      seconds = -1;
      end = -1;
    } else {
      if (end < 0) end = now + 100;
      seconds = (int) Math.max(0, (end - now + 19) / 20);
    }
  }

  void toggle(UUID player) {
    if (joined.containsKey(player) && !ready.remove(player)) ready.add(player);
  }
}
