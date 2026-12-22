package cn.mengxin.voice;

import com.velocitypowered.api.proxy.Player;
import java.util.*;
import java.util.concurrent.*;
import su.plo.voice.api.addon.*;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.event.*;
import su.plo.voice.api.proxy.PlasmoVoiceProxy;
import su.plo.voice.api.server.audio.capture.*;
import su.plo.voice.api.server.audio.line.BaseServerSourceLine;
import su.plo.voice.api.server.audio.source.ServerBroadcastSource;
import su.plo.voice.api.server.event.audio.source.*;
import su.plo.voice.api.server.player.VoicePlayer;
import su.plo.voice.proto.packets.tcp.clientbound.SourceAudioEndPacket;
import su.plo.voice.proto.packets.udp.clientbound.SourceAudioPacket;

@Addon(
    id = "mx-voice",
    name = "MengXinVoice",
    version = "1.0.0",
    authors = {"MengXin"},
    scope = AddonLoaderScope.PROXY)
public final class Link implements AddonInitializer {
  private final VoiceGate gate;
  @InjectPlasmoVoice private PlasmoVoiceProxy pv;
  private volatile BaseServerSourceLine line;
  private final ConcurrentMap<UUID, ServerBroadcastSource> sources = new ConcurrentHashMap<>();

  Link(VoiceGate gate) {
    this.gate = gate;
  }

  public void onAddonInitialize() {
    line =
        pv.getSourceLineManager()
            .createBuilder(
                this, "mxparty", "队伍语音", "plasmovoice:textures/icons/speaker_group.png", 10)
            .withPlayers(true)
            .build();
  }

  public void onAddonShutdown() {
    line = null;
    sources.clear();
  }

  boolean connected(Player p) {
    return line != null
        && pv.getUdpConnectionManager().getConnectionByPlayerId(p.getUniqueId()).isPresent();
  }

  String status(Player p) {
    if (!connected(p)) return "未连接 · 检查模组和网络";
    var v = pv.getPlayerManager().getPlayerById(p.getUniqueId()).orElse(null);
    return v == null
        ? "连接中"
        : v.isVoiceDisabled() ? "客户端已关闭" : v.isMicrophoneMuted() ? "已连接 · 麦克风静音" : "已连接";
  }

  void remove(UUID id) {
    var a = sources.remove(id);
    var l = line;
    if (a != null && l != null) l.removeSource(a);
  }

  // Consume the normal activation at the proxy. It must never reach proximity listeners.
  @EventSubscribe(priority = EventPriority.LOWEST)
  public void speak(PlayerSpeakEvent event) {
    event.setCancelled(true);
    var v = event.getPlayer();
    var l = line;
    if (l == null || v.isVoiceDisabled() || v.isMicrophoneMuted()) return;
    UUID id = v.getInstance().getUuid();
    var recipients = new ArrayList<VoicePlayer>();
    for (var other : pv.getPlayerManager().getPlayers())
      if (!other.isVoiceDisabled() && gate.mayHear(id, other.getInstance().getUuid()))
        recipients.add(other);
    if (recipients.isEmpty()) return;
    var src =
        sources.computeIfAbsent(
            id,
            key -> {
              var b = l.createBroadcastSource(false);
              b.setSender(v);
              b.addFilter(p -> gate.mayHear(id, p.getInstance().getUuid()));
              return b;
            });
    src.setPlayers(recipients);
    var data = event.getPacket();
    src.sendAudioPacket(
        new SourceAudioPacket(
            data.getSequenceNumber(),
            (byte) src.getState(),
            data.getData(),
            src.getId(),
            (short) 0),
        new PlayerActivationInfo(v, data));
  }

  @EventSubscribe(priority = EventPriority.LOWEST)
  public void end(PlayerSpeakEndEvent event) {
    event.setCancelled(true);
    var source = sources.get(event.getPlayer().getInstance().getUuid());
    if (source != null)
      source.sendPacket(
          new SourceAudioEndPacket(source.getId(), event.getPacket().getSequenceNumber()));
  }
}
