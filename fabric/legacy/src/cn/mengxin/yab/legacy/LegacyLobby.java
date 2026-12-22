package cn.mengxin.yab.legacy;

import com.google.gson.*;
import java.io.*;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPOutputStream;
import me.jfenn.bingo.api.BingoApi;
import me.jfenn.bingo.api.data.BingoGameStatus;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.*;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Per-connection lobby presentation for ViaBackwards clients. Only reads display entities. Buttons,
 * interaction hitboxes, actual entities and unmarked clients stay under normal YAB/vanilla control.
 */
public final class LegacyLobby implements DedicatedServerModInitializer {
  private static final Logger LOG = LoggerFactory.getLogger("MX-Legacy");
  private static final class_2960 HELLO = new class_2960("mengxin:legacy");
  private static final class_2960 DECOR = new class_2960("mengxin:decor");
  private static final int RADIUS = 40,
      MAX_ENTITIES = 1536,
      MAX_RAW = 1024 * 1024,
      MAX_WIRE = 32000;
  private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
  private static final byte[] CLEAR =
      gzip("{\"type\":\"decor\",\"entities\":[]}".getBytes(StandardCharsets.UTF_8));

  private static final class Client {
    final boolean modern;
    byte[] last;
    int sentAt, hiddenAt;
    boolean greeted;

    Client(boolean modern) {
      this.modern = modern;
    }
  }

  private final Map<class_3244, Client> clients = new ConcurrentHashMap<>();
  private int tick, warnAt;

