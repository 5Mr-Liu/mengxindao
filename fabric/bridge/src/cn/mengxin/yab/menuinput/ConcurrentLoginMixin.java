package cn.mengxin.yab.menuinput;

import net.minecraft.class_3248;
import net.minecraft.class_5819;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The 1.20.1 login handlers run on different Netty loops but use one shared random source.
 * Serialize only the original nextInt call, not the handshake.
 */
@Mixin(value = class_3248.class, remap = false)
public abstract class ConcurrentLoginMixin {
  @Redirect(
      method = "<init>",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/class_5819;method_43054()I"),
      require = 1)
  private int mxNextLoginInt(class_5819 source) {
    synchronized (source) {
      return source.method_43054();
    }
  }
}
