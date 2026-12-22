package cn.mengxin.yab.menuinput;

import cn.mengxin.yab.YabBridge;
import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla discards spectator clicks. Forward only navigation on our read-only screen. This point is
 * after the thread hop and window-id comparison. Vanilla still re-syncs the screen.
 */
@Mixin(value = class_3244.class, remap = false)
public abstract class SpectatorMenuMixin {
  @Inject(
      method = "method_12076",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/class_3222;method_7325()Z"),
      remap = false)
  private void mxRooms$view(class_2813 packet, CallbackInfo ci) {
    var p = ((class_3244) (Object) this).field_14140;
    if (p.method_7325()) YabBridge.viewerClick(p, packet);
  }
}
