package cn.mengxin.ui;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** Shared by Duels, SkyWars and TNT Run. Active kits never include a navigation item. */
public final class RoundControls {
  private RoundControls() {}

  private static final NamespacedKey EXIT = new NamespacedKey("mengxin", "round_exit");

  public static void finishWaiting(Player p) {
    p.closeInventory();
    // The last ready countdown would otherwise fade over the first seconds of play.
    p.sendActionBar(Component.empty());
  }

  public static void giveExit(Player p) {
    boolean watching = p.getGameMode() == GameMode.SPECTATOR;
    ItemStack item = new ItemStack(Material.BARRIER);
    var meta = item.getItemMeta();
    meta.setDisplayName(watching ? "§c退出观战" : "§c退出队列 §7(右键)");
    meta.setLore(List.of("§7返回大厅  §f/leave"));
    meta.getPersistentDataContainer().set(EXIT, PersistentDataType.BYTE, (byte) 1);
    item.setItemMeta(meta);
    p.getInventory().setItem(8, item);
    // Vanilla spectator mode replaces the hotbar with the camera selector.
    if (watching) p.sendMessage(button("退出观战", "/leave", NamedTextColor.YELLOW));
  }

  public static boolean isExit(ItemStack item) {
    return item != null
        && item.getType() == Material.BARRIER
        && item.hasItemMeta()
        && item.getItemMeta().getPersistentDataContainer().has(EXIT, PersistentDataType.BYTE);
  }

  private static Component button(String label, String command, NamedTextColor color) {
    return Component.text("[" + label + "]", color)
        .clickEvent(ClickEvent.runCommand(command))
        .hoverEvent(Component.text(command, NamedTextColor.GRAY));
  }

  /** Offer the rematch only once the arena is ready to accept a join. */
  public static void results(Set<UUID> round, String command, String arena) {
    Component message =
        Component.text("场地已重置  ", NamedTextColor.GRAY)
            .append(button("再来一局", "/" + command + " join " + arena, NamedTextColor.GREEN))
            .append(Component.text("  "))
            .append(button("大厅菜单", "/menu", NamedTextColor.AQUA));
    for (UUID id : round) {
      Player p = Bukkit.getPlayer(id);
      if (p != null && !p.isDead() && GameUi.inHub(p) && GameUi.current(p).isEmpty())
        p.sendMessage(message);
    }
  }
}
