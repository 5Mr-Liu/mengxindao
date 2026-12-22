package cn.mengxin.client;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import javax.imageio.ImageIO;
import net.minecraft.*;
import org.lwjgl.opengl.GL11;

/** Textures are composed only at screen open or when changing the aspect ratio. */
final class Style {

  private static final java.util.Map<String, BufferedImage> art = new java.util.HashMap<>();
  private static com.google.gson.JsonObject strings;
  private static boolean checked;

  static boolean available() {
    if (checked) return strings != null;
    checked = true;
    File file =
        net.fabricmc.loader.api.FabricLoader.getInstance()
            .getConfigDir()
            .resolve("mengxin-bingo/bingo-2.9.6+mc1.20.1.jar")
            .toFile();
    if (Bridge.nativeYab)
      file =
          net.fabricmc.loader.api.FabricLoader.getInstance()
              .getGameDir()
              .resolve("mods/bingo-2.9.6+mc1.20.1.jar")
              .toFile();
    try {
      java.security.MessageDigest hash = java.security.MessageDigest.getInstance("SHA-256");
      try (InputStream in = new FileInputStream(file)) {
        byte[] b = new byte[65536];
        int n;
        while ((n = in.read(b)) != -1) hash.update(b, 0, n);
      }
      if (!new java.math.BigInteger(1, hash.digest())
          .toString(16)
          .equals("ccf799626f6464a387631da142c8591adf4380dbeb8a0add3ed25c2b1e4377a4"))
        throw new IOException("YAB package checksum mismatch");
      // Only resource data is accessed. The upstream mod stays off the class path.
      try (java.util.zip.ZipFile pack = new java.util.zip.ZipFile(file)) {
        for (String key :
            new String[] {
              "card_yellow",
              "card_aqua",
              "card_red",
              "card_blue",
              "card_green",
              "card_orange",
              "card_pink",
              "card_gray",
              "game_sidebar_background",
              "button_game_continue",
              "button_game_continue_focused",
              "button_game_continue_inactive",
              "button_game_generic",
              "button_game_generic_focused",
              "game_container",
              "message_check",
              "message_leading",
              "image_frame_advancement",
              "image_hidden",
              "tooltip"
            }) {
          try (InputStream in =
              pack.getInputStream(
                  pack.getEntry("assets/minecraft/textures/gui/sprites/bingo/" + key + ".png"))) {
            art.put(key, ImageIO.read(in));
          }
        }
        try (Reader reader =
            new InputStreamReader(
                pack.getInputStream(
                    pack.getEntry("assets/yet-another-minecraft-bingo/lang/zh_cn.json")),
                "UTF-8")) {
          strings = Bridge.JSON.fromJson(reader, com.google.gson.JsonObject.class);
        }
      }
      System.out.println("[MengXin] Loaded Yet Another Bingo 2.9.6 textures and zh_cn");
    } catch (Exception e) {
      System.err.println("[MengXin] Using server inventory UI. " + e.getMessage());
    }
    return strings != null;
  }

  static String tr(String key) {
    return strings.get("bingo." + key).getAsString();
  }

  static class_2960 sprite(String key) {
    return upload(art.get(key), key);
  }

  static class_2960 upload(BufferedImage src, String id) {
    int w = src.getWidth(), h = src.getHeight();
    class_1011 n = new class_1011(w, h, false);
    for (int y = 0; y < h; y++)
      for (int x = 0; x < w; x++) {
        int c = src.getRGB(x, y);
        n.method_4305(x, y, (c & 0xff00ff00) | ((c & 255) << 16) | ((c >> 16) & 255));
      }
    class_2960 key = new class_2960("mengxin", "bingo/" + id);
    class_310.method_1551().method_1531().method_4616(key, new class_1043(n));
    return key;
  }

  static BufferedImage world(int w, int h, int nh) {
    int nw = 192;
    BufferedImage photo = new BufferedImage(nw, nh, 1);
    if (w < 1 || h < 1 || ((long) w) * h > 34000000) return photo;
    long address = org.lwjgl.system.MemoryUtil.nmemAllocChecked((long) w * h * 4);
    try {
      ByteBuffer data = org.lwjgl.system.MemoryUtil.memByteBuffer(address, w * h * 4);
      GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, data);
      for (int y = 0; y < nh; y++)
        for (int x = 0; x < nw; x++) {
          int r = 0, g = 0, b = 0;
          for (int dy = 1; dy < 10; dy += 3)
            for (int dx = 1; dx < 10; dx += 3) {
              int i =
                  4 * ((h - 1 - (y * 10 + dy) * h / (nh * 10)) * w + (x * 10 + dx) * w / (nw * 10));
              r += data.get(i) & 255;
              g += data.get(i + 1) & 255;
              b += data.get(i + 2) & 255;
            }
          photo.setRGB(x, y, ((r / 9) << 16) | ((g / 9) << 8) | (b / 9));
        }
    } finally {
      org.lwjgl.system.MemoryUtil.nmemFree(address);
    }
    return photo;
  }

  static class_2960 scene(int h, int w, int height) {
    BufferedImage img = new BufferedImage(1920, h, 1);
    Graphics2D g = img.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(world(w, height, h / 10), 0, 0, 1920, h, null);

    g.setColor(new Color(0x46364256, true));
    g.fillRect(0, 0, 1920, h);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
    BufferedImage bg = art.get("game_sidebar_background");
    g.drawImage(bg, 1259, 0, 1277, h, 0, 0, 6, 128, null);
    for (int x = 1277; x < 1910; x += 6) g.drawImage(bg, x, 0, x + 6, h, 6, 0, 8, 128, null);
    g.drawImage(bg, 1901, 0, 1920, h, 122, 0, 128, 128, null);
    BufferedImage header = art.get("game_container");
    g.drawImage(header, 1296, 32, 1888, 80, 0, 0, 200, 16, null);
    g.drawImage(header, 1296, 80, 1888, 143, 0, 16, 200, 24, null);
    g.drawImage(header, 1296, 143, 1888, 191, 0, 24, 200, 40, null);
    g.setColor(new Color(0xd6000000, true));
    g.fillRect(1888, 0, 16, h - 306);
    g.dispose();
    return upload(img, "scene");
  }
}
