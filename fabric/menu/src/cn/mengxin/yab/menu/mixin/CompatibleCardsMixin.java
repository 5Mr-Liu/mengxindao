package cn.mengxin.yab.menu.mixin;

import cn.mengxin.yab.menu.LobbyPolicy;
import java.util.Map;
import me.jfenn.bingo.common.card.filter.ObjectiveFilterList;
import me.jfenn.bingo.common.card.tag.TagData;
import me.jfenn.bingo.common.card.tierlist.TierListConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "me.jfenn.bingo.common.card.CardService", remap = false)
public abstract class CompatibleCardsMixin {
  // A selected preset can persist across rounds and a game may draw new
  // cards after leaving the lobby. Use this server's opt-in tag on all draws.
  @Inject(
      method = "assembleTierList",
      at = @At("RETURN"),
      cancellable = true,
      require = 1,
      allow = 1)
  private void mx$keepCompatibleCards(
      Map<String, TagData> tags,
      ObjectiveFilterList filters,
      CallbackInfoReturnable<TierListConfig> result) {
    TagData cross = tags.get("mx_cross");
    if (cross != null)
      result.setReturnValue(LobbyPolicy.compatible(result.getReturnValue(), cross));
  }
}
