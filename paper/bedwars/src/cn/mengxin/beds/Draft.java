package cn.mengxin.beds;

import java.util.*;

/**
 * Deterministic, balanced allocation. Explicit reservations are filled in click order. Party
 * members who did not reserve a color are grouped whenever space allows.
 */
final class Draft {
  record Seat(UUID id, int wanted, int order, UUID party) {}

  static Map<UUID, Integer> seats(List<Seat> players, int teams, int cap) {
    int n = players.size();
    if (n == 0) return Map.of();
    if (teams < 2 || cap < 1 || teams * cap < n)
      throw new IllegalArgumentException("Invalid arena capacity");
    var chosen = new ArrayList<>(players);
    chosen.sort(Comparator.comparingInt(Seat::order));
    var counts = new LinkedHashMap<Integer, Integer>();
    for (var s : chosen)
      if (s.wanted >= 0 && s.wanted < teams) counts.merge(s.wanted, 1, Integer::sum);
    // Unselected players fill remaining rooms. With two people, always keep a rival.
    int active = Math.min(n, Math.max(2, Math.max(counts.size(), (n + cap - 1) / cap)));
    for (int t = 0; counts.size() < active; t++) counts.putIfAbsent(t, 0);
    var colors = new ArrayList<>(counts.keySet());
    colors.sort(Comparator.comparingInt((Integer t) -> counts.get(t)).reversed());
    int[] free = new int[teams];
    for (int i = 0; i < active; i++) free[colors.get(i)] = n / active + (i < n % active ? 1 : 0);
    var result = new LinkedHashMap<UUID, Integer>();
    var groups = new LinkedHashMap<UUID, List<Seat>>();
    var mates = new HashMap<UUID, List<Integer>>();
    for (var p : chosen) {
      if (p.wanted >= 0 && p.wanted < teams && free[p.wanted] > 0) {
        result.put(p.id, p.wanted);
        free[p.wanted]--;
        mates.computeIfAbsent(p.party, k -> new ArrayList<>()).add(p.wanted);
      } else groups.computeIfAbsent(p.party, k -> new ArrayList<>()).add(p);
    }
    var pending = new ArrayList<>(groups.values());
    pending.sort(Comparator.comparingInt((List<Seat> g) -> g.size()).reversed());
    for (List<Seat> g : pending) {
      int preferred = -1;
      var friends = mates.getOrDefault(g.get(0).party, List.of());
      for (var p : g) {
        if (preferred < 0 || free[preferred] <= 0) {
          preferred =
              colors.stream()
                  .filter(t -> free[t] > 0)
                  .max(
                      Comparator.comparingInt(
                          t -> (friends.contains(t) ? teams + cap : 0) + free[t]))
                  .orElseThrow();
        }
        result.put(p.id, preferred);
        free[preferred]--;
      }
    }
    return result;
  }
}
