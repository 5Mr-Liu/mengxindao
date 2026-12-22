package cn.mengxin.yab.menuinput;

import net.minecraft.class_2793;
import net.minecraft.class_3244;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rebase the first and last valid positions together, using the vanilla sync routine after the
 * server has applied its own confirmed destination. The hook is inside the accepted-id,
 * pending-position branch only.
 */
@Mixin(value = class_3244.class, remap = false)
public abstract class ArrivalSyncMixin {
  @Inject(
      method = "method_12050",
      at =
          @At(
              value = "INVOKE",
              target = "Lnet/minecraft/class_3222;method_5641(DDDFF)V",
              shift = At.Shift.AFTER),
      require = 1)
  private void mxSyncArrival(class_2793 ack, CallbackInfo ci) {
    ((class_3244) (Object) this).method_14372();
  }
}
