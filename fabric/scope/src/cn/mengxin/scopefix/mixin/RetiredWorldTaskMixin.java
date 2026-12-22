package cn.mengxin.scopefix.mixin;

import cn.mengxin.scopefix.ClosedScopes;
import me.jfenn.bingo.common.WorldDeleter;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * If YAB's own tail callback fired SERVER_STOPPED, stop its stale work before it asks for a closed
 * scope. While the server is live, no behavior changes.
 */
@Mixin(value = WorldDeleter.class, remap = false)
public abstract class RetiredWorldTaskMixin {
  @Inject(
      method = "invoke(Lnet/minecraft/server/MinecraftServer;)V",
      at = @At("HEAD"),
      cancellable = true,
      require = 1,
      allow = 1)
  private void mx$skipRetired(MinecraftServer server, CallbackInfo ci) {
    if (ClosedScopes.isClosed(server)) ci.cancel();
  }
}
