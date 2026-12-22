package cn.mengxin.yab.click.mixin;

import cn.mengxin.yab.click.LobbyRay;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_3244.class, remap = false)
public abstract class ClickMixin {
  @Unique private int mxYab$nextClick = Integer.MIN_VALUE;

  @Unique
  private class_3222 mxYab$player() {
    return ((class_3244) (Object) this).field_14140;
  }

  // An attack sends interact-entity then swing. A right click can send several packets.
  // Let native interactions run, and suppress only our own fallback for the same gesture.
  @Unique
  private boolean mxYab$begin(class_3222 p) {
    int tick = p.field_13995.method_3780();
    boolean ready = tick >= mxYab$nextClick;
    if (ready) mxYab$nextClick = tick + 3;
    return ready;
  }

  @Inject(
      method = "method_12062",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/class_2600;method_11073(Lnet/minecraft/class_2596;Lnet/minecraft/class_2547;Lnet/minecraft/class_3218;)V",
              shift = At.Shift.AFTER),
      remap = false)
  private void mxYab$entity(class_2824 packet, CallbackInfo ci) {
    class_3222 p = mxYab$player();
    if (!LobbyRay.active(p) || !mxYab$begin(p)) return;
    class_1297 target = packet.method_12248(p.method_51469());
    if (target instanceof class_8150 hit) {
      // MC 1.20.1 runs its own callback for distances strictly below 6 blocks.
      if (hit.method_5829().method_49271(p.method_33571()) >= 36.0) LobbyRay.click(p, hit);
    } else if (target instanceof class_8113 && p.method_6047().method_7960()) {
      LobbyRay.click(p, null);
    }
  }

  @Inject(
      method = "method_12052",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/class_2600;method_11073(Lnet/minecraft/class_2596;Lnet/minecraft/class_2547;Lnet/minecraft/class_3218;)V",
              shift = At.Shift.AFTER),
      remap = false)
  private void mxYab$swing(class_2879 packet, CallbackInfo ci) {
    class_3222 p = mxYab$player();
    if (packet.method_12512() == class_1268.field_5808 && LobbyRay.active(p) && mxYab$begin(p))
      LobbyRay.click(p, null);
  }

  // Hook after the vanilla sequence acknowledgement. Never consume a held item's use.
  @Inject(
      method = "method_12046",
      at =
          @At(
              value = "INVOKE",
              target = "Lnet/minecraft/class_3244;method_41255(I)V",
              shift = At.Shift.AFTER),
      remap = false,
      cancellable = true)
  private void mxYab$block(class_2885 packet, CallbackInfo ci) {
    class_3222 p = mxYab$player();
    if (LobbyRay.active(p)
        && mxYab$begin(p)
        && packet.method_12546() == class_1268.field_5808
        && p.method_6047().method_7960()
        && LobbyRay.click(p, null)) ci.cancel();
  }

  @Inject(
      method = "method_12065",
      at =
          @At(
              value = "INVOKE",
              target = "Lnet/minecraft/class_3244;method_41255(I)V",
              shift = At.Shift.AFTER),
      remap = false)
  private void mxYab$useItem(class_2886 packet, CallbackInfo ci) {
    class_3222 p = mxYab$player();
    if (LobbyRay.active(p)) mxYab$begin(p);
  }
}
