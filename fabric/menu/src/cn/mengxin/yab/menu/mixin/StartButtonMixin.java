package cn.mengxin.yab.menu.mixin;

import cn.mengxin.yab.menu.LobbyPolicy;
import me.jfenn.bingo.platform.IPlayerHandle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "me.jfenn.bingo.common.menu.MenuPageKt", remap = false)
public abstract class StartButtonMixin {
  // Crouch-click in YAB bypasses the missing-team check. Keep that shortcut
  // for operators only. An ordinary crouch-click follows the normal path.
  @Redirect(
      method = "createRootPage$lambda$0$1",
      require = 1,
      allow = 1,
      at = @At(value = "INVOKE", target = "Lme/jfenn/bingo/platform/IPlayerHandle;isSneaking()Z"))
  private static boolean mx$forceStart(IPlayerHandle player) {
    return player.isSneaking() && (!LobbyPolicy.canClick(player) || player.hasPermissionLevel(2));
  }
}
