package cn.mengxin.arcade;

import static cn.mengxin.arcade.Menu.item;

import java.util.*;
import org.bukkit.*;
import org.bukkit.boss.BarColor;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

final class Tag extends Room {
  private final Set<Player> bombs = new LinkedHashSet<>();
  private final Map<Player, Integer> nextTransfer = new HashMap<>(), bounce = new HashMap<>();
  private int timer, round, duration;

  Tag(Arcade a) {
    super(
        a,
        "tag",
        "§c§lTNT 传炸弹",
        Material.TNT,
        2,
        12,
        512,
        "击打传递，爆炸前逃离",
        "头顶炸弹的追击者跑得更快。",
        "左键击中其他人传递 TNT，短暂防回传。",
        "黄色边框的绿色跳板可翻越木桥。",
        "每轮爆炸淘汰携带者，最后一人获胜。");
  }

  String scene() {
    return "藤桥花园";
  }

  Location spawn(int i) {
    return pos(0, 60.1, 0);
  }

  void start() {
    round = 0;
    next();
  }

  void mark(Player p, boolean tagged) {
    p.getInventory().clear();
    p.setGlowing(tagged);
    p.setWalkSpeed(tagged ? .285f : .224f);
    if (tagged) {
      bombs.add(p);
      p.getInventory().setHelmet(item(Material.TNT, "§c计时炸弹"));
      for (int i = 0; i < 9; i++) p.getInventory().setItem(i, item(Material.TNT, "§c左键击中玩家传出炸弹"));
      p.sendTitle("§c你拿到 TNT 了！", "§e左键击打其他玩家传出去", 0, 24, 5);
      p.playSound(p.getLocation(), Sound.ENTITY_TNT_PRIMED, 1, 1.5f);
    } else {
      bombs.remove(p);
      p.sendTitle("§a快跑！", "§f远离发光的追击者", 0, 20, 5);
    }
  }

  void next() {
    round++;
    bombs.clear();
    nextTransfer.clear();
    duration = timer = Math.max(6, limit("tag", 35) - (round - 1) * 3) * 20;
    var players = new ArrayList<>(alive);
    Collections.shuffle(players, rng);
    int n = players.size();
    for (int i = 0; i < n; i++) {
      var p = players.get(i);
      double t = 2 * Math.PI * i / n + Math.PI / 4;
      int r = n <= 3 ? 4 : 11;
      warp(p, pos((int) Math.round(r * Math.cos(t)), 60.1, (int) Math.round(r * Math.sin(t))));
      mark(p, i < Math.max(1, n / 4));
    }
    say("§e第 " + round + " 轮  §c" + bombs.size() + " 枚炸弹 §f· " + duration / 20 + " 秒");
  }

  void hit(Player attacker, Player target, EntityDamageByEntityEvent e) {
    if (!bombs.contains(attacker)
        || bombs.contains(target)
        || nextTransfer.getOrDefault(attacker, 0) > elapsed) return;
    mark(attacker, false);
    mark(target, true);
    nextTransfer.put(target, elapsed + 16);
    say("§e" + attacker.getName() + " §7将 TNT 传给 §c" + target.getName());
    var v = attacker.getLocation().subtract(target.getLocation()).toVector().setY(0);
    if (v.lengthSquared() > .01) attacker.setVelocity(v.normalize().multiply(.48).setY(.22));
    sound(Sound.BLOCK_NOTE_BLOCK_BASS, 1.3f);
  }

  void update() {
    if (timer < 0) {
      if (++timer == 0) next();
      return;
    }
    --timer;
    for (Player p : alive) {
      var loc = p.getLocation();
      if (loc.getY() < 55) {
        warp(p, spawn(0));
        continue;
      }
      if (loc.clone().subtract(0, .15, 0).getBlock().getType() == Material.SLIME_BLOCK
          && bounce.getOrDefault(p, 0) <= elapsed) {
        p.setVelocity(loc.getDirection().multiply(.8).setY(.91));
        bounce.put(p, elapsed + 25);
        p.playSound(loc, Sound.BLOCK_SLIME_BLOCK_FALL, 1, 1);
      }
    }
    if (timer % 5 == 0) {
      meter(
          "§cTNT  " + clock(timer) + "    §f第 " + round + " 轮",
          timer / (double) duration,
          timer > 100 ? BarColor.YELLOW : BarColor.RED);
      for (Player p : alive) {
        boolean hot = bombs.contains(p);
        var target =
            alive.stream()
                .filter(q -> bombs.contains(q) != hot)
                .min(
                    Comparator.comparingDouble(
                        q -> q.getLocation().distanceSquared(p.getLocation())))
                .orElse(null);
        if (target != null) {
          double dist = target.getLocation().distance(p.getLocation());
          double yaw = target.getLocation().getX() - p.getLocation().getX();
          double dz = target.getLocation().getZ() - p.getLocation().getZ();
          int step =
              Math.floorMod(
                  (int)
                      Math.round(
                          (-Math.toDegrees(Math.atan2(yaw, dz)) - p.getLocation().getYaw()) / 45),
                  8);
          p.sendActionBar(
              (hot ? "§c传给 " : "§a躲开 ")
                  + "§f"
                  + target.getName()
                  + "   §e"
                  + "↑↗→↘↓↙←↖".charAt(step)
                  + " "
                  + (int) dist
                  + " 格");
        }
        if (hot)
          a.world.spawnParticle(
              Particle.SMOKE_NORMAL, p.getLocation().add(0, 2.1, 0), 3, .1, .1, .1, .02);
      }
    }
    if (timer <= 100 && timer % 20 == 0) sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1.8f);
    if (timer == 0) {
      for (Player p : List.copyOf(bombs)) {
        a.world.spawnParticle(Particle.EXPLOSION_HUGE, p.getLocation(), 1);
        eliminate(p, "没能及时传出 TNT");
      }
      bombs.clear();
      sound(Sound.ENTITY_GENERIC_EXPLODE, 1f);
      last();
      if (state == State.PLAYING) {
        timer = -60;
        headline("§6下一轮", "§f3 秒后重新分配 TNT");
      }
    }
  }

  void removed(Player p) {
    bombs.remove(p);
    last();
    if (state == State.PLAYING && bombs.isEmpty() && timer > 0) {
      mark(alive.iterator().next(), true);
      timer = Math.max(timer, 80);
    }
  }

  List<String> details(Player p) {
    return List.of(
        "§f轮次 §e" + round,
        "§f存活 §a" + alive.size(),
        "§f炸弹 §c" + bombs.size(),
        "§f爆炸 §c" + clock(timer),
        !playing(p) ? "" : bombs.contains(p) ? "§c你是追击者" : "§a快跑！");
  }

  void cleanup() {
    bombs.clear();
    bounce.clear();
    nextTransfer.clear();
  }
}
