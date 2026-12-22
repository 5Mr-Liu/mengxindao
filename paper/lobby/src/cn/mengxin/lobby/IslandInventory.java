package cn.mengxin.lobby;

import java.util.*;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.*;

// Keep survival gear inside the player's normal save. An island visit moves, never copies, the bag.
final class IslandInventory implements Listener {
  private final MengXinLobby plugin;
  private final NamespacedKey key;
  private final Set<UUID> active = new HashSet<>();

  IslandInventory(MengXinLobby plugin) {
    this.plugin = plugin;
    key = new NamespacedKey(plugin, "island_inventory");
  }

  static boolean island(World w) {
    return w != null
        && Set.of("iridiumskyblock", "iridiumskyblock_nether", "iridiumskyblock_the_end")
            .contains(w.getName().toLowerCase(Locale.ROOT));
  }

  private void store(Player p) {
    if (!active.contains(p.getUniqueId())) return;
    YamlConfiguration data = new YamlConfiguration();
    ItemStack[] bag = p.getInventory().getContents();
    for (int i = 0; i < bag.length; i++)
      if (bag[i] != null && !bag[i].getType().isAir()) data.set("slot" + i, bag[i]);
    data.set("total", p.getTotalExperience());
    data.set("level", p.getLevel());
    data.set("xp", p.getExp());
    p.getPersistentDataContainer().set(key, PersistentDataType.STRING, data.saveToString());
    p.getInventory().clear();
    p.setExp(0);
    p.setLevel(0);
    p.setTotalExperience(0);
    active.remove(p.getUniqueId());
  }

  private void enter(Player p) {
    if (!island(p.getWorld())
        || active.contains(p.getUniqueId())
        || !fr.xephi.authme.api.v3.AuthMeApi.getInstance().isAuthenticated(p)) return;
    String saved = p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    YamlConfiguration data = new YamlConfiguration();
    try {
      if (saved != null) data.loadFromString(saved);
      ItemStack[] contents = new ItemStack[p.getInventory().getContents().length];
      for (int i = 0; i < contents.length; i++) contents[i] = data.getItemStack("slot" + i);
      if (p.getGameMode() == GameMode.ADVENTURE) p.setGameMode(GameMode.SURVIVAL);
      p.getInventory().setContents(contents);
      p.setTotalExperience(data.getInt("total"));
      p.setLevel(data.getInt("level"));
      p.setExp((float) data.getDouble("xp"));
      active.add(p.getUniqueId());
      p.getPersistentDataContainer().remove(key);
      p.sendMessage("§a空岛背包已启用。输入 §e/lobby §a可保存背包并返回大厅。");
    } catch (Exception ex) {
      plugin
          .getLogger()
          .severe("Unable to load island inventory for " + p.getUniqueId() + " " + ex);
      p.kickPlayer("空岛背包读取异常，原存档已保留，请联系管理员。");
    }
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void change(PlayerChangedWorldEvent event) {
    Player p = event.getPlayer();
    if (island(p.getWorld())) enter(p);
    else store(p);
  }

  @EventHandler(priority = EventPriority.LOWEST)
  public void quit(PlayerQuitEvent e) {
    store(e.getPlayer());
  }

  @EventHandler(priority = EventPriority.MONITOR)
  public void login(fr.xephi.authme.events.LoginEvent e) {
    Bukkit.getScheduler()
        .runTaskLater(
            plugin,
            () -> {
              if (e.getPlayer().isOnline()) enter(e.getPlayer());
            },
            4L);
  }

  void close() {
    for (Player p : Bukkit.getOnlinePlayers()) store(p);
  }

  boolean home(Player p) {
    if (!island(p.getWorld())) return false;
    if (!active.contains(p.getUniqueId())) return true;
    World lobby = Bukkit.getWorld(plugin.getConfig().getString("lobby-world", "world"));
    if (lobby != null) p.teleport(new Location(lobby, 0.5, 100.0625, 0.5));
    return true;
  }

  @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
  public void commands(PlayerCommandPreprocessEvent e) {
    Player p = e.getPlayer();
    String cmd =
        e.getMessage()
            .substring(1)
            .trim()
            .toLowerCase(Locale.ROOT)
            .split("\\s+", 2)[0]
            .replaceFirst("^.*:", "");
    if (island(p.getWorld())) {
      if (Set.of("lobby", "hub", "spawn", "leave").contains(cmd)) {
        e.setCancelled(true);
        home(p);
        return;
      }
      if (Set.of(
              "menu",
              "cd",
              "mengxin",
              "pvp",
              "mxpvp",
              "mxdul",
              "bw",
              "bedwars",
              "sw",
              "mxsw",
              "skywars",
              "bingo",
              "mg",
              "mxbingo",
              "hg",
              "hungergames",
              "tntrun",
              "mxrun",
              "mxtnt")
          .contains(cmd)) {
        e.setCancelled(true);
        p.sendMessage("§e请先用 /lobby 保存空岛背包并回大厅。");
      }
    } else if ((cmd.equals("is") || cmd.equals("island")) && !plugin.inLobby(p)) {
      e.setCancelled(true);
      p.sendMessage("§e请先退出对局，再进入空岛。");
    }
  }
}
