package cn.mengxin.beds;

import java.util.*;

public final class DraftTest {
  private static UUID id(int i) {
    return new UUID(0, i + 1);
  }

  private static void check(boolean valid, String error) {
    if (!valid) throw new AssertionError(error);
  }

  public static void main(String[] args) {
    Random rng = new Random(1058);
    int trials = 0;
    for (int teams : new int[] {4, 8}) {
      int cap = 16 / teams;
      for (int n = 2; n <= 16; n++) {
        for (int scenario = 0; scenario < 200; scenario++) {
          var players = new ArrayList<Draft.Seat>();
          for (int i = 0; i < n; i++) {
            int color =
                switch (scenario) {
                  case 0 -> -1;
                  case 1 -> teams - 1;
                  case 2 -> i % teams;
                  default -> rng.nextInt(teams + 1) - 1;
                };
            players.add(new Draft.Seat(id(i), color, i, id(i / 2)));
          }
          Collections.shuffle(players, rng);
          var plan = Draft.seats(players, teams, cap);
          check(plan.equals(Draft.seats(players, teams, cap)), "non-deterministic");
          int[] sizes = new int[teams];
          for (var seat : players) {
            int color = plan.get(seat.id());
            check(++sizes[color] <= cap, "team overfull");
            if (scenario == 2) check(color == seat.wanted(), "balanced reservations ignored");
          }
          var active = Arrays.stream(sizes).filter(i -> i > 0).summaryStatistics();
          check(active.getCount() >= 2, "no opponent");
          check(active.getMax() - active.getMin() <= 1, "unequal sizes");
          check(active.getSum() == n && plan.size() == n, "lost or extra players");
          if (scenario == 1) check(plan.get(id(0)) == teams - 1, "first preference lost");
          if (scenario == 0 && n == 4)
            check(
                plan.get(id(0)).equals(plan.get(id(1))) && plan.get(id(2)).equals(plan.get(id(3))),
                "unnecessary party split");
          trials++;
        }
      }
    }
    System.out.println(trials + " allocation checks passed");
  }
}
