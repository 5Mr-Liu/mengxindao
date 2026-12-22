package cn.mengxin.scopefix.mixin;

import cn.mengxin.scopefix.ClosedScopes;
import me.jfenn.bingo.common.scope.ScopeManager;
import me.jfenn.bingo.koin.core.scope.Scope;
import me.jfenn.bingo.platform.event.model.ServerEvent;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * YAB 2.9.6: Fabric's stop callback may run before YAB's final world retention check. Only mark a
 * scope retired after the actual Koin close completed. Keep all live-scope lookups, save callbacks
 * and error reporting unchanged.
 */
@Mixin(value = ScopeManager.class, remap = false)
public abstract class ServerScopeLifecycleMixin {
  @Inject(method = "_init_$lambda$0", at = @At("HEAD"), require = 1, allow = 1)
  private static void mx$start(
      ScopeManager owner, ServerEvent event, CallbackInfoReturnable<?> cir) {
    ClosedScopes.starting(event.getServer());
  }

  @Inject(
      method = "_init_$lambda$1",
      at =
          @At(
              value = "INVOKE",
              target = "Lme/jfenn/bingo/koin/core/scope/Scope;close()V",
              shift = At.Shift.AFTER),
      require = 1,
      allow = 1)
  private static void mx$retire(
      ScopeManager owner, ServerEvent event, CallbackInfoReturnable<?> cir) {
    ClosedScopes.closed(event.getServer());
  }

  @Inject(method = "getScope", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
  private void mx$lookup(MinecraftServer server, CallbackInfoReturnable<Scope> cir) {
    // Respect the method's nullable contract. Once retired, never consult
    // a removed Koin registration or schedule a second scope shutdown.
    if (ClosedScopes.isClosed(server)) cir.setReturnValue(null);
  }
}
