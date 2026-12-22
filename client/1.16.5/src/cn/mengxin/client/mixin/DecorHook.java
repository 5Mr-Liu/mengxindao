package cn.mengxin.client.mixin;

import cn.mengxin.client.Decor;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_761.class, remap = false)
public abstract class DecorHook {
  // Submit alongside world entities, before the vanilla entity buffers are flushed.
  @Inject(
      method = "method_22710",
      at =
          @At(
              value = "INVOKE",
              ordinal = 0,
              target =
                  "Lnet/minecraft/class_4597$class_4598;method_22994(Lnet/minecraft/class_1921;)V"),
      remap = false)
  private void mengxin$decor(
      class_4587 stack,
      float delta,
      long limit,
      boolean outline,
      class_4184 camera,
      class_757 renderer,
      class_765 light,
      class_1159 projection,
      CallbackInfo ci) {
    Decor.draw(stack, camera);
  }
}
