package cn.mengxin.yab.menuinput;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.nio.file.Path;
import kotlin.jvm.functions.Function1;
import me.jfenn.bingo.common.config.TrackedFileService;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Resource and tag workers update the same files.json via a read/modify/write sequence. Serialize
 * the entire operation, including exceptional returns.
 */
@Mixin(value = TrackedFileService.class, remap = false)
public abstract class ResourceIndexMixin {
  @WrapMethod(
      method =
          "readFileOrResource(Ljava/nio/file/Path;Ljava/lang/Object;Lkotlin/jvm/functions/Function1;Lkotlin/jvm/functions/Function1;)Lme/jfenn/bingo/common/config/TrackedFileService$Result;")
  private TrackedFileService.Result<?> mxIndex(
      Path path,
      Object fallback,
      Function1<?, ?> encode,
      Function1<?, ?> decode,
      Operation<TrackedFileService.Result<?>> original) {
    synchronized (TrackedFileService.class) {
      return original.call(path, fallback, encode, decode);
    }
  }
}
