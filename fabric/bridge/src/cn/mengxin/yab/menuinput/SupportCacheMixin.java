package cn.mengxin.yab.menuinput;

import java.util.Optional;
import net.minecraft.class_1297;
import net.minecraft.class_2338;
import net.minecraft.class_3222;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A portal/room transfer can leave the supporting block at coordinates in the previous world. Never
 * look that block up in the new dimension.
 */
@Mixin(value = class_1297.class, remap = false)
public abstract class SupportCacheMixin {
  @Inject(method = "method_43258(F)Lnet/minecraft/class_2338;", at = @At("HEAD"), require = 1)
  private void mxForgetDistantSupport(float offset, CallbackInfoReturnable<class_2338> ci) {
    if (!((Object) this instanceof class_3222 p)) return;
    var old = p.field_44784.orElse(null);
    if (old != null
        && (Math.abs(old.method_10263() + 0.5 - p.method_23317()) > 3.0
            || Math.abs(old.method_10260() + 0.5 - p.method_23321()) > 3.0))
      p.field_44784 = Optional.empty();
  }
}
