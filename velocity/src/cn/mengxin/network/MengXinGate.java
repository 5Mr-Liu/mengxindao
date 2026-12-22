package cn.mengxin.network;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.connection.*;
import com.velocitypowered.api.event.player.*;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.proxy.*;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.text.Component;

@Plugin(id = "mengxin_gate", name = "MengXinGate", version = "1.0.0")
public final class MengXinGate {
  private final ProxyServer proxy;
  private static final MinecraftChannelIdentifier CH =
      MinecraftChannelIdentifier.from("mengxin:route");
  private static final MinecraftChannelIdentifier LEGACY =
      MinecraftChannelIdentifier.from("mengxin:legacy");

  private record Pass(String target, long issued) {}

  private static boolean room(String s) {
    return Set.of("bingo", "bingo2", "bingo3", "bingo4").contains(s);
  }

  private final ConcurrentMap<Player, Pass> request = new ConcurrentHashMap<>();
  private final Set<Player> origin = ConcurrentHashMap.newKeySet();
  private final ConcurrentMap<Player, Long> returnToLobby = new ConcurrentHashMap<>();

  @Inject
  public MengXinGate(ProxyServer server) {
    proxy = server;
  }

  @Subscribe
  public void init(ProxyInitializeEvent e) {
    proxy.getChannelRegistrar().register(CH);
  }

  private boolean is(Player p, String name) {
    return p.getCurrentServer().map(c -> name.equals(c.getServerInfo().getName())).orElse(false);
  }

  private void go(Player p, String where) {
    proxy
        .getServer(where)
        .ifPresent(
            target ->
                p.createConnectionRequest(target)
                    .connect()
                    .whenComplete(
                        (r, t) -> {
                          if (t != null || !r.isSuccessful()) {
                            request.remove(p);
                            p.sendMessage(Component.text("暂时无法切换服务器，请稍后重试。"));
                          }
                        }));
  }

  @Subscribe
  public void message(PluginMessageEvent e) {
    if (!e.getIdentifier().equals(CH)) return;
    e.setResult(PluginMessageEvent.ForwardResult.handled());
    if (!(e.getSource() instanceof ServerConnection s) || e.getData().length > 64) return;
    Player p = s.getPlayer();
    if (e.getTarget() != p || p.getCurrentServer().orElse(null) != s) return;
    String msg = new String(e.getData(), StandardCharsets.UTF_8);
    if (is(p, "lobby")) {
      if (room(msg)) {
        request.put(p, new Pass(msg, System.nanoTime()));
        go(p, msg);
      } else if (msg.matches("return [a-f0-9]{32}")) {
        Long then = returnToLobby.remove(p);
        if (then != null && System.nanoTime() - then < TimeUnit.SECONDS.toNanos(15))
          s.sendPluginMessage(CH, msg.getBytes(StandardCharsets.UTF_8));
      }
    } else if (p.getCurrentServer().map(c -> room(c.getServerInfo().getName())).orElse(false)
        && msg.equals("lobby")) go(p, "lobby");
  }

  @Subscribe
  public void pre(ServerPreConnectEvent e) {
    Player p = e.getPlayer();
    String to = e.getOriginalServer().getServerInfo().getName();
    if (to.equals("lobby")) return;
    Pass stamp = request.remove(p);
    if (!room(to)
        || stamp == null
        || !stamp.target.equals(to)
        || !is(p, "lobby")
        || System.nanoTime() - stamp.issued > TimeUnit.SECONDS.toNanos(4))
      e.setResult(ServerPreConnectEvent.ServerResult.denied());
    else origin.add(p);
  }

  @Subscribe
  public void connected(ServerConnectedEvent e) {
    Player p = e.getPlayer();
    returnToLobby.remove(p);
    if (e.getServer().getServerInfo().getName().equals("lobby")
        && origin.remove(p)
        && e.getPreviousServer().map(s -> room(s.getServerInfo().getName())).orElse(false)) {
      returnToLobby.put(p, System.nanoTime());
      p.sendPluginMessage(
          MinecraftChannelIdentifier.from("mengxin:bingo"),
          "{\"type\":\"close\"}".getBytes(StandardCharsets.UTF_8));
    }
  }

  // ViaBackwards turns block displays into opaque falling blocks over the labels.
  // Let the backend suppress only these projections for stock 1.16.5 clients.
  // The 16v2 client handshake takes precedence, even if it arrives first.
  @Subscribe
  public void joined(ServerPostConnectEvent e) {
    Player p = e.getPlayer();
    if (p.getProtocolVersion().getProtocol() != 754) return;
    p.getCurrentServer()
        .filter(c -> room(c.getServerInfo().getName()))
        .ifPresent(c -> c.sendPluginMessage(LEGACY, "16".getBytes(StandardCharsets.UTF_8)));
  }

  @Subscribe
  public void cmd(CommandExecuteEvent e) {
    if (!(e.getCommandSource() instanceof Player p)) return;
    String cmd = e.getCommand().strip().toLowerCase(Locale.ROOT);
    if (cmd.equals("server") || cmd.startsWith("server ")) {
      e.setResult(CommandExecuteEvent.CommandResult.denied());
      return;
    }
    if (p.getCurrentServer().map(c -> room(c.getServerInfo().getName())).orElse(false)
        && Set.of("lobby", "hub", "leave", "bingo leave", "menu", "bingo lobby").contains(cmd)) {
      e.setResult(CommandExecuteEvent.CommandResult.denied());
      go(p, "lobby");
    }
  }

  @Subscribe
  public void disconnect(DisconnectEvent e) {
    Player p = e.getPlayer();
    request.remove(p);
    origin.remove(p);
    returnToLobby.remove(p);
  }
}
