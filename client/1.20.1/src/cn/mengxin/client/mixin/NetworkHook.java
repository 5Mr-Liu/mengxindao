package cn.mengxin.client.mixin;

import cn.mengxin.client.*;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = class_634.class, remap = false)
public abstract class NetworkHook {
  @Inject(method = "method_11152", at = @At("HEAD"), cancellable = true, remap = false)
  private void mxNetworkHook(class_2658 packet, CallbackInfo ci) {
    if ("mengxin:bingo".equals(packet.method_11456().toString())) {
      class_2540 buf = packet.method_11458();
      try {
        if (buf.readableBytes() > 0 && buf.readableBytes() <= 32766) {
          Bridge.receive(
              (class_634) (Object) this, buf.toString(java.nio.charset.StandardCharsets.UTF_8));
        }
      } finally {
        buf.release();
      }
      ci.cancel();
    }
  }
}
