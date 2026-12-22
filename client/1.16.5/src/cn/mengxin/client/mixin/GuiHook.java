package cn.mengxin.client.mixin;

import cn.mengxin.client.*;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_329.class, remap = false)
public abstract class GuiHook {
  @Inject(method = "method_1753", at = @At("HEAD"), cancellable = true, remap = false)
  private void mxGuiHook(CallbackInfo ci) {
    if (Bridge.visible()) ci.cancel();
  }

  @Inject(method = "method_1757", at = @At("HEAD"), cancellable = true, remap = false)
  private void mxBoard(CallbackInfo ci) {
    if (Bridge.hideSidebar()) ci.cancel();
  }

  @Inject(method = "method_1753", at = @At("TAIL"), remap = false)
  private void mxHud(class_4587 gui, float partial, CallbackInfo ci) {
    Bridge.draw(gui);
  }
}
