package cn.mengxin.arcade;

import static cn.mengxin.arcade.Menu.item;

import java.util.*;
import org.bukkit.*;
import org.bukkit.boss.BarColor;
import org.bukkit.entity.Player;

final class Dance extends Room {
  static final Material[] COLORS = {
    Material.RED_CONCRETE,
    Material.YELLOW_CONCRETE,
    Material.LIME_CONCRETE,
    Material.LIGHT_BLUE_CONCRETE,
    Material.PURPLE_CONCRETE,
    Material.ORANGE_CONCRETE,
    Material.PINK_CONCRETE,
    Material.WHITE_CONCRETE,
    Material.BLACK_CONCRETE
  };
  static final String[] NAMES = {
    "§c红色", "§e黄色", "§a黄绿色", "§b淡蓝色", "§5紫色", "§6橙色", "§d粉色", "§f白色", "§8黑色"
  };
  private final int[] grid = new int[81];
  private static final int[] melody = {0, 4, 7, 12, 9, 7, 4, 2, 0, 7, 11, 14, 12, 9, 7, 4};
  private int round, timer, duration, target;
  private final int rounds;
  private boolean falling;

  Dance(Arcade a) {
    super(
        a,
        "colors",
        "§d§l色块派对",
        Material.MAGENTA_WOOL,
        2,
        12,
        256,
        "跟随节拍，寻找正确颜色",
        "每回合看标题、快捷栏色卡和脚下提示。",
        "音乐结束时只有目标色保留。",
        "节奏逐轮加快，同时失足本轮平局。");
    rounds = limit("colors", 20);
  }

  String scene() {
    return "星港节拍";
  }

  Location spawn(int i) {
    return pos(0, 69.05, 0);
  }

  void start() {
    int i = 0;
    for (Player p : alive) {
      double t = 2 * Math.PI * i++ / alive.size();
      warp(p, pos((int) Math.round(Math.cos(t) * 5), 69.05, (int) Math.round(Math.sin(t) * 5)));
    }
    round = 0;
    next();
  }

  void next() {
    round++;
    falling = false;
    int n = Math.min(9, 4 + round / 3);
    target = rng.nextInt(n);
    duration = timer = Math.max(32, 122 - 5 * round);
    // Each 9x9 section has all current colors, even at the fastest tempo.
    for (int x = 0; x < 3; x++)
      for (int z = 0; z < 3; z++) {
        List<Integer> mix = new ArrayList<>();
        for (int j = 0; j < 9; j++) mix.add(j % n);
        Collections.shuffle(mix, rng);
        for (int j = 0; j < 9; j++) grid[(x * 3 + j % 3) * 9 + z * 3 + j / 3] = mix.get(j);
      }
    paint();
    headline("§l" + NAMES[target], "§f第 " + round + " 轮   §7·   站到相同色块");
    for (var p : alive)
      for (int j = 0; j < 9; j++)
        p.getInventory().setItem(j, item(COLORS[target], NAMES[target] + " §f· 目标色卡"));
  }

  void paint() {
    for (int i = 0; i < 81; i++)
      for (int x = 0; x < 3; x++)
        for (int z = 0; z < 3; z++) {
          var b = a.world.getBlockAt(center + i / 9 * 3 - 13 + x, 68, i % 9 * 3 - 13 + z);
          if (falling && grid[i] == target) continue;
          change(b, falling ? Material.AIR : COLORS[grid[i]]);
        }
  }

  void update() {
    --timer;
    if (!falling) {
      int tempo = Math.max(3, 8 - round / 3);
      if (timer % tempo == 0) {
        int note = melody[elapsed / tempo % melody.length];
        sound(Sound.BLOCK_NOTE_BLOCK_PLING, (float) Math.pow(2, (note - 8) / 12.0));
        if (timer % (tempo * 2) == 0) sound(Sound.BLOCK_NOTE_BLOCK_BASEDRUM, .85f);
      }
      if (timer % 3 == 0) {
        meter(
            "§f目标  " + NAMES[target] + "  §f·  " + ((timer + 1) / 2) / 10.0 + " 秒",
            timer / (double) duration,
            timer < 30 ? BarColor.RED : BarColor.PURPLE);
        for (Player p : alive) {
          var b = p.getLocation();
          boolean ok =
              a.world.getBlockAt(b.getBlockX(), 68, b.getBlockZ()).getType() == COLORS[target];
          p.sendActionBar(ok ? "§a✔ 颜色正确   §f保持位置" : "§e移动到  " + NAMES[target]);
        }
      }
      if (timer <= 0) {
        falling = true;
        timer = 34;
        paint();
        sound(Sound.BLOCK_GLASS_BREAK, .8f);
        meter("§d地板消失！", 0, BarColor.PURPLE);
      }
    }
    // Resolve simultaneous falls as a batch, independent of join order.
    if (falling && timer <= 12) {
      for (Player p : List.copyOf(alive)) if (p.getLocation().getY() < 68.7) eliminate(p, "错过了色块");
      last();
      if (state != State.PLAYING) return;
      if (timer <= 0) {
        if (round >= rounds) finish(Set.copyOf(alive), "共同完成全部轮次");
        else next();
      }
    }
    if (!falling) {
      for (Player p : List.copyOf(alive)) if (p.getLocation().getY() < 67) eliminate(p, "离开了舞池");
      last();
    }
  }

  void removed(Player p) {
    last();
  }

  List<String> details(Player p) {
    return List.of(
        "§f轮次 §d" + round + " / " + rounds,
        "§f目标 " + NAMES[target],
        "§f存活 §a" + alive.size(),
        "§f节拍 §e" + (falling ? "停顿" : duration / 20.0 + " 秒"));
  }
}
