package cn.mengxin.yab.menu.mixin;

import cn.mengxin.yab.menu.LobbyPolicy;
import me.jfenn.bingo.integrations.permissions.IPermissionsApi;
import me.jfenn.bingo.platform.IPlayerHandle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "me.jfenn.bingo.common.menu.ButtonKt", remap = false)
public abstract class LobbyButtonsMixin {
  // Only the menu's default click predicate. Keep explicit predicates,
  // command checks, global permission lookups and OP levels unchanged.
  @Inject(
      method = "registerButtonInteraction$lambda$0",
      at = @At("RETURN"),
      cancellable = true,
      require = 1,
      allow = 1)
  private static void mx$allowLobbyButton(
      IPermissionsApi permissions, IPlayerHandle player, CallbackInfoReturnable<Boolean> result) {
    if (!result.getReturnValueZ() && LobbyPolicy.canClick(player)) result.setReturnValue(true);
  }
}
