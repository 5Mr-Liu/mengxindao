package cn.mengxin.client.mixin;

import cn.mengxin.client.Bridge;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_759.class, remap = false)
public abstract class MapHook {
  @Inject(method = "method_3228", at = @At("HEAD"), cancellable = true, remap = false)
  private void mxCard(
      class_742 player,
      float delta,
      float pitch,
      class_1268 hand,
      float swing,
      class_1799 stack,
      float equip,
      class_4587 matrices,
      class_4597 context,
      int light,
      CallbackInfo ci) {
    if (Bridge.hud()
        && hand == class_1268.field_5810
        && stack.method_7909() == class_1802.field_8204) ci.cancel();
  }
}
