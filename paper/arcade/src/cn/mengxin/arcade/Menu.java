package cn.mengxin.arcade;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;

final class Menu implements InventoryHolder {
  final Inventory inv;
  final Map<Integer, Runnable> actions = new HashMap<>();

  static ItemStack item(Material type, String name, String... hints) {
    var item = new ItemStack(type);
    var m = item.getItemMeta();
    m.setDisplayName(name);
    if (hints.length != 0) m.setLore(List.of(hints));
    m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);
    item.setItemMeta(m);
    return item;
  }

  Menu(int size, String title) {
    inv = Bukkit.createInventory(this, size, title);
    var rim = item(Material.GRAY_STAINED_GLASS_PANE, " ");
    var light = item(Material.CYAN_STAINED_GLASS_PANE, " ");
    for (int i = 0; i < size; i++) {
      if (i % 9 == 0 || i % 9 == 8) inv.setItem(i, rim);
      if ((i < 9 || i >= size - 9) && (i % 9 == 1 || i % 9 == 7)) inv.setItem(i, light);
    }
  }

  void put(int slot, ItemStack it, Runnable task) {
    inv.setItem(slot, it);
    if (task != null) actions.put(slot, task);
  }

  public Inventory getInventory() {
    return inv;
  }

  void show(Player p) {
    p.openInventory(inv);
    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, .45f, 1.4f);
  }
}
