package cn.mengxin.voice;

import com.google.inject.Inject;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.*;
import com.velocitypowered.api.event.player.*;
import com.velocitypowered.api.event.proxy.*;
import com.velocitypowered.api.proxy.*;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import su.plo.voice.api.proxy.PlasmoVoiceProxy;

public final class VoiceGate {
  static final MinecraftChannelIdentifier CH = MinecraftChannelIdentifier.from("mengxin:voice");
  static final List<String> MODES = List.of("auto", "party", "team", "off");
  static final List<String> LABELS = List.of("智能切换", "好友队伍", "游戏阵营", "断开语音");
  private final ProxyServer proxy;
  final Link audio = new Link(this);
  final Map<Player, Session> sessions = new ConcurrentHashMap<>();
  private static final long TTL = TimeUnit.SECONDS.toNanos(4);

  static class Session {
    String mode = "auto", party = "", side = "", label = "", last = "", server = "";
    long updated;
    boolean listen;
    volatile String route = "";
    volatile boolean mute;
    volatile long expires;
    volatile String where = "";
  }

  @Inject
  public VoiceGate(ProxyServer proxy) {
    this.proxy = proxy;
  }

  @Subscribe
  public void start(ProxyInitializeEvent e) {
    proxy.getChannelRegistrar().register(CH);
    PlasmoVoiceProxy.getAddonsLoader().load(audio);
    proxy
        .getCommandManager()
        .register(
            "yy",
            new SimpleCommand() {
              public void execute(Invocation call) {
                if (call.source() instanceof Player p)
                  action(
                      p,
                      call.arguments().length == 0
                          ? "open"
                          : call.arguments()[0].toLowerCase(Locale.ROOT));
              }

              public List<String> suggest(Invocation call) {
                return List.of("auto", "party", "team", "listen", "off", "help");
              }
            },
            "mxvc");
    proxy
        .getScheduler()
        .buildTask(this, this::refresh)
        .repeat(400, TimeUnit.MILLISECONDS)
        .schedule();
  }

  @Subscribe
  public synchronized void leave(DisconnectEvent e) {
    sessions.remove(e.getPlayer());
    audio.remove(e.getPlayer().getUniqueId());
  }

  @Subscribe
  public synchronized void transfer(ServerConnectedEvent e) {
    var s = sessions.computeIfAbsent(e.getPlayer(), k -> new Session());
    s.route = "";
    s.expires = 0;
    s.last = "";
    s.side = "";
    s.updated = 0;
    s.server = e.getServer().getServerInfo().getName();
    if (s.server.equals("lobby")) s.party = "";
    audio.remove(e.getPlayer().getUniqueId());
  }

  @Subscribe
  public synchronized void state(PluginMessageEvent e) {
    if (!CH.equals(e.getIdentifier())) return;
    e.setResult(PluginMessageEvent.ForwardResult.handled());
    if (!(e.getSource() instanceof ServerConnection c)
        || !(e.getTarget() instanceof Player p)
        || p.getCurrentServer().orElse(null) != c
        || e.getData().length > 8192) return;
    Session s = sessions.get(p);
    if (s == null || !s.server.equals(c.getServerInfo().getName())) return;
    String[] f = new String(e.getData(), StandardCharsets.UTF_8).split("\t", -1);
    if (f.length == 2 && f[0].equals("U") && (s.server.equals("lobby") || f[1].equals("open"))) {
      action(p, f[1]);
      return;
    }
    if (f.length == 1 && f[0].equals("X")) {
      s.expires = 0;
      s.updated = 0;
      s.route = "";
      s.party = "";
      return;
    }
    if (f.length != 5 || !f[0].equals("S")) return;
    if (s.server.equals("lobby")) {
      s.party = f[1];
      if (!s.party.isEmpty()) {
        Set<String> members = new HashSet<>(Arrays.asList(f[4].split(",")));
        sessions.forEach(
            (who, other) -> {
              if (!other.server.equals("lobby")
                  && s.party.equals(other.party)
                  && !members.contains(who.getUniqueId().toString())) other.party = "";
            });
      }
    } else if (!s.server.matches("bingo[2-4]?")) return;
    s.side = f[2];
    s.label = f[3];
    s.updated = System.nanoTime();
    resolve(p, s);
  }

  private void resolve(Player p, Session s) {
    long now = System.nanoTime();
    boolean valid = s.updated != 0 && now - s.updated < TTL;
    boolean room = s.side.startsWith("room/");
    boolean waiting = s.side.startsWith("wait/");
    boolean locked = !room && !s.side.isEmpty() && (!waiting || s.party.isEmpty());
    String r = "", where;
    if (!valid) where = "等待服务器确认";
    else if (s.mode.equals("off")) where = "已断开";
    else if (locked || s.mode.equals("team")) {
      if (s.side.isEmpty()) where = "等待加入游戏队伍";
      else if (s.side.equals("-")) where = s.label;
      else {
        where = s.label;
        r = s.server + "/" + s.side;
      }
    } else if (!s.party.isEmpty()) {
      r = "party/" + s.party;
      where = "跨服好友队伍";
    } else where = room ? "可点游戏阵营加入同房语音" : "等待组队或分配阵营";
    s.expires = valid ? s.updated + TTL : 0;
    s.mute = s.listen;
    s.route = r;
    s.where = where;
  }

