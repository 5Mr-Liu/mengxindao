package cn.mengxin.lobby;

import cn.mengxin.ui.GameUi;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;

/** A read-only view of the games' own scores. Holder identity protects other chests. */
final class LobbyRanks implements Listener {
  private final MengXinLobby plugin;

  private record Game(String key, String title, Material icon, int slot, String menu) {}

  private static final List<Game> GAMES =
      List.of(
          new Game("bw", "起床战争", Material.RED_BED, 1, "mengxin_bw"),
          new Game("sw", "空岛战争", Material.GRASS_BLOCK, 2, "mengxin_sw"),
          new Game("bingo", "宾果", Material.MAP, 4, "mengxin_bingo"),
          new Game("pvp", "决斗场", Material.DIAMOND_SWORD, 6, "mengxin_pvp"),
          new Game("tnt", "天坑", Material.TNT, 7, "mengxin_tr"));
  private static final int[] POS = {13, 21, 23, 28, 29, 30, 31, 32, 33, 34};

  private static final class Page implements InventoryHolder {
    final Game game;
    final Inventory inventory;

    Page(Game game) {
      this.game = game;
      inventory = Bukkit.createInventory(this, 45, GameUi.color("&8胜场榜  &6◆  &8" + game.title));
    }

    @Override
    public Inventory getInventory() {
      return inventory;
    }
  }

  LobbyRanks(MengXinLobby plugin) {
    this.plugin = plugin;
  }

  private static ItemStack item(Material type, String title, String... text) {
    var it = new ItemStack(type);
    var meta = it.getItemMeta();
    meta.setDisplayName(GameUi.color(title));
    meta.setLore(Arrays.stream(text).map(GameUi::color).toList());
    meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
    it.setItemMeta(meta);
    return it;
  }

  private static ItemStack score(Game game, Material mat, String label, MengXinPapi.Row row) {
    if (row == null) return item(mat, label, "&7尚无对局记录");
    List<String> text = new ArrayList<>();
    text.add("&7胜场  &e" + row.wins() + "   &7参赛  &f" + row.games());
    if (game.key.equals("bw")) {
      text.add("&7总击杀  &f" + row.kills() + "   &7最终击杀  &b" + row.finals());
      text.add("&7破床  &f" + row.beds());
    } else {
      text.add("&7最佳连胜  &a" + row.streak());
      if (game.key.equals("pvp") || game.key.equals("sw")) text.add("&7击杀  &f" + row.kills());
    }
    return item(mat, label, text.toArray(String[]::new));
  }

  void open(Player p, String key) {
    if (!plugin.mayUse(p)) return;
    if (plugin.getPapi() == null) {
      p.sendMessage("§e排行榜暂时无法读取。");
      return;
    }
    var current = GAMES.stream().filter(g -> g.key.equals(key)).findFirst().orElse(GAMES.get(0));
    var page = new Page(current);
    var board = page.inventory;
    for (var g : GAMES) {
      boolean active = current == g;
      board.setItem(
          g.slot,
          item(g.icon, (active ? "&6&l◆ " : "&f") + g.title, active ? "&a正在查看" : "&e点击查看胜场榜"));
    }
    for (int slot : new int[] {0, 3, 5, 8, 9, 17, 18, 26, 27, 35, 37, 39, 41, 43})
      board.setItem(slot, item(Material.GRAY_STAINED_GLASS_PANE, " "));
    var rows = plugin.getPapi().top(current.key);
    for (int i = 0; i < rows.size() && i < POS.length; i++) {
      var row = rows.get(i);
      Material type =
          switch (i) {
            case 0 -> Material.GOLD_BLOCK;
            case 1 -> Material.IRON_BLOCK;
            case 2 -> Material.BRICKS;
            default -> Material.PLAYER_HEAD;
          };
      String color =
          switch (i) {
            case 0 -> "&6&l";
            case 1 -> "&f&l";
            case 2 -> "&e&l";
            default -> "&7";
          };
      board.setItem(POS[i], score(current, type, color + "#" + (i + 1) + "  &f" + row.name(), row));
    }
    if (rows.isEmpty())
      board.setItem(13, item(Material.GOLD_BLOCK, "&6首席虚位以待", "&7完成对局后，这里会显示胜场排名。"));
    board.setItem(36, item(Material.ARROW, "&f返回游戏大厅"));
    board.setItem(38, item(Material.CLOCK, "&a刷新排名", "&7先按胜场，再按击杀排序。", "&7刚结束的比赛稍后计入。"));
    board.setItem(
        40,
        score(
            current,
            Material.NAME_TAG,
            "&b我的战绩  &f" + p.getName(),
            plugin.getPapi().player(current.key, p)));
    board.setItem(42, item(Material.COMPASS, "&e前往" + current.title, "&7打开选图和玩法菜单"));
    board.setItem(44, item(Material.BARRIER, "&c关闭"));
    p.openInventory(board);
  }

  @EventHandler
  public void drag(InventoryDragEvent e) {
    if (e.getView().getTopInventory().getHolder() instanceof Page) e.setCancelled(true);
  }

  @EventHandler
  public void choose(InventoryClickEvent e) {
    if (!(e.getView().getTopInventory().getHolder() instanceof Page page)) return;
    e.setCancelled(true);
    if (!(e.getWhoClicked() instanceof Player p) || !e.isLeftClick() && !e.isRightClick()) return;
    int slot = e.getRawSlot();
    if (slot < 0 || slot >= 45) return;
    Bukkit.getScheduler()
        .runTask(
            plugin,
            () -> {
              if (!plugin.mayUse(p) || p.getOpenInventory().getTopInventory().getHolder() != page)
                return;
              String mode = slot == 38 ? page.game.key : null;
              for (var game : GAMES) if (game.slot == slot) mode = game.key;
              if (mode != null) open(p, mode);
              else if (slot == 36 || slot == 42) {
                p.closeInventory();
                plugin.openLobbyMenu(p, slot == 36 ? "mengxin_main" : page.game.menu);
              } else if (slot == 44) p.closeInventory();
              else return;
              p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, .44f, 1.22f);
            });
  }
}
