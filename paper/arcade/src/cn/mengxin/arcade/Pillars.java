package cn.mengxin.arcade;

import static cn.mengxin.arcade.Menu.item;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.entity.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.util.Vector;

final class Pillars extends Room {
  private final Map<Player, Integer> lastHit = new HashMap<>();
  private final Map<Player, Player> attackers = new HashMap<>();
  private final Map<Player, Integer> special = new HashMap<>();
  private final Set<Block> built = new HashSet<>();
  private static final Material[] BLOCKS = {
    Material.BRICKS,
    Material.END_STONE,
    Material.OAK_PLANKS,
    Material.GLASS,
    Material.COBBLESTONE,
    Material.SLIME_BLOCK,
    Material.WHITE_WOOL,
    Material.MELON,
    Material.ICE,
    Material.BOOKSHELF,
    Material.OBSIDIAN,
    Material.QUARTZ_BLOCK,
    Material.PRISMARINE,
    Material.HAY_BLOCK,
    Material.SPONGE,
    Material.SANDSTONE,
    Material.NETHERRACK,
    Material.SOUL_SAND
  };
  private final int duration;
  private int radius;

  Pillars(Arcade a) {
    super(
        a,
        "pillars",
        "§6§l幸运之柱",
        Material.GOLD_BLOCK,
        2,
        8,
        0,
        "在云端接住随机补给，活到最后",
        "每 5 秒获得道具，每 30 秒全场事件。",
        "搭桥突袭，挖掉玩家放置的方块。",
        "右键使用风弹、跳跃羽毛和急救包。",
        "后半场边界收紧，坠落或生命耗尽出局。");
    duration = limit(id, 240) * 20;
  }

  String scene() {
    return "太极灯会";
  }

  Location spawn(int i) {
    double t = i * Math.PI / 4;
    return pos((int) Math.round(13 * Math.cos(t)), 80.05, (int) Math.round(13 * Math.sin(t)));
  }

  void start() {
    radius = 26;
    int i = 0, offset = rng.nextInt(8);
    for (Player p : alive) {
      warp(p, spawn((offset + (int) Math.round(8.0 * i++ / alive.size())) % 8));
      p.setGameMode(GameMode.SURVIVAL);
      p.getInventory()
          .addItem(
              new ItemStack(Material.WHITE_WOOL, 8),
              new ItemStack(Material.WOODEN_SWORD),
              new ItemStack(Material.IRON_PICKAXE));
      supply(p);
    }
    headline("§6幸运之柱", "§f每 5 秒随机补给   §e注意脚下");
  }

  void give(Player p, ItemStack... items) {
    for (ItemStack it : items) {
      PlayerInventory inv = p.getInventory();
      if (inv.firstEmpty() < 0) {
        int slot = 9 + rng.nextInt(27);
        inv.setItem(slot, null);
        p.sendMessage("§7背包已满，替换了一格储备物资。");
      }
      inv.addItem(it);
    }
  }

