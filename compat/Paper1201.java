import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
import org.objectweb.asm.*;

// The automated crafter is absent in 1.20.1. Keep both player crafting listeners.
public class Paper1201 {
  public static void main(String[] args) throws Exception {
    String path =
        "com/iridium/iridiumskyblock/dependencies/iridiumteams/listeners/PlayerCraftListener.class";
    int[] n = {0};
    String manager = "com/iridium/iridiumskyblock/managers/IslandManager.class";
    try (ZipInputStream in = new ZipInputStream(Files.newInputStream(Path.of(args[0])));
        ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(Path.of(args[1])))) {
      for (ZipEntry z; (z = in.getNextEntry()) != null; ) {
        byte[] bytes = in.readAllBytes();
        if (z.getName().equals(path) || z.getName().equals(manager)) {
          ClassReader r = new ClassReader(bytes);
          ClassWriter w = new ClassWriter(r, 0);
          r.accept(
              new ClassVisitor(Opcodes.ASM9, w) {
                public MethodVisitor visitMethod(
                    int access, String name, String desc, String sig, String[] ex) {
                  if (name.equals("onCrafterCraft")
                      && desc.equals("(Lorg/bukkit/event/block/CrafterCraftEvent;)V")) {
                    n[0]++;
                    return null;
                  }
                  if (name.equals("deleteIslandBlocks")
                      && desc.equals(
                          "(Lcom/iridium/iridiumskyblock/database/Island;Lorg/bukkit/World;)Ljava/util/concurrent/CompletableFuture;")) {
                    MethodVisitor m = super.visitMethod(access, name, desc, sig, ex);
                    m.visitCode();
                    m.visitVarInsn(Opcodes.ALOAD, 1);
                    m.visitVarInsn(Opcodes.ALOAD, 2);
                    m.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        "cn/mengxin/compat/IslandCleanup",
                        "clear",
                        desc,
                        false);
                    m.visitInsn(Opcodes.ARETURN);
                    m.visitMaxs(2, 3);
                    m.visitEnd();
                    n[0] += 10;
                    return null;
                  }
                  return super.visitMethod(access, name, desc, sig, ex);
                }
              },
              0);
          bytes = w.toByteArray();
        }
        ZipEntry entry = new ZipEntry(z.getName());
        entry.setTime(z.getTime());
        out.putNextEntry(entry);
        out.write(bytes);
        out.closeEntry();
      }
      out.putNextEntry(new ZipEntry("cn/mengxin/compat/IslandCleanup.class"));
      out.write(Files.readAllBytes(Path.of(args[2])));
      out.closeEntry();
    }
    if (n[0] != 11) throw new IllegalArgumentException("Unexpected crafting listener");
  }
}
