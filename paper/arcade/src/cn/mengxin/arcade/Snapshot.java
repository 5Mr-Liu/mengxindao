package cn.mengxin.arcade;

import java.io.*;
import java.nio.file.*;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

final class Snapshot {
  private static Path path(Arcade a, Player p) {
    return a.getDataFolder().toPath().resolve("return").resolve(p.getUniqueId() + ".yml");
  }

  static Location hub() {
    return new Location(Bukkit.getWorld("world"), .5, 100.1, -.35, 0, -2);
  }

  static void clear(Player p) {
    p.closeInventory();
    p.setItemOnCursor(null);
    p.getInventory().clear();
    p.getActivePotionEffects().forEach(effect -> p.removePotionEffect(effect.getType()));
    p.setFireTicks(0);
    p.setFallDistance(0);
    p.setGlowing(false);
    p.setGameMode(GameMode.ADVENTURE);
    p.setFlying(false);
    p.setAllowFlight(false);
    p.setHealth(p.getMaxHealth());
    p.setFoodLevel(20);
    p.setSaturation(10);
    p.setLevel(0);
    p.setExp(0);
    p.setWalkSpeed(.2f);
    p.setNoDamageTicks(0);
  }

  static boolean capture(Arcade a, Player p) {
    p.closeInventory();
    Path target = path(a, p);
    if (Files.exists(target) || p.getItemOnCursor().getType() != Material.AIR) return false;
    var s = new YamlConfiguration();
    int i = 0;
    for (var it : p.getInventory().getContents()) s.set("item." + (i++), it);
    s.set("hand", p.getInventory().getHeldItemSlot());
    s.set("health", p.getHealth());
    s.set("food", p.getFoodLevel());
    s.set("sat", p.getSaturation());
    s.set("mode", p.getGameMode().name());
    s.set("effects", java.util.List.copyOf(p.getActivePotionEffects()));
    s.set("flight", p.getAllowFlight());
    s.set("flying", p.isFlying());
    s.set("walk", p.getWalkSpeed());
    s.set("level", p.getLevel());
    s.set("xp", p.getExp());
    s.set("glow", p.isGlowing());
    try {
      Files.createDirectories(target.getParent());
      File tmp = target.resolveSibling(target.getFileName() + ".part").toFile();
      s.save(tmp);
      Files.move(tmp.toPath(), target, StandardCopyOption.ATOMIC_MOVE);
      return true;
    } catch (IOException ex) {
      a.getLogger().severe("Could not save inventory: " + ex);
      return false;
    }
  }

  static boolean restore(Arcade a, Player p) {
    Path target = path(a, p);
    if (!Files.isRegularFile(target)) return false;
    try {
      var s = new YamlConfiguration();
      s.load(target.toFile());
      var mode = GameMode.valueOf(s.getString("mode"));
      var items = new ItemStack[p.getInventory().getContents().length];
      for (int i = 0; i < items.length; i++) items[i] = s.getItemStack("item." + i);
      clear(p);
      p.setGameMode(mode);
      p.getInventory().setContents(items);
      p.getInventory().setHeldItemSlot(s.getInt("hand"));
      for (Object effect : s.getList("effects", java.util.List.of()))
        p.addPotionEffect((PotionEffect) effect);
      p.setHealth(Math.min(p.getMaxHealth(), s.getDouble("health")));
      p.setFoodLevel(s.getInt("food"));
      p.setSaturation((float) s.getDouble("sat"));
      p.setAllowFlight(s.getBoolean("flight"));
      p.setFlying(s.getBoolean("flying"));
      p.setWalkSpeed((float) s.getDouble("walk"));
      p.setGlowing(s.getBoolean("glow"));
      p.setLevel(s.getInt("level"));
      p.setExp((float) s.getDouble("xp"));
      Files.delete(target);
      return true;
    } catch (Exception e) {
      a.getLogger().log(java.util.logging.Level.SEVERE, "Preserved return file " + target, e);
      return false;
    }
  }
}
