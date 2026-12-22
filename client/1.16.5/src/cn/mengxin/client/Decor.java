package cn.mengxin.client;

import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import net.minecraft.*;

/** Client-side rendering only. The server continues to own all interactions. */
public final class Decor {
  public interface MatrixAccess {
    void mengxin$setColumnMajor(float[] a);
  }

  private static final Gson GSON = new Gson();
  private static final int LIMIT = 1 << 20;
  private static final AtomicReference<byte[]> INBOX = new AtomicReference<>();
  private static volatile class_634 peer;
  private static class_638 world;
  private static List<Display> scene = Collections.emptyList();
  private static int age;
  private static byte[] previous;
  private static class_2960 white;

  private static final class Snapshot {
    String type;
    Display[] entities;
  }

  private static final class Display {
    int id, width = 200, bg, opacity = 255, flags, light = -1, color = 0xffffff;
    double x, y, z;
    float yaw, pitch;
    float[] m;
    String block, text, json, billboard;
    Map<String, String> props;
    transient class_1159 transform;
    transient class_4581 normal;
    transient class_2680 state;
    transient List<class_5481> lines;
    transient int[] lengths;
    transient int maxWidth;
    transient boolean faceX, faceY, disabled;
    transient class_2338 pos;

    boolean prepare(class_327 font) {
      if (!Double.isFinite(x + y + z)
          || Math.abs(x) > 30000000
          || Math.abs(z) > 30000000
          || Math.abs(y) > 4096
          || !Float.isFinite(yaw)
          || !Float.isFinite(pitch)
          || m == null
          || m.length != 16) return false;
      for (float v : m) if (!Float.isFinite(v) || Math.abs(v) > 256) return false;
      if (m[3] != 0 || m[7] != 0 || m[11] != 0 || m[15] != 1) return false;
      transform = new class_1159();
      ((MatrixAccess) (Object) transform).mengxin$setColumnMajor(m);
      faceX = "center".equalsIgnoreCase(billboard) || "horizontal".equalsIgnoreCase(billboard);
      faceY = "center".equalsIgnoreCase(billboard) || "vertical".equalsIgnoreCase(billboard);
      pos = new class_2338(x, y, z);
      if (block != null && !block.isEmpty()) {
        class_2960 key = class_2960.method_12829(block);
        if (key == null || !class_2378.field_11146.method_10250(key)) return false;
        class_2248 b = class_2378.field_11146.method_10223(key);
        state = b.method_9564();
        if (props != null)
          for (Map.Entry<String, String> entry : props.entrySet()) {
            class_2769<?> property = b.method_9595().method_11663(entry.getKey());
            if (property != null && entry.getValue() != null)
              state = apply(state, property, entry.getValue());
          }
        normal = new class_4581(transform);
        float det = normal.method_23731();
        if (Math.abs(det) > 1e-12f) {
          normal.method_23729((float) Math.cbrt(det) / det);
          normal.method_22847();
        } else normal.method_22856();
        return true;
      }
      class_2561 content = null;
      if (json != null && json.length() <= 32768 && shallow(json)) {
        try {
          content = class_2561.class_2562.method_10877(json);
        } catch (RuntimeException ignored) {
        }
      }
      if (content == null) {
        if (text == null || text.length() > 8192) return false;
        content = new class_2585(text);
      }
      lines = font.method_1728(content, Math.max(1, Math.min(width, 4096)));
      if (lines.isEmpty() || lines.size() > 96) return false;
      lengths = new int[lines.size()];
      for (int i = 0; i < lengths.length; i++) {
        lengths[i] = font.method_30880(lines.get(i));
        maxWidth = Math.max(maxWidth, lengths[i]);
      }
      return true;
    }
  }

  private static <T extends Comparable<T>> class_2680 apply(
      class_2680 s, class_2769<T> p, String raw) {
    Optional<T> v = p.method_11900(raw);
    return v.isPresent() ? s.method_11657(p, v.get()) : s;
  }

  public static void hello(class_634 c) {
    class_310 mc = class_310.method_1551();
    if (c == null || c != mc.method_1562() || mc.field_1687 == null) return;
    if (c != peer || world != mc.field_1687) {
      clear();
      world = mc.field_1687;
      peer = c;
    }
  }

  public static void receive(class_634 c, byte[] packed) {
    if (c == null || peer != c || packed == null || packed.length < 10 || packed.length > 32767)
      return;
    if ((packed[0] & 255) == 31 && (packed[1] & 255) == 139) INBOX.set(packed);
  }

  private static void clear() {
    scene = Collections.emptyList();
    previous = null;
    INBOX.set(null);
    age = 0;
  }

