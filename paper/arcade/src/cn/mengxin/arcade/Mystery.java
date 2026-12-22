package cn.mengxin.arcade;

import static cn.mengxin.arcade.Menu.item;

import java.util.*;
import org.bukkit.*;
import org.bukkit.boss.BarColor;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.scoreboard.Team;

final class Mystery extends Room {
  private final int duration;
  private Player killer, detective;
  private String original;
  private int nextKnife, nextSword, reload;
  private final Map<Player, Integer> gold = new HashMap<>();
  private final List<Item> coins = new ArrayList<>();
  private Item dropped;
  private boolean mall;
  private final Set<Player> mallVotes = new HashSet<>();

  Mystery(Arcade a) {
    super(
        a,
        "mystery",
        "§5§l密室杀手",
        Material.IRON_SWORD,
        3,
        12,
        768,
        "在校园与商场中查找隐藏的杀手",
        "平民收集 10 枚金锭可换一发弓箭。",
        "侦探可反复射击，误杀会同时淘汰。",
        "侦探出局会掉落弓，平民靠近即可继任。",
        "杀手左键近战，右键投刀，限时清场。");
    duration = limit(id, 240) * 20;
  }

  String scene() {
    return mall ? "星光商场" : "暮色学院";
  }

  List<Location> points() {
    return mall ? a.scenes.mall : a.scenes.academy;
  }

  Location spawn(int i) {
    return points().get(i % points().size()).clone();
  }

  void option(Menu m, Player p) {
    m.put(
        30,
        item(Material.BRICKS, "§6暮色学院", "§7点击投票  §f" + (members.size() - mallVotes.size())),
        () -> vote(p, false));
    m.put(
        32,
        item(Material.SEA_LANTERN, "§b星光商场", "§7点击投票  §f" + mallVotes.size()),
        () -> vote(p, true));
  }

  boolean wantsMall() {
    return mallVotes.size() * 2 > members.size();
  }

  void vote(Player p, boolean select) {
    if (!members.contains(p) || state != State.WAITING) return;
    if (countdown >= 0) {
      p.sendMessage("§e倒计时已开始，请取消准备后再更换地图。");
      return;
    }
    if (select) mallVotes.add(p);
    else mallVotes.remove(p);
    prepareArena();
    say("§b" + p.getName() + " §7选择了" + (select ? "星光商场" : "暮色学院") + "，票多者当选。");
  }

  void departed(Player p) {
    mallVotes.remove(p);
  }

  void start() {
    mall = wantsMall();
    var players = new ArrayList<>(members);
    Collections.shuffle(players, rng);
    killer = players.get(0);
    detective = players.get(1);
    original = detective.getName();
    nextKnife = nextSword = reload = 140;
    var spots = new ArrayList<>(points());
    Collections.shuffle(spots, rng);
    for (int i = 0; i < players.size(); i++) {
      Player p = players.get(i);
      var team = p.getScoreboard().getTeam("mxhidden");
      if (team == null) team = p.getScoreboard().registerNewTeam("mxhidden");
      team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
      for (Player q : players) team.addEntry(q.getName());
      Location loc = spots.get(i).clone();
      warp(p, loc);
      gold.put(p, 0);
      p.sendTitle(
          role(p),
          p == killer ? "§f隐藏身份，在时间结束前清场" : p == detective ? "§f找出杀手，切勿误伤" : "§f收集十枚金锭，或活到最后",
          5,
          75,
          10);
      p.sendMessage("§8[§d私密§8] §f你的身份为 " + role(p) + "  §7·  7 秒后发放武器");
      p.getInventory().setHeldItemSlot(0);
    }
    for (int i = 0; i < 12; i++) coin();
    sound(Sound.BLOCK_BELL_USE, .6f);
  }

  private String role(Player p) {
    return p == killer ? "§c杀手" : p == detective ? "§b侦探" : "§a平民";
  }

  private void bow(Player p) {
    p.getInventory().setItem(1, item(Material.BOW, p == detective ? "§b侦探弓" : "§a自卫弓"));
    p.getInventory().setItem(8, new ItemStack(Material.ARROW));
  }

