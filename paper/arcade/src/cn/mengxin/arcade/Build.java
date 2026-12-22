package cn.mengxin.arcade;

import static cn.mengxin.arcade.Menu.item;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.entity.Player;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;

final class Build extends Room {
  private enum Phase {
    THEME,
    DESIGN,
    EXHIBIT
  }

  private Phase phase;
  private final List<String> themes = new ArrayList<>();
  private final Map<Player, Integer> ballots = new HashMap<>(), ratings = new HashMap<>();
  private final Map<Player, Double> scores = new HashMap<>();
  private final Map<Player, Integer> plots = new LinkedHashMap<>();
  private final List<Player> order = new ArrayList<>();
  private final Map<Player, Integer> blocks = new HashMap<>();
  private final Set<Player> night = new HashSet<>();
  private final Map<Player, Long> edits = new HashMap<>();
  private int remaining, length, shown;
  private String theme;
  private Player artist;
  private static final Material[] GRADES = {
    Material.RED_CONCRETE,
    Material.ORANGE_CONCRETE,
    Material.YELLOW_CONCRETE,
    Material.LIME_CONCRETE,
    Material.DIAMOND_BLOCK
  };
  private static final String[] LABELS = {"§c初具雏形", "§6有些想法", "§e不错", "§a很棒", "§b惊艳"};
  private static final Material[] FLOORS = {
    Material.GRASS_BLOCK,
    Material.SANDSTONE,
    Material.QUARTZ_BLOCK,
    Material.OAK_PLANKS,
    Material.STONE_BRICKS,
    Material.SNOW_BLOCK,
    Material.LIGHT_BLUE_CONCRETE,
    Material.BLACK_CONCRETE,
    Material.MOSS_BLOCK
  };
  private static final String[] NAMES = {"草坪", "沙岩", "石英", "橡木", "石砖", "雪地", "水蓝", "黑幕", "苔藓"};

  Build(Arcade a) {
    super(
        a,
        "build",
        "§a§l建筑大师",
        Material.BRICKS,
        2,
        8,
        1280,
        "主题创作与匿名巡展",
        "先投票选题，再进入独立 31 × 31 庭院。",
        "创造模式选材，/arcade 可一键更换地面。",
        "逐一参观并按 1–5 星评分，不可给自己投票。",
        "按有效票平均分排名，空地不计分。");
  }

  String scene() {
    return "青瓦画苑";
  }

  Location spawn(int i) {
    return pos(i * 256, 80.2, 0);
  }

  Location view(Player p) {
    Location l = spawn(plots.get(p)).add(0, 9, 19);
    l.setYaw(180);
    l.setPitch(24);
    return l;
  }

  void start() {
    phase = Phase.THEME;
    themes.clear();
    themes.addAll(new LinkedHashSet<>(a.getConfig().getStringList("themes")));
    if (themes.size() < 5) themes.addAll(List.of("城堡", "灯塔", "雪人", "月球", "火车"));
    Collections.shuffle(themes, rng);
    length = remaining = limit("theme", 15) * 20;
    int i = 0;
    for (Player p : alive) {
      plots.put(p, i++);
      blocks.put(p, 0);
      p.getInventory().setItem(4, item(Material.BOOK, "§a右键再次投票"));
      p.getInventory().setHeldItemSlot(4);
      themes(p);
    }
  }