  // Bound nesting before invoking either Gson parser.
  private static boolean shallow(String s) {
    int depth = 0;
    boolean quoted = false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (quoted && c == '\\') {
        i++;
        continue;
      }
      if (c == '"') quoted = !quoted;
      else if (!quoted && (c == '[' || c == '{')) {
        if (++depth > 40) return false;
      } else if (!quoted && (c == ']' || c == '}')) {
        if (--depth < 0) return false;
      }
    }
    return depth == 0 && !quoted;
  }

  private static String unpack(byte[] packed) throws IOException {
    try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(packed))) {
      ByteArrayOutputStream stream = new ByteArrayOutputStream(8192);
      byte[] buf = new byte[4096];
      for (int n; (n = gzip.read(buf)) != -1; ) {
        if (stream.size() + n > LIMIT) throw new IOException("Oversize decor snapshot");
        stream.write(buf, 0, n);
      }
      return new String(stream.toByteArray(), StandardCharsets.UTF_8);
    }
  }

  public static void tick() {
    if (peer == null) return;
    class_310 mc = class_310.method_1551();
    if (mc.method_1562() != peer || mc.field_1687 == null || mc.field_1724 == null) {
      peer = null;
      world = null;
      clear();
      return;
    }
    if (world != mc.field_1687) {
      clear();
      world = mc.field_1687;
    }
    if (Bridge.state != null && !Bridge.state.preview) {
      if (previous != null) clear();
      INBOX.set(null);
      return;
    }
    if (++age > 130) clear();
    byte[] packed = INBOX.getAndSet(null);
    if (packed == null) return;
    if (Arrays.equals(packed, previous)) {
      age = 0;
      return;
    }
    try {
      String raw = unpack(packed);
      if (!shallow(raw)) return;
      Snapshot snap = GSON.fromJson(raw, Snapshot.class);
      if (snap == null
          || !"decor".equals(snap.type)
          || snap.entities == null
          || snap.entities.length > 1536) return;
      List<Display> next = new ArrayList<>(snap.entities.length);
      for (Display d : snap.entities)
        if (d != null) {
          try {
            if (d.prepare(mc.field_1772)) next.add(d);
          } catch (RuntimeException ignored) {
          }
        }
      next.sort(Comparator.comparingInt(d -> d.state == null ? 1 : 0));
      scene = next;
      age = 0;
      previous = packed;
    } catch (IOException | RuntimeException ignored) {
    }
  }

  public static void draw(class_4587 stack, class_4184 camera) {
    if (scene.isEmpty() || Bridge.state != null && !Bridge.state.preview) return;
    class_310 mc = class_310.method_1551();
    if (world == null || world != mc.field_1687 || peer != mc.method_1562()) return;
    class_243 eye = camera.method_19326();
    class_4597 buffer = mc.method_22940().method_23000();
    for (Display d : scene) {
      double x = d.x - eye.field_1352, y = d.y - eye.field_1351, z = d.z - eye.field_1350;
      if (d.disabled || x * x + y * y + z * z > 96 * 96) continue;
      stack.method_22903();
      try {
        stack.method_22904(x, y, z);
        float yaw = d.faceY ? 180 - camera.method_19330() : -d.yaw;
        float pitch = d.faceX ? -camera.method_19329() : d.pitch;
        if (yaw != 0) stack.method_22907(class_1160.field_20705.method_23214(yaw));
        if (pitch != 0) stack.method_22907(class_1160.field_20703.method_23214(pitch));
        class_1159 pose = stack.method_23760().method_23761();
        pose.method_22672(d.transform);
        int light = d.light < 0 ? class_761.method_23794(world, d.pos) : d.light;
        if (d.state != null) {
          stack.method_23760().method_23762().method_22855(d.normal);
          mc.method_1541().method_3353(d.state, stack, buffer, light, class_4608.field_21444);
        } else drawText(mc, d, pose, buffer, light);
      } catch (RuntimeException ignored) {
        d.disabled = true;
      } finally {
        stack.method_22909();
      }
    }
  }

  private static void drawText(
      class_310 mc, Display d, class_1159 pose, class_4597 buffer, int light) {
    // Display text's 180 degree Y turn and uniform negative scale cancel on X and Z.
    int w = d.maxWidth, h = d.lines.size() * 10;
    pose.method_22672(class_1159.method_24019(.025f, -.025f, .025f));
    pose.method_22672(class_1159.method_24021(1 - w * .5f, -h, 0));
    boolean shadow = (d.flags & 1) != 0, through = (d.flags & 2) != 0;
    int bg = (d.flags & 4) != 0 ? ((int) (mc.field_1690.method_19343(.25f) * 255) << 24) : d.bg;
    if ((bg >>> 24) != 0) {
      if (white == null) {
        class_1011 pixel = new class_1011(1, 1, false);
        pixel.method_4305(0, 0, -1);
        white = mc.method_1531().method_4617("mengxin_decor", new class_1043(pixel));
      }
      class_4588 quad =
          buffer.getBuffer(
              through ? class_1921.method_23030(white) : class_1921.method_23028(white));
      vertex(quad, pose, -1, -1, bg, light);
      vertex(quad, pose, -1, h, bg, light);
      vertex(quad, pose, w, h, bg, light);
      vertex(quad, pose, w, -1, bg, light);
    }
    int color = (d.opacity << 24) | (d.color & 0xffffff);
    if ((d.opacity & 255) < 4) return;
    for (int i = 0; i < d.lines.size(); i++) {
      int gap = w - d.lengths[i];
      float dx = (d.flags & 8) != 0 ? 0 : (d.flags & 16) != 0 ? gap : gap * .5f;
      mc.field_1772.method_22942(
          d.lines.get(i), dx, i * 10, color, shadow, pose, buffer, through, 0, light);
    }
  }

  private static void vertex(class_4588 b, class_1159 pose, float x, float y, int c, int light) {
    b.method_22918(pose, x, y, 0)
        .method_1336((c >> 16) & 255, (c >> 8) & 255, c & 255, c >>> 24)
        .method_22913(.5f, .5f)
        .method_22916(light)
        .method_1344();
  }
}
