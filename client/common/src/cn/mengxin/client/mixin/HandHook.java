package cn.mengxin.client.mixin;

import cn.mengxin.client.*;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_757.class, remap = false)
public abstract class HandHook {
  @Inject(method = "method_3172", at = @At("HEAD"), cancellable = true, remap = false)
  private void mxHandHook(CallbackInfo ci) {
    if (Bridge.visible()) ci.cancel();
  }
}