  private static Material motif(String subject) {
    return switch (subject) {
      case "灯塔" -> Material.SEA_LANTERN;
      case "树屋", "天空花园" -> Material.OAK_SAPLING;
      case "鲸鱼", "深海水母" -> Material.HEART_OF_THE_SEA;
      case "蘑菇小屋" -> Material.RED_MUSHROOM;
      case "飞船", "太空站" -> Material.FIREWORK_ROCKET;
      case "大熊猫" -> Material.BAMBOO;
      case "甜品店", "甜甜圈" -> Material.COOKIE;
      case "摩天轮" -> Material.POWERED_RAIL;
      case "月球基地" -> Material.END_STONE;
      case "雪人" -> Material.SNOWBALL;
      case "沙漠绿洲" -> Material.SAND;
      case "热气球" -> Material.RED_WOOL;
      case "图书馆" -> Material.BOOKSHELF;
      case "机器人" -> Material.IRON_BLOCK;
      case "双层巴士", "森林车站" -> Material.MINECART;
      case "飞龙" -> Material.DRAGON_EGG;
      case "南瓜马车" -> Material.PUMPKIN;
      case "风车" -> Material.WHEAT;
      case "时光机" -> Material.CLOCK;
      case "城市天际线" -> Material.BLACK_STAINED_GLASS;
      case "古桥" -> Material.STONE_BRICK_STAIRS;
      case "章鱼" -> Material.INK_SAC;
      case "海盗船", "龙舟" -> Material.OAK_BOAT;
      case "火山" -> Material.MAGMA_BLOCK;
      case "超级英雄" -> Material.DIAMOND_CHESTPLATE;
      case "樱花祭" -> Material.PINK_TULIP;
      case "露营" -> Material.CAMPFIRE;
      case "蜜蜂" -> Material.HONEYCOMB;
      case "海底世界" -> Material.TUBE_CORAL_BLOCK;
      case "生日蛋糕" -> Material.CAKE;
      case "钢琴" -> Material.NOTE_BLOCK;
      case "缆车" -> Material.CHAIN;
      case "冰雪城堡" -> Material.BLUE_ICE;
      case "仙人掌" -> Material.CACTUS;
      default -> Material.PAINTING;
    };
  }

  private void themes(Player p) {
    Menu m = new Menu(27, "§8建筑大师  §3◆  §8选择本局主题");
    for (int i = 0; i < 5; i++) {
      int index = i;
      int n = Collections.frequency(ballots.values(), index);
      m.put(
          11 + i,
          item(
              Objects.equals(ballots.get(p), index) ? Material.EMERALD_BLOCK : motif(themes.get(i)),
              "§f" + themes.get(i),
              "§7当前 §e" + n + " 票",
              "§b点击投票，截止前可改选"),
          () -> {
            if (phase != Phase.THEME || !playing(p)) return;
            ballots.put(p, index);
            p.sendMessage("§a已选择主题  §f" + themes.get(index));
          });
    }
    m.show(p);
  }

