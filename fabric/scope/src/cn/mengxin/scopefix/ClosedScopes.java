package cn.mengxin.scopefix;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;

/** State belongs to a server instance. The guard must never keep that server alive. */
public final class ClosedScopes {
  private ClosedScopes() {}

  private static final Set<MinecraftServer> CLOSED =
      Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

  public static void starting(MinecraftServer server) {
    CLOSED.remove(server);
  }

  public static void closed(MinecraftServer server) {
    CLOSED.add(server);
  }

  public static boolean isClosed(MinecraftServer server) {
    return server != null && CLOSED.contains(server);
  }
}
