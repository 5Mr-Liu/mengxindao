package cn.mengxin.lobby;

import java.util.*;

public final class ReadyClockTest {
  static void check(ReadyClock c, Set<UUID> players, long tick, int exp) {
    c.sync(players, tick);
    if (c.seconds != exp) throw new AssertionError(tick + " = " + c.seconds + " expected " + exp);
  }

  public static void main(String[] args) {
    for (int cap : new int[] {2, 4, 6, 8, 12, 16, 20}) {
      var c = new ReadyClock(cap);
      var a = UUID.randomUUID();
      var b = UUID.randomUUID();
      var more = UUID.randomUUID();
      var roster = new LinkedHashSet<UUID>();
      roster.add(a);
      check(c, roster, 0, -1);
      c.toggle(a);
      check(c, roster, 9000, -1);
      roster.add(b);
      check(c, roster, 9100, -1);
      while (roster.size() < cap) roster.add(UUID.randomUUID());
      check(c, roster, 9200, -1);
      check(c, roster, 19000, -1);
      for (var id : roster) if (!id.equals(a)) c.toggle(id);
      check(c, roster, 19001, 5);
      check(c, roster, 19100, 1);
      c.toggle(a);
      check(c, roster, 19101, -1);
      c.toggle(a);
      check(c, roster, 19105, 5);
      roster.remove(b);
      check(c, roster, 19205, -1);
      if (!c.ready.isEmpty()) throw new AssertionError("departure");
      roster.add(b);
      check(c, roster, 19206, -1);
      roster.forEach(c::toggle);
      check(c, roster, 19207, 5);
      if (cap > 2) {
        roster.remove(b);
        check(c, roster, 19208, -1);
        roster.forEach(c::toggle);
        check(c, roster, 19209, 5);
        roster.add(more);
        check(c, roster, 19260, -1);
        c.toggle(more);
      }
      check(c, roster, 19261, cap > 2 ? 5 : 3);
      check(c, roster, 19361, 0);
    }
    System.out.println("OK 7 room sizes, idle, full, solo, cancellation, quit, join and re-ready");
  }
}