  private synchronized void refresh() {
    sessions.forEach(this::resolve);
    for (var entry : sessions.entrySet()) {
      var p = entry.getKey();
      var s = entry.getValue();
      if (s.updated == 0) continue;
      if (!s.server.equals("lobby")) {
        if (!s.last.equals(s.where)) {
          p.sendMessage(
              Component.text("语音 · " + s.where + "  ", NamedTextColor.AQUA)
                  .append(button("管理 /yy", "open", false)));
          s.last = s.where;
        }
        continue;
      }
      String txt =
          "R\t"
              + s.mode
              + "\t"
              + s.where
              + "\t"
              + audio.status(p)
              + "\t"
              + roster(s)
              + "\t"
              + s.listen
              + "\t"
              + (!s.party.isEmpty());
      if (!txt.equals(s.last)) {
        push(p, txt);
        s.last = txt;
      }
    }
  }

  private String roster(Session s) {
    if (s.route.isEmpty()) return "";
    List<String> names = new ArrayList<>();
    sessions.forEach(
        (p, t) -> {
          if (s.route.equals(t.route) && t.expires > System.nanoTime() && audio.connected(p))
            names.add(
                (t.listen ? "听 " : "")
                    + p.getUsername()
                    + " · "
                    + (t.server.equals("lobby")
                        ? "主服"
                        : t.server.equals("bingo") ? "宾果 1" : "宾果 " + t.server.substring(5)));
        });
    Collections.sort(names);
    return String.join(",", names);
  }

  private void push(Player p, String txt) {
    p.getCurrentServer()
        .ifPresent(c -> c.sendPluginMessage(CH, txt.getBytes(StandardCharsets.UTF_8)));
  }

  private synchronized void action(Player p, String cmd) {
    var s = sessions.get(p);
    if (s == null || s.expires <= System.nanoTime()) {
      p.sendMessage(Component.text("请先登录并等待房间连接，再输入 /yy", NamedTextColor.YELLOW));
      return;
    }
    if (MODES.contains(cmd)) s.mode = cmd;
    else if (cmd.equals("listen")) {
      s.listen = !s.listen;
      if (s.mode.equals("off")) s.mode = "auto";
    } else if (cmd.equals("help")) {
      p.sendMessage(
          Component.text(
              "按 V 打开语音设置 → 激活方式 → 选择按键说话或语音激活。使用默认语音通道，服务器会自动分流。", NamedTextColor.AQUA));
      return;
    }
    s.last = "";
    resolve(p, s);
    refresh();
    if (s.server.equals("lobby") && cmd.equals("open")) {
      push(p, "O");
      return;
    }
    if (s.server.equals("lobby") && !cmd.equals("open")) {
      p.sendMessage(
          Component.text("语音 · " + s.where + (s.listen ? " · 仅收听" : ""), NamedTextColor.AQUA));
      return;
    }
    p.sendMessage(Component.text("━━  队伍语音  ·  " + audio.status(p) + "  ━━", NamedTextColor.AQUA));
    p.sendMessage(
        Component.text(
            s.where + (s.listen ? "  ·  仅收听" : "") + "  " + roster(s), NamedTextColor.GREEN));
    Component buttons = Component.empty();
    for (int i = 0; i < MODES.size(); i++)
      buttons = buttons.append(button(LABELS.get(i), MODES.get(i), s.mode.equals(MODES.get(i))));
    p.sendMessage(buttons);
    p.sendMessage(
        button(s.listen ? "恢复发言" : "仅收听", "listen", s.listen)
            .append(button("刷新", "open", false))
            .append(button("按键 / 自动语音", "help", false)));
    p.sendMessage(Component.text("等待时可跨服组队，开赛后锁定本方，观战单独通话。", NamedTextColor.GRAY));
  }

  static Component button(String text, String cmd, boolean on) {
    return Component.text(" [" + text + "] ", on ? NamedTextColor.GREEN : NamedTextColor.YELLOW)
        .clickEvent(ClickEvent.runCommand("/yy " + cmd));
  }

  boolean mayHear(UUID from, UUID to) {
    if (from.equals(to)) return false;
    Session a = proxy.getPlayer(from).map(sessions::get).orElse(null),
        b = proxy.getPlayer(to).map(sessions::get).orElse(null);
    long now = System.nanoTime();
    if (a == null || b == null || a.mute || a.expires <= now || b.expires <= now) return false;
    String route = a.route;
    return !route.isEmpty() && route.equals(b.route);
  }
}
