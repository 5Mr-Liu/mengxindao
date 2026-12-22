package cn.mengxin.yab.click;

import me.jfenn.bingo.api.BingoApi;
import me.jfenn.bingo.api.data.BingoGameStatus;
import me.jfenn.bingo.common.event.InteractionEntityEvents;
import me.jfenn.bingo.impl.InteractionEntityImpl;
import me.jfenn.bingo.impl.PlayerHandle;
import net.minecraft.*;

/** Ray checks are entirely server-side, using the active lobby and its current controls. */
public final class LobbyRay {
  private static final double REACH = 9.5;

  public static boolean active(class_3222 p) {
    if (!"bingo:lobby".equals(p.method_51469().method_27983().method_29177().toString())
        || !p.method_5805()
        || p.method_7325()
        || p.field_7512 != p.field_7498) return false;
    // YAB clears its API while replacing the active game.
    var config = BingoApi.getConfig();
    if (config == null || !config.isLobbyMode()) return false;
    var game = BingoApi.getGame();
    return game != null && game.getStatus() == BingoGameStatus.PREGAME;
  }

  /** Never trust an id from a display stand. Look for the nearest original Interaction. */
  public static boolean click(class_3222 p, class_8150 expected) {
    class_3218 world = p.method_51469();
    class_243 from = p.method_33571();
    class_243 look = p.method_5828(1.0f);
    class_243 end =
        from.method_1031(REACH * look.field_1352, REACH * look.field_1351, REACH * look.field_1350);
    class_3965 wall =
        world.method_17742(
            new class_3959(
                from, end, class_3959.class_3960.field_17559, class_3959.class_242.field_1348, p));
    if (wall.method_17783() == class_239.class_240.field_1332) end = wall.method_17784();

    class_8150 nearest = null;
    double distance = from.method_1025(end);
    for (class_1297 e : world.method_27909()) {
      if (!(e instanceof class_8150 candidate) || !candidate.method_5805()) continue;
      class_238 box = candidate.method_5829();
      if (box.method_49271(from) > distance) continue;
      class_243 point =
          box.method_1006(from)
              ? insideTeamPoint(world, candidate, box, from, end)
              : box.method_992(from, end).orElse(null);
      if (point == null) continue;
      double d = from.method_1025(point);
      if (d < distance) {
        nearest = candidate;
        distance = d;
      }
    }
    if (nearest == null || (expected != null && expected != nearest)) return false;
    if (nearest.method_5752().stream().noneMatch(tag -> tag.startsWith("bingo-"))) return false;
    // Same callback as YAB InteractionEntityMixin. No commands, forced joins or elevated
    // permissions.
    return InteractionEntityEvents.triggerInteract(
        new InteractionEntityImpl(nearest), new PlayerHandle(p, null), p.field_13995);
  }

  // Box.raycast has no entrance face when the eye is already inside. Restrict this
  // exception to the two vertical text displays spawned by YAB's Team menu.
  private static class_243 insideTeamPoint(
      class_3218 world, class_8150 team, class_238 box, class_243 eye, class_243 end) {
    if (box.method_17939() != 2 || box.method_17940() != 4 || box.method_17941() != 2) return null;
    class_243 base = team.method_19538();
    for (class_1297 entity : world.method_27909()) {
      if (!(entity instanceof class_8113.class_8123 label) || !label.method_5805()) continue;
      class_243 pos = label.method_19538();
      double height = pos.field_1351 - base.field_1351;
      if (Math.abs(pos.field_1352 - base.field_1352) > .01
          || Math.abs(pos.field_1350 - base.field_1350) > .01
          || (Math.abs(height - 2.0) > .01 && Math.abs(height - 2.5) > .01)) continue;
      if (label.method_5752().stream()
          .noneMatch(t -> t.startsWith("bingo-") && team.method_5752().contains(t))) continue;

      // Intersect the vertical billboard through the text anchor, clipped by the wall ray.
      double vx = end.field_1352 - eye.field_1352,
          vy = end.field_1351 - eye.field_1351,
          vz = end.field_1350 - eye.field_1350;
      double dx = pos.field_1352 - eye.field_1352, dz = pos.field_1350 - eye.field_1350;
      double horizontal = vx * vx + vz * vz, offset = dx * dx + dz * dz;
      double forward = vx * dx + vz * dz;
      double t;
      if (offset <= .0025) {
        // Standing directly under the sign requires a deliberate vertical look.
        if (Math.abs(vy) < .15 || horizontal > .03 * vy * vy) continue;
        t = (pos.field_1351 + .12 - eye.field_1351) / vy;
      } else {
        // Facing away or walking past the sign must never select this team.
        if (forward <= 0 || forward * forward < .50 * horizontal * offset) continue;
        t = forward / horizontal;
      }
      if (!(t > 0 && t < 1)) continue;
      class_243 point = eye.method_1031(vx * t, vy * t, vz * t);
      double y = point.field_1351 - pos.field_1351;
      if (y >= -.04 && y <= .30 && Math.hypot(dx - vx * t, dz - vz * t) <= .50) return point;
    }
    return null;
  }
}