  void supply(Player p) {
    switch (rng.nextInt(15)) {
      case 0 -> give(p, new ItemStack(Material.BOW), new ItemStack(Material.ARROW, 5));
      case 1, 2 -> give(p, item(Material.FIRE_CHARGE, "§6冲击弹", "§7右键向准星方向发射，击退附近目标"));
      case 3 -> give(p, item(Material.FEATHER, "§b凌空一跃", "§7朝视线方向冲刺，可在空中自救"));
      case 4 -> give(p, item(Material.GLISTERING_MELON_SLICE, "§a急救包", "§7恢复 3 颗心"));
      case 5 ->
          give(p, new ItemStack(rng.nextBoolean() ? Material.STONE_SWORD : Material.IRON_SWORD));
      case 6 -> give(p, new ItemStack(Material.SNOWBALL, 6));
      case 7 ->
          p.getInventory()
              .setChestplate(
                  new ItemStack(
                      rng.nextBoolean()
                          ? Material.IRON_CHESTPLATE
                          : Material.CHAINMAIL_CHESTPLATE));
      case 8 ->
          give(p, new ItemStack(Material.DIAMOND_PICKAXE), new ItemStack(Material.DIAMOND_AXE));
      default -> give(p, new ItemStack(BLOCKS[rng.nextInt(BLOCKS.length)], 4 + rng.nextInt(9)));
    }
    p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, .6f, 1.45f);
  }

  boolean inventory(Player p, InventoryClickEvent e) {
    return playing(p) && e.getView().getType() == InventoryType.CRAFTING && e.getRawSlot() >= 5;
  }

  boolean place(Player p, BlockPlaceEvent e) {
    Block b = e.getBlock();
    if (b.getY() < 55
        || b.getY() > 92
        || Math.hypot(b.getX(), b.getZ()) > radius
        || !e.getBlockReplacedState().getType().isAir()
        || !Arrays.asList(BLOCKS).contains(b.getType())) return false;
    pin(b);
    changed.putIfAbsent(b, e.getBlockReplacedState().getBlockData());
    built.add(b);
    return true;
  }

  boolean breakable(Player p, Block b) {
    return built.remove(b);
  }

  boolean interact(Player p, PlayerInteractEvent e, boolean right) {
    if (!right) return true;
    ItemStack it = e.getItem();
    if (it == null) return false;
    Material type = it.getType();
    if (type == Material.BOW || type == Material.SNOWBALL || type.isBlock()) return true;
    if (special.getOrDefault(p, -100) > elapsed - 12) return false;
    switch (type) {
      case FEATHER -> p.setVelocity(p.getLocation().getDirection().multiply(1.15).setY(.86));
      case GLISTERING_MELON_SLICE -> p.setHealth(Math.min(p.getMaxHealth(), p.getHealth() + 6));
      case FIRE_CHARGE -> {
        var loc = p.getEyeLocation();
        var dir = loc.getDirection();
        var ray =
            a.world.rayTrace(
                loc,
                dir,
                40,
                FluidCollisionMode.NEVER,
                true,
                .55,
                en -> en != p && en instanceof Player q && playing(q));
        double length = ray == null ? 40 : loc.toVector().distance(ray.getHitPosition());
        for (double t = 0; t < length; t += .4)
          a.world.spawnParticle(
              Particle.FLAME, loc.clone().add(dir.clone().multiply(t)), 2, .05, .05, .05, 0);
        Location at = loc.clone().add(dir.multiply(length));
        a.world.spawnParticle(Particle.EXPLOSION_LARGE, at, 1);
        a.world.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, .75f, 1.25f);
        for (Player q : alive)
          if (q.getLocation().distance(at) < 4.5) {
            Vector v = q.getLocation().subtract(at).toVector().setY(0);
            if (v.lengthSquared() > .01) v.normalize();
            q.setVelocity(v.multiply(1.05).setY(.64));
            if (q != p) attackers.put(q, p);
          }
        for (Block b : List.copyOf(built))
          if (b.getLocation().distanceSquared(at) < 5 && b.getType() != Material.OBSIDIAN) {
            built.remove(b);
            b.setType(Material.AIR, false);
          }
      }
      default -> {
        return false;
      }
    }
    special.put(p, elapsed);
    it.setAmount(it.getAmount() - 1);
    p.getInventory().setItemInMainHand(it);
    return false;
  }

  boolean shoot(Player p, EntityShootBowEvent e) {
    entities.add(e.getProjectile());
    return true;
  }

  void hit(Player attacker, Player p, EntityDamageByEntityEvent e) {
    if (elapsed < 80 || lastHit.getOrDefault(p, -20) > elapsed - 8) return;
    lastHit.put(p, elapsed);
    attackers.put(p, attacker);
    double damage =
        e.getDamager() instanceof Snowball
            ? 0
            : e.getDamager() instanceof Arrow
                ? 5
                : switch (attacker.getInventory().getItemInMainHand().getType()) {
                  case IRON_SWORD, DIAMOND_AXE -> 6;
                  case STONE_SWORD -> 5;
                  case WOODEN_SWORD -> 4;
                  default -> 1;
                };
    if (p.getInventory().getChestplate() != null) damage *= .75;
    Vector dir = p.getLocation().subtract(attacker.getLocation()).toVector().setY(0);
    if (dir.lengthSquared() > .001) dir.normalize();
    p.setVelocity(dir.multiply(.56).setY(.36));
    hurt(p, damage);
  }

  void hurt(Player p, double n) {
    if (p.getHealth() <= n) {
      out(p, "生命耗尽");
      return;
    }
    p.setHealth(p.getHealth() - n);
    p.playEffect(EntityEffect.HURT);
  }

  void out(Player p, String reason) {
    Player killer = attackers.remove(p);
    if (killer != null) stats.addKill(killer.getUniqueId(), killer.getName());
    eliminate(p, reason);
    last();
  }

  void update() {
    radius = (int) Math.max(3, 26 - 46 * Math.max(0, elapsed / (double) duration - .5));
    if (elapsed % 100 == 0) alive.forEach(this::supply);
    if (elapsed % 600 == 0) {
      switch (rng.nextInt(3)) {
        case 0 -> {
          headline("§6补给暴雨", "§f额外获得三份道具");
          for (Player p : alive) for (int i = 0; i < 3; i++) supply(p);
        }
        case 1 -> {
          headline("§b逆风飞行", "§f每人一根救援羽毛");
          for (Player p : alive) give(p, item(Material.FEATHER, "§b凌空一跃"));
        }
        default -> {
          headline("§c火力全开", "§f每人一把弓和八支箭");
          for (Player p : alive)
            give(p, new ItemStack(Material.BOW), new ItemStack(Material.ARROW, 8));
        }
      }
    }
    if (elapsed % 10 == 0) {
      meter(
          "§6补给 "
              + (5 - elapsed % 100 / 20)
              + " 秒   §f·   边界 "
              + radius
              + " 格   §e"
              + clock(duration - elapsed),
          1 - elapsed % 100 / 100.,
          BarColor.YELLOW);
      if (radius < 26)
        for (int i = 0; i < 64; i++) {
          double t = i * Math.PI / 32;
          a.world.spawnParticle(
              Particle.FLAME,
              .5 + Math.cos(t) * radius,
              80,
              .5 + Math.sin(t) * radius,
              2,
              .04,
              .5,
              .04,
              0);
        }
    }
    for (Player p : List.copyOf(alive)) {
      if (p.getLocation().getY() < 53) out(p, "坠入云海");
      else if (elapsed % 20 == 0
          && Math.hypot(p.getLocation().getX() - .5, p.getLocation().getZ() - .5) > radius) {
        p.sendTitle("", "§c越界！向中央移动", 0, 20, 1);
        hurt(p, 4);
      }
      if (state != State.PLAYING) return;
    }
    if (elapsed >= duration) {
      double best = alive.stream().mapToDouble(Player::getHealth).max().orElse(0);
      Set<Player> win = new HashSet<>();
      for (var p : alive) if (p.getHealth() == best) win.add(p);
      finish(win, win.size() == 1 ? win.iterator().next().getName() + " 生命领先" : "并列生存");
    }
  }

  List<String> details(Player p) {
    return List.of(
        "§f存活 §a" + alive.size(),
        "§f补给 §e" + (5 - elapsed % 100 / 20) + " 秒",
        "§f边界 §6" + radius + " 格",
        "§f时间 §b" + clock(duration - elapsed));
  }

  void removed(Player p) {
    last();
  }

  void cleanup() {
    built.clear();
    lastHit.clear();
    attackers.clear();
    special.clear();
  }
}