  @Override
  public void onInitializeServer() {
    ServerPlayNetworking.registerGlobalReceiver(
        HELLO,
        (server, player, handler, buf, reply) -> {
          int size = buf.readableBytes();
          if (size != 2 && size != 4) return;
          if (buf.readByte() != '1' || buf.readByte() != '6') return;
          if (size == 4 && (buf.readByte() != 'v' || buf.readByte() != '2')) return;
          // Repeated handshakes neither downgrade a capable client nor force a
          // retransmission. Never carry a flag across two play connections.
          clients.compute(
              handler, (h, c) -> c == null || !c.modern && size == 4 ? new Client(size == 4) : c);
        });
    ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> clients.remove(handler));
    ServerLifecycleEvents.SERVER_STOPPING.register(server -> clients.clear());
    ServerTickEvents.END_SERVER_TICK.register(this::tick);
  }

  private static boolean inLobby() {
    var config = BingoApi.getConfig();
    if (config == null || !config.isLobbyMode()) return false;
    var game = BingoApi.getGame();
    return game != null && game.getStatus() == BingoGameStatus.PREGAME;
  }

  private void tick(MinecraftServer server) {
    if (++tick % 4 != 0 || clients.isEmpty()) return;
    boolean lobby = inLobby();
    // One extraction and compression per distinct visible set, even when
    // several clients are standing in the same place.
    Map<List<class_8113>, byte[]> frames = new HashMap<>();
    for (var slot : clients.entrySet()) {
      var h = slot.getKey();
      var c = slot.getValue();
      var p = h.field_14140;
      if (server.method_3760().method_14602(p.method_7334().getId()) != p) {
        clients.remove(h, c);
        continue;
      }
      if (!c.greeted) {
        c.greeted = true;
        LOG.info(
            "Lobby compatibility enabled for {} ({})",
            p.method_7334().getName(),
            c.modern ? "16v2" : "16");
      }
      if (!lobby) {
        clear(h, c);
        continue;
      }
      if (!c.modern && c.hiddenAt != 0 && tick - c.hiddenAt < 8) continue;
      List<class_8113> displays = new ArrayList<>();
      for (var e : p.method_51469().method_27909()) {
        if (!(e instanceof class_8113.class_8115 || c.modern && e instanceof class_8113.class_8123))
          continue;
        if (e.method_5858(p) <= RADIUS * RADIUS) displays.add((class_8113) e);
      }
      if (displays.isEmpty()) {
        clear(h, c);
        continue;
      }
      if (!c.modern) {
        hide(h, displays, false);
        c.hiddenAt = tick;
        continue;
      }
      byte[] wire = frames.computeIfAbsent(displays, this::encode);
      if (wire.length == 0) {
        // Unsupported data must not hide the ordinary Via text before a
        // replacement payload can be delivered.
        clear(h, c);
        hide(h, displays, false);
        continue;
      }
      boolean changed = !Arrays.equals(c.last, wire);
      if (changed || tick - c.hiddenAt >= 8) {
        hide(h, displays, true);
        c.hiddenAt = tick;
      }
      if (changed || tick - c.sentAt >= 40) {
        send(h, wire);
        if (c.last == null)
          LOG.info(
              "Sent {} lobby displays ({} bytes) to {}",
              displays.size(),
              wire.length,
              p.method_7334().getName());
        c.last = wire;
        c.sentAt = tick;
      }
    }
  }

  private static void hide(class_3244 h, List<class_8113> displays, boolean alsoText) {
    int[] ids =
        displays.stream()
            .filter(e -> alsoText || e instanceof class_8113.class_8115)
            .mapToInt(class_1297::method_5628)
            .toArray();
    if (ids.length > 0) h.method_14364(new class_2716(ids));
  }

  private static void send(class_3244 h, byte[] packet) {
    var buffer = PacketByteBufs.create();
    buffer.writeBytes(packet);
    ServerPlayNetworking.send(h.field_14140, DECOR, buffer);
  }

  private static void clear(class_3244 h, Client c) {
    if (c.last != null) {
      send(h, CLEAR);
      c.last = null;
    }
  }

  private static byte[] gzip(byte[] bytes) {
    try {
      var stream = new ByteArrayOutputStream();
      try (var zip = new GZIPOutputStream(stream)) {
        zip.write(bytes);
      }
      return stream.toByteArray();
    } catch (IOException impossible) {
      throw new UncheckedIOException(impossible);
    }
  }

  private byte[] encode(List<class_8113> displays) {
    try {
      if (displays.size() > MAX_ENTITIES)
        throw new IOException("Display count exceeds " + MAX_ENTITIES);
      var body = new JsonObject();
      var contents = new JsonArray();
      body.addProperty("type", "decor");
      body.add("entities", contents);
      for (var e : displays) contents.add(Reader.describe(e));
      byte[] raw = JSON.toJson(body).getBytes(StandardCharsets.UTF_8);
      if (raw.length > MAX_RAW) throw new IOException("Expanded snapshot exceeds 1 MiB");
      byte[] packed = gzip(raw);
      if (packed.length > MAX_WIRE)
        throw new IOException("Compressed snapshot exceeds " + MAX_WIRE + " bytes");
      return packed;
    } catch (Exception | LinkageError e) {
      if (tick >= warnAt) {
        warnAt = tick + 600;
        LOG.warn("Cannot relay lobby decoration, retaining basic legacy mode", e);
      }
      return new byte[0];
    }
  }

  // Minecraft keeps the live values in tracked data. Render state snapshots
  // are client-only. Bind the read-only getters lazily on the first v2 request
  // using the 1.20.1 intermediary names. This avoids any server bytecode edits.
  private static final class Reader {
    private static Method find(Class<?> type, String name, Class<?>... params) {
      try {
        var method = type.getDeclaredMethod(name, params);
        method.setAccessible(true);
        return method;
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      }
    }

    static final Method TRANSFORM = find(class_8113.class, "method_48845", class_2945.class);
    static final Method FACING = find(class_8113.class, "method_48864");
    static final Method LIGHT = find(class_8113.class, "method_48865");
    static final Method STATE = find(class_8113.class_8115.class, "method_48884");
    static final Method TEXT = find(class_8113.class_8123.class, "method_48915");
    static final Method WIDTH = find(class_8113.class_8123.class, "method_48916");
    static final Method ALPHA = find(class_8113.class_8123.class, "method_48918");
    static final Method BG = find(class_8113.class_8123.class, "method_48919");
    static final Method FLAGS = find(class_8113.class_8123.class, "method_48917");

    static JsonObject describe(class_8113 e) throws ReflectiveOperationException {
      var out = new JsonObject();
      out.addProperty("id", e.method_5628());
      out.addProperty("x", e.method_23317());
      out.addProperty("y", e.method_23318());
      out.addProperty("z", e.method_23321());
      out.addProperty("yaw", e.method_36454());
      out.addProperty("pitch", e.method_36455());
      var facing = (class_8113.class_8114) FACING.invoke(e);
      out.addProperty("billboard", facing.method_15434());
      out.addProperty("light", (Integer) LIGHT.invoke(e));
      var transform = (class_4590) TRANSFORM.invoke(null, e.method_5841());
      float[] m = transform.method_22936().get(new float[16]);
      var values = new JsonArray();
      for (float v : m) {
        if (!Float.isFinite(v)) throw new IllegalArgumentException("Invalid display transform");
        if (v == 0f) values.add(0);
        else if (v == 1f) values.add(1);
        else values.add(v);
      }
      out.add("m", values);
      if (e instanceof class_8113.class_8115) {
        var state = (class_2680) STATE.invoke(e);
        out.addProperty(
            "block", class_7923.field_41175.method_10221(state.method_26204()).toString());
        var props = new JsonObject();
        state.method_11656().forEach((k, v) -> props.addProperty(k.method_11899(), nameOf(k, v)));
        out.add("props", props);
      } else {
        var text = (class_2561) TEXT.invoke(e);
        out.addProperty("text", text.getString());
        out.addProperty("json", class_2561.class_2562.method_10867(text));
        var color = text.method_10866().method_10973();
        if (color != null) out.addProperty("color", color.method_27716());
        out.addProperty("width", (Integer) WIDTH.invoke(e));
        out.addProperty("bg", (Integer) BG.invoke(e));
        out.addProperty("opacity", Byte.toUnsignedInt((Byte) ALPHA.invoke(e)));
        out.addProperty("flags", Byte.toUnsignedInt((Byte) FLAGS.invoke(e)));
      }
      return out;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String nameOf(class_2769 key, Comparable val) {
      return key.method_11901(val);
    }
  }
}
