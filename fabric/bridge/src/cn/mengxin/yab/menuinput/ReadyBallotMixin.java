package cn.mengxin.yab.menuinput;

import java.time.Duration;
import java.util.*;
import me.jfenn.bingo.common.ready.ReadyTimerState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.*;

/**
 * Keep YAB's team and spectator filtering and its ready command. A partial ballot has no deadline,
 * even when the default timer would have expired.
 */
@Mixin(value = ReadyTimerState.class, remap = false)
public abstract class ReadyBallotMixin {
  @Shadow private List<UUID> totalPlayers;
  @Shadow @Final private Set<UUID> readyPlayers;
  @Unique private Set<UUID> mxRoster = Set.of();
  @Unique private long mxStart;

  @Inject(method = "updatePlayers", at = @At("RETURN"), remap = false)
  private void mxPlayers(CallbackInfo ci) {
    Set<UUID> next = Set.copyOf(totalPlayers);
    if (!next.containsAll(mxRoster)) readyPlayers.clear();
    if (!next.equals(mxRoster)) mxStart = 0;
    mxRoster = next;
  }

  @Inject(method = "setReady", at = @At("RETURN"), remap = false)
  private void mxChange(UUID id, boolean yes, CallbackInfo ci) {
    if (!yes) mxStart = 0;
  }

  @Inject(method = "reset", at = @At("RETURN"), remap = false)
  private void mxReset(CallbackInfo ci) {
    mxStart = 0;
    mxRoster = Set.of();
  }

  @Inject(method = "remainingTime", at = @At("HEAD"), cancellable = true, remap = false)
  private void mxRemaining(CallbackInfoReturnable<Duration> cir) {
    ReadyTimerState self = (ReadyTimerState) (Object) this;
    if (!self.isRunning()) {
      mxStart = 0;
      return;
    }
    if (totalPlayers == null
        || totalPlayers.size() < 2
        || !readyPlayers.containsAll(totalPlayers)) {
      mxStart = 0;
      cir.setReturnValue(self.totalTime());
      return;
    }
    long now = System.nanoTime();
    if (mxStart == 0) mxStart = now;
    cir.setReturnValue(Duration.ofNanos(Math.max(0L, 5000000000L - (now - mxStart))));
  }
}
