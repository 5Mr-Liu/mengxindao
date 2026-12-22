package cn.mengxin.lobby;

import io.papermc.paper.event.player.PlayerFailMoveEvent;
import java.util.*;
import org.bukkit.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;

/** Paper may compare a same-tick teleport acknowledgement with the old tick baseline. */
final class MatchTeleports implements Listener {
  private record Arrival(Location destination, int tick) {}

  private final Map<UUID, Arrival> expected = new HashMap<>();
  private final Set<String> games = new HashSet<>();

  MatchTeleports(MengXinLobby owner) {
    for (String mode : List.of("sw", "bw", "hg")) games.addAll(LobbyDirectory.rooms(mode));
    Bukkit.getPluginManager().registerEvents(this, owner);
    Bukkit.getScheduler()
        .runTaskTimer(
            owner,
            () -> expected.values().removeIf(x -> Bukkit.getCurrentTick() - x.tick() > 3),
            5L,
            5L);
  }

  private boolean same(Location a, Location b) {
    return a != null && b != null && a.getWorld() == b.getWorld() && a.distanceSquared(b) < 1.0e-10;
  }

  @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
  public void teleported(PlayerTeleportEvent event) {
    UUID id = event.getPlayer().getUniqueId();
    expected.remove(id);
    Location to = event.getTo(), from = event.getFrom();
    if (to == null || to.getWorld() != from.getWorld() || to.distanceSquared(from) < 100) return;
    String world = to.getWorld().getName();
    if (!games.contains(world) && !world.equals("world")) return;
    if (event.getCause() != PlayerTeleportEvent.TeleportCause.PLUGIN
        && !(games.contains(world)
            && event.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND)) return;
    expected.put(id, new Arrival(to.clone(), Bukkit.getCurrentTick()));
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void acknowledge(PlayerFailMoveEvent event) {
    if (event.getFailReason() != PlayerFailMoveEvent.FailReason.MOVED_TOO_QUICKLY) return;
    Arrival arrival = expected.remove(event.getPlayer().getUniqueId());
    if (arrival == null || Bukkit.getCurrentTick() - arrival.tick() > 3) return;
    // Accept exactly one position echo. Never permit movement away from the server's position.
    if (same(arrival.destination(), event.getTo())
        && same(event.getPlayer().getLocation(), event.getTo())) event.setAllowed(true);
  }

  @EventHandler
  public void quit(PlayerQuitEvent event) {
    expected.remove(event.getPlayer().getUniqueId());
  }
}
