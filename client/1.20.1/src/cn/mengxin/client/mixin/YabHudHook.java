package cn.mengxin.client.mixin;

import cn.mengxin.client.Bridge;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The native renderer remains in charge in single player and on other servers. */
@Pseudo
@Mixin(targets = "me.jfenn.bingo.client.common.hud.BingoHudController", remap = false)
public abstract class YabHudHook {
  @Inject(
      method = {"drawHudCards", "drawHudInfo"},
      at = @At("HEAD"),
      cancellable = true,
      require = 2,
      remap = false)
  private void mxSharedHud(CallbackInfo ci) {
    if (Bridge.inMatch()) ci.cancel();
  }

  // Reserve Y for Xaero when both modules are present. The user can still
  // explicitly bind the native card action in Controls.
  @ModifyConstant(
      method = "<init>",
      constant = @Constant(intValue = 89),
      require = 1,
      allow = 1,
      remap = false)
  private int mxDefaultCardKey(int key) {
    return Bridge.xaero() ? -1 : key;
  }
}
