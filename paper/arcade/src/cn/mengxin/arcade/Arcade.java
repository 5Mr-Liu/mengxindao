package cn.mengxin.arcade;

import cn.mengxin.ui.GameUi;
import java.util.*;
import java.util.logging.Level;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

public final class Arcade extends JavaPlugin implements Listener {
  final Map<String, Room> rooms = new LinkedHashMap<>();
  final Map<Player, Room> pending = new HashMap<>();
  final Map<Player, Room> active = new LinkedHashMap<>();

  private record Target(Location to, int tick) {}

  final Map<Player, Target> arrivals = new HashMap<>();
  final Set<Player> transferring = new HashSet<>();
  World world;
  Scenes scenes;
  long ticks;

  public String voiceSide(Player p) {
    Room r = active.get(p);
    if (r == null) return "";
    if (r.state == Room.State.PLAYING && !r.alive.contains(p))
      return "arcade/" + r.id + "/spec\t" + r.title + " · 观战";
    if (r instanceof Mystery && r.state == Room.State.PLAYING)
      return "arcade/" + r.id + "/live\t密室杀手 · 存活者";
    return "room/" + r.id + "\t" + r.title + " · 同房";
  }

  @Override
  public void onEnable() {
    saveDefaultConfig();
    getServer().getPluginManager().registerEvents(this, this);
    // World creation is safe after the default worlds have started ticking.
    later(
        () -> {
          try {
            scenes = new Scenes(this);
            scenes.start(this);
            for (Room r :
                List.of(
                    new Pillars(this),
                    new Dance(this),
                    new Tag(this),
                    new Mystery(this),
                    new Build(this))) rooms.put(r.id, r);
            Bukkit.getScheduler()
                .runTaskTimer(
                    this,
                    () -> {
                      ticks++;
                      if (ticks % 5 == 0)
                        arrivals.values().removeIf(t -> Bukkit.getCurrentTick() - t.tick() > 3);
                      for (Room r : rooms.values())
                        if (!r.members.isEmpty()) {
                          try {
                            r.pulse();
                          } catch (Exception ex) {
                            getLogger().log(Level.SEVERE, "Stopped room " + r.id, ex);
                            r.shutdown();
                          }
                        }
                    },
                    1,
                    1);
          } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not open arcade", e);
            Bukkit.getPluginManager().disablePlugin(this);
          }
        });
  }

  @Override
  public void onDisable() {
    for (Room r : rooms.values()) r.shutdown();
  }

  void later(Runnable f) {
    Bukkit.getScheduler().runTask(this, f);
  }

  boolean hub(Player p) {
    if (!GameUi.inHub(p) || !GameUi.current(p).isEmpty() || active.containsKey(p)) return false;
    if (Bukkit.getPluginManager().isPluginEnabled("AuthMe"))
      return fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p);
    return true;
  }

  boolean teleport(Player p, Location loc) {
    transferring.add(p);
    try {
      p.setFallDistance(0);
      p.setVelocity(new org.bukkit.util.Vector());
      return p.teleport(loc);
    } finally {
      transferring.remove(p);
    }
  }

  public boolean occupied(Player p) {
    return active.containsKey(p);
  }

  @Override
  public boolean onCommand(CommandSender s, Command cmd, String label, String[] args) {
    if (!(s instanceof Player p)) return true;
    String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
    Room r = active.get(p);
    if (r != null) {
      switch (action) {
        case "leave" -> r.leave(p);
        case "ready" -> r.ready(p);
        default -> r.panel(p);
      }
    } else if (rooms.isEmpty()) p.sendMessage("§e正在准备六张地图，请稍候。");
    else if (!hub(p)) p.sendMessage("§e请先登录并回到云庭大厅。");
    else if (rooms.containsKey(action)) {
      Room choice = rooms.get(action);
      if (args.length > 1 && args[1].equalsIgnoreCase("join")) choice.join(p);
      else
        Bukkit.getScheduler()
            .runTaskLater(
                this,
                () -> {
                  if (p.isOnline() && hub(p)) choice.panel(p);
                },
                3L);
    } else
      later(
          () -> {
            if (p.isOnline() && hub(p)) directory(p);
          });
    return true;
  }

  void directory(Player p) {
    Menu m = new Menu(36, "§8云庭街机  §3◆  §8选择游戏");
    int i = 11;
    for (Room r : rooms.values()) {
      m.put(
          i++,
          Menu.item(r.icon, r.title, "§7" + r.description, "", "§b" + r.status(), "§e点击进入详情"),
          () -> r.panel(p));
    }
    m.put(31, Menu.item(Material.ARROW, "§e返回大厅菜单"), () -> p.performCommand("menu"));
    m.show(p);
  }

  @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
  public void command(PlayerCommandPreprocessEvent e) {
    Player p = e.getPlayer();
    Room r = active.get(p);
    if (r == null) {
      if (pending.remove(p) != null) {
        p.sendMessage("§7已取消进入房间。");
        if (e.getMessage().equalsIgnoreCase("/leave")) e.setCancelled(true);
      }
      return;
    }
    String first =
        e.getMessage().substring(1).toLowerCase(Locale.ROOT).split(" ")[0].replaceFirst("^.*:", "");
    if (first.equals("arcade") || first.equals("mxarcade")) return;
    e.setCancelled(true);
    switch (first) {
      case "leave", "lobby", "hub", "spawn" -> r.leave(p);
      case "ready", "mxready" -> r.ready(p);
      case "mxroom", "menu", "cd", "mengxin" -> r.panel(p);
      default -> p.sendMessage("§e对局菜单 §f/arcade  §8·  §e返回大厅 §f/leave");
    }
  }

  @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
  public void tele(PlayerTeleportEvent e) {
    Player p = e.getPlayer();
    Location to = e.getTo();
    if (to == null || world == null) return;
    if (transferring.contains(p)) {
      if (to.getWorld() == world
          && p.getWorld() == world
          && p.getLocation().distanceSquared(to) >= 100)
        arrivals.put(p, new Target(to.clone(), Bukkit.getCurrentTick()));
      else arrivals.remove(p);
      return;
    }
    if (active.containsKey(p) || to.getWorld() == world) e.setCancelled(true);
  }

  // Accept only a single exact server-issued teleport echo, never a different move.
  @EventHandler(priority = EventPriority.LOWEST)
  public void echo(io.papermc.paper.event.player.PlayerFailMoveEvent e) {
    if (e.getFailReason()
        != io.papermc.paper.event.player.PlayerFailMoveEvent.FailReason.MOVED_TOO_QUICKLY) return;
    var t = arrivals.remove(e.getPlayer());
    if (t == null
        || Bukkit.getCurrentTick() - t.tick() > 3
        || e.getTo().getWorld() != world
        || e.getPlayer().getWorld() != world) return;
    if (t.to().distanceSquared(e.getTo()) < 1e-10
        && e.getPlayer().getLocation().distanceSquared(e.getTo()) < 1e-10) e.setAllowed(true);
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void quit(PlayerQuitEvent e) {
    arrivals.remove(e.getPlayer());
    pending.remove(e.getPlayer());
    Room r = active.get(e.getPlayer());
    if (r != null) r.leave(e.getPlayer());
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void reconnect(PlayerJoinEvent e) {
    Player p = e.getPlayer();
    if (Snapshot.restore(this, p) || p.getWorld().getName().equals(Scenes.WORLD))
      teleport(p, Snapshot.hub());
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void click(InventoryClickEvent e) {
    if (!(e.getWhoClicked() instanceof Player p)) return;
    if (e.getView().getTopInventory().getHolder() instanceof Menu m) {
      e.setCancelled(true);
      var task = m.actions.get(e.getRawSlot());
      if (task != null && e.getClick().isMouseClick() && !e.isShiftClick()) {
        later(
            () -> {
              if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder() == m) {
                p.closeInventory();
                task.run();
              }
            });
      }
      return;
    }
    Room r = active.get(p);
    if (r != null && !r.inventory(p, e)) e.setCancelled(true);
  }

  @EventHandler
  public void drag(InventoryDragEvent e) {
    if (e.getView().getTopInventory().getHolder() instanceof Menu
        || active.containsKey(e.getWhoClicked())) e.setCancelled(true);
  }

  @EventHandler
  public void swap(PlayerSwapHandItemsEvent e) {
    if (occupied(e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler
  public void drop(PlayerDropItemEvent e) {
    if (occupied(e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(ignoreCancelled = true)
  public void pickup(EntityPickupItemEvent e) {
    if (e.getEntity().getWorld() == world) e.setCancelled(true);
  }

  @EventHandler
  public void interact(PlayerInteractEvent e) {
    Player p = e.getPlayer();
    Room r = active.get(p);
    if (r == null) return;
    if (e.getHand() == EquipmentSlot.OFF_HAND) {
      e.setCancelled(true);
      return;
    }
    if (e.getAction() == Action.PHYSICAL) {
      e.setCancelled(true);
      return;
    }
    boolean right =
        e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK;
    if (r.playing(p) && r.interact(p, e, right)) return;
    e.setCancelled(true);
    if (right) r.buttons(p, p.getInventory().getHeldItemSlot());
  }

  @EventHandler
  public void entity(PlayerInteractEntityEvent e) {
    if (occupied(e.getPlayer())) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void place(BlockPlaceEvent e) {
    if (e.getBlock().getWorld() != world) return;
    Room r = active.get(e.getPlayer());
    if (r == null || !r.playing(e.getPlayer()) || !r.place(e.getPlayer(), e)) e.setCancelled(true);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void dig(BlockBreakEvent e) {
    if (e.getBlock().getWorld() != world) return;
    e.setDropItems(false);
    e.setExpToDrop(0);
    Room r = active.get(e.getPlayer());
    if (r == null || !r.playing(e.getPlayer()) || !r.breakable(e.getPlayer(), e.getBlock()))
      e.setCancelled(true);
  }

  @EventHandler
  public void hunger(FoodLevelChangeEvent e) {
    if (e.getEntity().getWorld() == world) e.setCancelled(true);
  }

  @EventHandler
  public void ignite(BlockIgniteEvent e) {
    if (e.getBlock().getWorld() == world) e.setCancelled(true);
  }

  @EventHandler
  public void fire(EntityCombustEvent e) {
    if (e.getEntity().getWorld() == world) e.setCancelled(true);
  }

  @EventHandler
  public void flow(BlockFromToEvent e) {
    if (e.getBlock().getWorld() == world) e.setCancelled(true);
  }

  @EventHandler
  public void physics(BlockPhysicsEvent e) {
    if (e.getBlock().getWorld() == world) e.setCancelled(true);
  }

  @EventHandler
  public void explosion(EntityExplodeEvent e) {
    if (e.getLocation().getWorld() == world) e.setCancelled(true);
  }

  @EventHandler
  public void shoot(EntityShootBowEvent e) {
    if (e.getEntity() instanceof Player p && occupied(p)) {
      Room r = active.get(p);
      if (!r.playing(p) || !r.shoot(p, e)) e.setCancelled(true);
    }
  }

  @EventHandler
  public void projectile(ProjectileHitEvent e) {
    if (e.getEntity().getWorld() == world) later(e.getEntity()::remove);
  }

  @EventHandler(priority = EventPriority.HIGHEST)
  public void damage(EntityDamageEvent e) {
    if (e.getEntity().getWorld() != world || !(e.getEntity() instanceof Player p)) return;
    Room r = active.get(p);
    e.setCancelled(true);
    if (r == null || !r.playing(p)) return;
    if (e instanceof EntityDamageByEntityEvent hit) {
      Entity attacker = hit.getDamager();
      if (attacker instanceof Projectile arrow && arrow.getShooter() instanceof Player owner)
        attacker = owner;
      if (attacker instanceof Player a && a != p && r.playing(a) && active.get(a) == r)
        r.hit(a, p, hit);
    }
  }
}
