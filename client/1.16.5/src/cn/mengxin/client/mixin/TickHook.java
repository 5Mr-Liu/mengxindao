package cn.mengxin.client.mixin;

import cn.mengxin.client.*;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_310.class, remap = false)
public abstract class TickHook {
  @Inject(method = "method_1574", at = @At("TAIL"), cancellable = false, remap = false)
  private void mxTickHook(CallbackInfo ci) {
    Bridge.tick();
  }
}
