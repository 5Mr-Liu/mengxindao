package cn.mengxin.lobby;

import com.andrei1058.bedwars.api.BedWars;
import com.andrei1058.bedwars.api.arena.GameState;
import java.lang.reflect.Method;
import java.util.*;
import me.aymanisam.hungergames.HungerGames;
import me.aymanisam.hungergames.handlers.GameSequenceHandler;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.Plugin;

/** No persistent base attribute changes. Only living participants get fast item swings. */
final class MatchCombat implements Listener {
  private static final AttributeModifier QUICK =
      new AttributeModifier(
          UUID.fromString("a2d8c6ee-34b9-47e2-b5c3-822c5b4f44a8"),
          "mx-match-attack",
          128.0,
          AttributeModifier.Operation.ADD_NUMBER);
  private final MengXinLobby owner;
  private final Set<UUID> granted = new HashSet<>();
  private final Map<String, Adapter> adapters = new HashMap<>();

  private record Adapter(Plugin plugin, Method playing) {}

  private final Set<String> reported = new HashSet<>();

  MatchCombat(MengXinLobby plugin) {
    owner = plugin;
    Bukkit.getPluginManager().registerEvents(this, plugin);
    Bukkit.getScheduler().runTaskTimer(plugin, this::sync, 1L, 1L);
  }

  private boolean participant(String name, Player p) {
    Plugin plugin = Bukkit.getPluginManager().getPlugin(name);
    if (plugin == null || !plugin.isEnabled()) return false;
    // The minigames are separate Bukkit class loaders. Never share their arena classes.
    try {
      var a = adapters.get(name);
      if (a == null || a.plugin != plugin) {
        a = new Adapter(plugin, plugin.getClass().getMethod("combatActive", Player.class));
        adapters.put(name, a);
      }
      return Boolean.TRUE.equals(a.playing.invoke(plugin, p));
    } catch (ReflectiveOperationException | LinkageError e) {
      if (reported.add(name))
        owner
            .getLogger()
            .log(java.util.logging.Level.SEVERE, "Cannot read active match for " + name, e);
      return false;
    }
  }

  private boolean active(Player p, BedWars beds) {
    if (!p.isOnline()
        || p.isDead()
        || p.getGameMode() == GameMode.SPECTATOR
        || p.getGameMode() == GameMode.CREATIVE) return false;
    String w = p.getWorld().getName();
    if (beds != null) {
      var room = beds.getArenaUtil().getArenaByPlayer(p);
      if (room != null)
        return room.getWorld() == p.getWorld()
            && room.getStatus() == GameState.playing
            && room.isPlayer(p)
            && !room.isSpectator(p)
            && !room.getRespawnSessions().containsKey(p);
    }
    if (w.equals("hg1") && Bukkit.getPluginManager().isPluginEnabled("HungerGames")) {
      var living = GameSequenceHandler.playersAlive.get(w);
      return Boolean.TRUE.equals(HungerGames.gameStarted.get(w))
          && living != null
          && living.contains(p);
    }
    return participant("MengXinSkyWars", p) || participant("MengXinPvP", p);
  }

  private void sync() {
    BedWars beds = Bukkit.getServicesManager().load(BedWars.class);
    for (Player p : Bukkit.getOnlinePlayers()) {
      if (!active(p, beds)) {
        if (granted.contains(p.getUniqueId())) clear(p);
        continue;
      }
      var speed = p.getAttribute(Attribute.GENERIC_ATTACK_SPEED);
      if (speed == null) continue;
      if (speed.getModifiers().stream().noneMatch(m -> m.getUniqueId().equals(QUICK.getUniqueId())))
        speed.addTransientModifier(QUICK);
      granted.add(p.getUniqueId());
    }
  }

  private void clear(Player p) {
    granted.remove(p.getUniqueId());
    var speed = p.getAttribute(Attribute.GENERIC_ATTACK_SPEED);
    if (speed != null) speed.removeModifier(QUICK);
  }

  @EventHandler
  public void leave(PlayerQuitEvent e) {
    clear(e.getPlayer());
  }

  @EventHandler
  public void login(PlayerJoinEvent e) {
    clear(e.getPlayer());
  }

  @EventHandler
  public void switchWorld(PlayerChangedWorldEvent e) {
    clear(e.getPlayer());
  }

  @EventHandler
  public void respawn(PlayerRespawnEvent e) {
    clear(e.getPlayer());
  }

  void close() {
    for (Player p : Bukkit.getOnlinePlayers()) clear(p);
    adapters.clear();
    granted.clear();
  }
}