  private void design() {
    int high = -1;
    List<Integer> best = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      int count = Collections.frequency(ballots.values(), i);
      if (count > high) {
        best.clear();
        high = count;
      }
      if (count == high) best.add(i);
    }
    theme = themes.get(best.get(rng.nextInt(best.size())));
    phase = Phase.DESIGN;
    length = remaining = limit("build", 300) * 20;
    for (Player p : alive) {
      Snapshot.clear(p);
      p.setGameMode(GameMode.CREATIVE);
      warp(p, view(p));
      p.setFlying(true);
      p.getInventory()
          .addItem(
              new ItemStack(Material.SMOOTH_QUARTZ),
              new ItemStack(Material.OAK_PLANKS),
              new ItemStack(Material.WHITE_WOOL),
              new ItemStack(Material.GLASS),
              new ItemStack(Material.SEA_LANTERN));
      p.getInventory().setHeldItemSlot(0);
      p.sendMessage("§e深色边框以内为创作区，高 26 格。§b/arcade §f更换地面或调整时间。");
    }
    headline("§a" + theme, "§f开始创作    §7·    /arcade 更换地面");
    sound(Sound.BLOCK_NOTE_BLOCK_CHIME, 1.3f);
  }

  boolean special(Player p) {
    if (!playing(p)) return false;
    if (phase == Phase.THEME) {
      themes(p);
      return true;
    }
    if (phase == Phase.EXHIBIT) {
      voteMenu(p);
      return true;
    }
    Menu m = new Menu(45, "§8创作工具  §3◆  §8" + theme);
    for (int i = 0; i < FLOORS.length; i++) {
      int j = i;
      m.put(
          9 + i,
          item(FLOORS[i], "§a地面 · " + NAMES[i], "§7只更换地板，保留建筑"),
          () -> {
            if (phase != Phase.DESIGN || !playing(p) || edits.getOrDefault(p, 0L) > a.ticks) return;
            edits.put(p, a.ticks + 40);
            int ox = center + 256 * plots.get(p);
            for (int x = -15; x <= 15; x++)
              for (int z = -15; z <= 15; z++) change(a.world.getBlockAt(ox + x, 79, z), FLOORS[j]);
            p.playSound(p.getLocation(), Sound.BLOCK_GRASS_PLACE, 1, 1);
          });
    }
    m.put(
        21,
        item(Material.SUNFLOWER, "§e日景"),
        () -> {
          if (playing(p) && phase == Phase.DESIGN) {
            night.remove(p);
            p.setPlayerTime(4000, false);
          }
        });
    m.put(
        23,
        item(Material.CLOCK, "§b夜景"),
        () -> {
          if (playing(p) && phase == Phase.DESIGN) {
            night.add(p);
            p.setPlayerTime(18000, false);
          }
        });
    m.put(
        31,
        item(Material.ENDER_PEARL, "§b回到观景点"),
        () -> {
          if (playing(p) && phase == Phase.DESIGN) warp(p, view(p));
        });
    m.put(40, item(Material.RED_BED, "§c退出比赛"), () -> leave(p));
    m.show(p);
    return true;
  }

  // Only inert, ordinary decoration blocks can enter the isolated creative plots.
  static boolean safe(Material mat) {
    if (!mat.isBlock() || !mat.isItem() || mat.hasGravity() || mat.isAir()) return false;
    String n = mat.name();
    if (n.matches(
        ".*(COMMAND|REDSTONE|TNT|PISTON|SCULK|SHULKER|PORTAL|STRUCTURE|BARRIER|JIGSAW|^LIGHT$|FIRE$|CHORUS|BAMBOO$|CACTUS|DRIPSTONE|^ICE$|CORAL|EGG$|SPONGE|FROGSPAWN|SCAFFOLDING|POWDER_SNOW|MUSHROOM$|SAPLING|TRIPWIRE|DETECTOR|RAIL|ANCHOR|GRAVEL|DRAGON|SLIME|HONEY|SPAWNER|HEAD|SKULL|BANNER|BED$|TORCHFLOWER|AMETHYST_CLUSTER|VINES|DECORATED_POT|TALL_|BEACON|CONDUIT).*"))
      return false;
    if (n.endsWith("_STAIRS") || n.endsWith("_SLAB") || n.endsWith("_FENCE") || n.endsWith("_WALL"))
      return true;
    return !mat.isInteractable()
        && (mat.isSolid()
            || n.endsWith("_CARPET")
            || n.contains("TORCH")
            || n.contains("LANTERN")
            || n.endsWith("_TULIP")
            || n.equals("POPPY")
            || n.equals("DANDELION")
            || n.equals("END_ROD"));
  }

  private boolean inside(Player p, Block b) {
    return phase == Phase.DESIGN
        && b.getWorld() == a.world
        && Math.abs(b.getX() - center - 256 * plots.get(p)) <= 15
        && Math.abs(b.getZ()) <= 15
        && b.getY() >= 80
        && b.getY() <= 105;
  }

  boolean inventory(Player p, InventoryClickEvent e) {
    if (!playing(p) || phase != Phase.DESIGN) return false;
    if (e instanceof InventoryCreativeEvent ce) {
      ItemStack it = ce.getCursor();
      if (it == null || it.getType().isAir()) return true;
      if (!safe(it.getType()) || it.hasItemMeta()) return false;
      ce.setCursor(new ItemStack(it.getType(), Math.min(it.getAmount(), it.getMaxStackSize())));
      return true;
    }
    return e.getView().getType() == InventoryType.CRAFTING && e.getRawSlot() >= 9;
  }

  boolean interact(Player p, PlayerInteractEvent e, boolean right) {
    if (phase != Phase.DESIGN) return false;
    if (!right) return true;
    return e.getItem() != null && safe(e.getItem().getType()) && !e.getItem().hasItemMeta();
  }

  boolean place(Player p, BlockPlaceEvent e) {
    Block b = e.getBlock();
    if (!inside(p, b)
        || !safe(b.getType())
        || e instanceof BlockMultiPlaceEvent
        || !e.getBlockReplacedState().getType().isAir()) return false;
    pin(b);
    changed.putIfAbsent(b, e.getBlockReplacedState().getBlockData());
    blocks.merge(p, 1, Integer::sum);
    return true;
  }

  boolean breakable(Player p, Block b) {
    if (!inside(p, b) || !changed.containsKey(b)) return false;
    blocks.merge(p, -1, Integer::sum);
    return true;
  }

  private void exhibit() {
    phase = Phase.EXHIBIT;
    shown = 0;
    order.addAll(alive);
    Collections.shuffle(order, rng);
    for (Player p : alive) {
      Snapshot.clear(p);
      p.setAllowFlight(true);
      p.setFlying(true);
      for (Player q : alive) if (q != p) p.hidePlayer(a, q);
    }
    show();
  }

  private void show() {
    while (!order.isEmpty() && !alive.contains(order.get(0))) order.remove(0);
    if (order.isEmpty()) {
      podium();
      return;
    }
    artist = order.remove(0);
    shown++;
    ratings.clear();
    length = remaining = limit("judging", 14) * 20;
    for (Player p : alive) {
      p.closeInventory();
      warp(p, view(artist));
      p.getInventory().clear();
      p.setPlayerTime(night.contains(artist) ? 18000 : 4000, false);
      if (p != artist) for (int j = 0; j < 5; j++) p.getInventory().setItem(j + 2, grade(j));
      p.getInventory().setHeldItemSlot(4);
      p.sendTitle(
          "§e作品 " + shown + " §7· §f" + theme,
          p == artist ? "§a你的作品  §7·  暂停投票" : "§f右键色块评分  §7·  1 至 5 星",
          4,
          34,
          5);
    }
  }

  private ItemStack grade(int i) {
    return item(GRADES[i], LABELS[i] + "  §e" + "★".repeat(i + 1), "§7右键投票，截止前可改选");
  }

  private void voteMenu(Player p) {
    Menu m = new Menu(27, "§8匿名巡展  §3◆  §8作品 " + shown);
    if (p == artist) m.put(13, item(Material.NETHER_STAR, "§a你的作品", "§7不能给自己投票"), null);
    else
      for (int j = 0; j < 5; j++) {
        int n = j;
        m.put(11 + j, grade(j), () -> vote(p, n));
      }
    m.put(22, item(Material.RED_BED, "§c离开比赛"), () -> leave(p));
    m.show(p);
  }

  private void vote(Player p, int n) {
    if (phase != Phase.EXHIBIT || !playing(p) || p == artist || n < 0 || n > 4) return;
    ratings.put(p, n + 1);
    p.sendActionBar("§a评分已记录  §e" + "★".repeat(n + 1));
    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, .6f, 1 + n * .2f);
  }

  void tool(Player p, int slot) {
    if (phase == Phase.THEME) themes(p);
    else if (phase == Phase.EXHIBIT) vote(p, slot - 2);
  }

  private void podium() {
    for (Player p : alive) reveal(p);
    var ranking =
        alive.stream()
            .filter(q -> scores.getOrDefault(q, 0.) > 0)
            .sorted(Comparator.comparingDouble(q -> -scores.get(q)))
            .toList();
    if (ranking.isEmpty()) {
      finish(Set.of(), "本场没有获得有效评分的作品");
      return;
    }
    var best = ranking.get(0);
    for (Player p : alive) warp(p, view(best));
    var leaders = new LinkedHashSet<Player>();
    int i = 0;
    for (Player q : ranking) {
      if (scores.get(q).equals(scores.get(best))) leaders.add(q);
      say("§e#" + (++i) + " §f" + q.getName() + "   §6★ %.2f".formatted(scores.get(q)));
    }
    finish(leaders, leaders.size() == 1 ? best.getName() + " 获得最佳作品" : "并列最佳作品");
  }

  void update() {
    remaining--;
    if (remaining % 10 == 0) {
      String label =
          switch (phase) {
            case THEME -> "§e投票选题";
            case DESIGN -> "§a主题  " + theme;
            case EXHIBIT -> "§b巡展  " + shown + " / " + (shown + order.size());
          };
      meter(
          label + "  §f·  " + clock(remaining),
          remaining / (double) length,
          phase == Phase.DESIGN ? BarColor.GREEN : BarColor.BLUE);
      for (Player p : alive)
        if (phase != Phase.THEME) {
          Player owner = phase == Phase.DESIGN ? p : artist;
          var loc = p.getLocation();
          if (Math.abs(loc.getX() - center - 256 * plots.get(owner)) > 28
              || Math.abs(loc.getZ()) > 28
              || loc.getY() < 78
              || loc.getY() > 114) warp(p, view(owner));
        }
    }
    if (remaining <= 100 && remaining % 20 == 0) sound(Sound.BLOCK_NOTE_BLOCK_HAT, 1.55f);
    if (remaining <= 0)
      switch (phase) {
        case THEME -> design();
        case DESIGN -> exhibit();
        case EXHIBIT -> {
          if (alive.contains(artist) && blocks.get(artist) > 0)
            scores.put(
                artist, ratings.values().stream().mapToInt(Integer::intValue).average().orElse(0));
          show();
        }
      }
  }

  List<String> details(Player p) {
    return switch (phase) {
      case THEME -> {
        var info = new ArrayList<String>();
        info.add("§f选题中  §e" + clock(remaining));
        for (int i = 0; i < 5; i++)
          info.add(
              (Objects.equals(ballots.get(p), i) ? "§a✔ " : "§7")
                  + (i + 1)
                  + " "
                  + themes.get(i)
                  + "  §e"
                  + Collections.frequency(ballots.values(), i));
        info.add("§7右键书本可改选");
        yield info;
      }
      case DESIGN ->
          List.of(
              "§f主题 §a" + theme,
              "§f时间 §e" + clock(remaining),
              "§f方块 §b" + blocks.get(p),
              "§7地面与光照 /arcade");
      case EXHIBIT ->
          List.of(
              "§f主题 §a" + theme,
              "§f作品 §e" + shown,
              "§f时间 §e" + clock(remaining),
              p == artist ? "§a你的作品" : "§f评分 §6" + "★".repeat(ratings.getOrDefault(p, 0)));
    };
  }

  private void reveal(Player p) {
    p.resetPlayerTime();
    for (Player q : members)
      if (q != p) {
        p.showPlayer(a, q);
        q.showPlayer(a, p);
      }
  }

  void departed(Player p) {
    reveal(p);
    ballots.remove(p);
    ratings.remove(p);
  }

  void removed(Player p) {
    if (alive.size() < 2) {
      for (Player q : alive) reveal(q);
      finish(Set.of(), "人数不足，结束创作");
    } else if (artist == p) show();
  }

  void cleanup() {
    plots.clear();
    night.clear();
    blocks.clear();
    ballots.clear();
    ratings.clear();
    scores.clear();
    order.clear();
    edits.clear();
    artist = null;
  }
}
