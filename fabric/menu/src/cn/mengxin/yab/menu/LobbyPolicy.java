package cn.mengxin.yab.menu;

import me.jfenn.bingo.api.BingoApi;
import me.jfenn.bingo.api.data.BingoGameStatus;
import me.jfenn.bingo.common.card.tag.TagData;
import me.jfenn.bingo.common.card.tierlist.TierListConfig;
import me.jfenn.bingo.platform.IPlayerHandle;

public final class LobbyPolicy {
  private LobbyPolicy() {}

  public static boolean canClick(IPlayerHandle player) {
    var config = BingoApi.getConfig();
    if (config == null || !config.isLobbyMode()) return false;
    var game = BingoApi.getGame();
    if (game == null || game.getStatus() != BingoGameStatus.PREGAME) return false;
    if (player == null || player.isSpectator() || !player.isAlive()) return false;
    var world = player.getServerWorld();
    return world != null && "bingo:lobby".equals(world.method_27983().method_29177().toString());
  }

  public static TierListConfig compatible(TierListConfig candidates, TagData cross) {
    // YAB combines positive filters by union. Intersect after its normal
    // tier assembly so item, advancement and overworld presets still work.
    return candidates.filter(entry -> cross.contains(entry.getItem()));
  }
}