  private Item token(Location l, Material type, String name) {
    Item it = a.world.dropItem(l.clone().add(0, .23, 0), item(type, name));
    it.setVelocity(new org.bukkit.util.Vector());
    it.setGravity(false);
    it.setUnlimitedLifetime(true);
    it.setPickupDelay(Integer.MAX_VALUE);
    it.setInvulnerable(true);
    it.setGlowing(type == Material.BOW);
    entities.add(it);
    return it;
  }

  private void coin() {
    var slots = new ArrayList<>(points());
    Collections.shuffle(slots, rng);
    for (var loc : slots)
      if (coins.stream().noneMatch(i -> i.getLocation().distanceSquared(loc) < 2)) {
        coins.add(token(loc, Material.GOLD_INGOT, "§6线索金锭"));
        return;
      }
  }

  private void collect(Player p) {
    Location here = p.getLocation();
    if (dropped != null && p != killer && dropped.getLocation().distanceSquared(here) < 2.5) {
      dropped.remove();
      dropped = null;
      detective = p;
      reload = elapsed;
      if (elapsed >= 140) bow(p);
      say("§b有玩家接过了侦探弓。");
      p.sendTitle("§b你成为新侦探", "§f找出杀手，保护平民", 5, 35, 5);
    }
    for (var it : List.copyOf(coins)) {
      if (it.getLocation().distanceSquared(here) > 2.5) continue;
      if (p != killer
          && p != detective
          && p.getInventory().contains(Material.BOW)
          && gold.get(p) >= 9) continue;
      it.remove();
      coins.remove(it);
      entities.remove(it);
      int n = gold.merge(p, 1, Integer::sum);
      p.playSound(here, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, .65f, 1.5f);
      if (n >= 10) {
        gold.put(p, 0);
        if (p == killer || p == detective) {
          p.addPotionEffect(
              new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SPEED, 120, 0));
          p.sendActionBar("§e收集奖励  §f疾跑 6 秒");
        } else {
          bow(p);
          p.sendTitle("§6获得自卫弓", "§f仅有一次机会", 3, 30, 4);
        }
      } else p.sendActionBar("§6金锭  " + n + " / 10");
    }
  }

  private void down(Player p, String reason) {
    if (!playing(p)) return;
    if (p == detective) {
      dropped = token(p.getLocation(), Material.BOW, "§b侦探弓");
      detective = null;
      say("§b侦探弓掉落了！靠近发光的弓可以继任。");
    }
    eliminate(p, reason);
    sound(Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1.4f);
  }

  private void check() {
    if (!alive.contains(killer)) conclude(false, "杀手被制伏");
    else if (alive.size() == 1) conclude(true, "杀手清场");
  }

  private void conclude(boolean evil, String cause) {
    Set<Player> win = new HashSet<>();
    for (Player p : members) if ((p == killer) == evil) win.add(p);
    say("§7杀手 §c" + killer.getName() + "   §7初始侦探 §b" + original);
    finish(win, (evil ? "杀手" : "好人阵营") + "获胜 · " + cause);
  }

  boolean shoot(Player p, EntityShootBowEvent e) {
    if (elapsed < 140 || p == killer || (p == detective && elapsed < reload)) return false;
    entities.add(e.getProjectile());
    if (p == detective) reload = elapsed + 80;
    else
      a.later(
          () -> {
            if (playing(p) && p != detective) p.getInventory().remove(Material.BOW);
          });
    return true;
  }

  boolean interact(Player p, PlayerInteractEvent e, boolean right) {
    if (!right || e.getItem() == null) return false;
    if (e.getItem().getType() == Material.BOW) return true;
    if (p != killer || e.getItem().getType() != Material.IRON_SWORD || elapsed < nextKnife)
      return false;
    nextKnife = elapsed + 120;
    nextSword = elapsed + 25;
    var start = p.getEyeLocation();
    var d = start.getDirection();
    var ray =
        a.world.rayTrace(
            start,
            d,
            23,
            FluidCollisionMode.NEVER,
            true,
            .28,
            en -> en != p && en instanceof Player q && playing(q));
    double dist = ray == null ? 23 : start.toVector().distance(ray.getHitPosition());
    a.world.playSound(start, Sound.ITEM_TRIDENT_THROW, .7f, 1.3f);
    for (double t = 0; t < dist; t += .4)
      a.world.spawnParticle(
          Particle.CRIT, start.clone().add(d.clone().multiply(t)), 2, .05, .05, .05, 0);
    if (ray != null && ray.getHitEntity() instanceof Player q) {
      down(q, "被飞刀击中");
      check();
    }
    return false;
  }

  void hit(Player p, Player q, EntityDamageByEntityEvent e) {
    if (e.getDamager() instanceof Arrow arrow && entities.contains(arrow) && p != killer) {
      arrow.remove();
      if (q == killer) down(killer, "被弓箭命中");
      else {
        down(q, "被误伤");
        down(p, "因误伤出局");
      }
      check();
    } else if (p == killer
        && elapsed >= nextSword
        && p.getInventory().getItemInMainHand().getType() == Material.IRON_SWORD) {
      nextSword = elapsed + 20;
      down(q, "遇害了");
      check();
    }
  }

  void update() {
    if (elapsed == 140) {
      killer.getInventory().setItem(1, item(Material.IRON_SWORD, "§c暗刃", "§7左键近战  右键投刀"));
      if (detective != null) bow(detective);
      say("§e武器已发放。保持警惕！");
    }
    if (elapsed >= 140
        && detective != null
        && elapsed >= reload
        && !detective.getInventory().contains(Material.ARROW)) bow(detective);
    if (elapsed % 60 == 0 && coins.size() < 18) coin();
    if (elapsed % 4 == 0) for (Player p : alive) collect(p);
    if (elapsed % 20 == 0) {
      meter(
          elapsed < 140
              ? "§e发放武器  " + clock(140 - elapsed)
              : "§d调查剩余  " + clock(duration - elapsed) + "   §f存活 " + alive.size(),
          1 - elapsed / (double) duration,
          BarColor.PURPLE);
      for (Player p : alive) {
        if (p.getLocation().getY() < 54) warp(p, spawn(0));
        if (dropped != null && p != killer)
          p.sendActionBar(
              "§b侦探弓 §f"
                  + (int) p.getLocation().distance(dropped.getLocation())
                  + " 格   §7高度 "
                  + dropped.getLocation().getBlockY());
      }
      if (duration - elapsed == 600) for (Player p : alive) if (p != killer) p.setGlowing(true);
    }
    if (elapsed >= duration) conclude(false, "时间耗尽");
  }

  List<String> details(Player p) {
    if (!playing(p))
      return List.of("§7剩余时间 §f" + clock(duration - elapsed), "§7存活 §a" + alive.size());
    return List.of(
        "§f身份 " + role(p),
        "§f存活 §a" + alive.size(),
        "§f金锭 §6" + gold.getOrDefault(p, 0) + " / 10",
        "§f侦探弓 " + (elapsed < 140 ? "§7待发放" : dropped == null ? "§a在手" : "§c掉落"),
        p == killer
            ? "§f飞刀 §c" + clock(nextKnife - elapsed)
            : p == detective ? "§f装填 §b" + clock(reload - elapsed) : "§7活到最后",
        "§f时间 §d" + clock(duration - elapsed));
  }

  void removed(Player p) {
    if (p == detective) {
      dropped = token(spawn(0), Material.BOW, "§b侦探弓");
      detective = null;
      say("§b侦探离场，侦探弓已掉落。");
    }
    check();
  }

  void cleanup() {
    for (Player p : members) {
      var team = p.getScoreboard().getTeam("mxhidden");
      if (team != null) team.unregister();
    }
    mall = false;
    mallVotes.clear();
    killer = detective = null;
    gold.clear();
    coins.clear();
    dropped = null;
  }
}
