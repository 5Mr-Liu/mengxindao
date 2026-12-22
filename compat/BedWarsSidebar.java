import java.nio.file.*;
import java.util.zip.*;
import org.objectweb.asm.*;

// Title refresh traverses the same HashMap that join/quit events mutate on the server thread.
class BedWarsSidebar {
  public static void main(String[] args) throws Exception {
    int[] changes = {0, 0, 0};
    try (ZipInputStream in = new ZipInputStream(Files.newInputStream(Path.of(args[0])));
        ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(Path.of(args[1])))) {
      for (ZipEntry z; (z = in.getNextEntry()) != null; ) {
        byte[] data = in.readAllBytes();
        if (z.getName().equals("com/andrei1058/bedwars/sidebar/SidebarService.class")) {
          ClassReader r = new ClassReader(data);
          ClassWriter w = new ClassWriter(r, 0);
          r.accept(
              new ClassVisitor(Opcodes.ASM9, w) {
                public MethodVisitor visitMethod(
                    int a, String name, String desc, String sig, String[] ex) {
                  return new MethodVisitor(
                      Opcodes.ASM9, super.visitMethod(a, name, desc, sig, ex)) {
                    public void visitMethodInsn(
                        int op, String owner, String method, String d, boolean iface) {
                      if (owner.equals("org/bukkit/scheduler/BukkitScheduler")
                          && method.equals("runTaskTimerAsynchronously")) {
                        method = "runTaskTimer";
                        changes[0]++;
                      }
                      super.visitMethodInsn(op, owner, method, d, iface);
                    }
                  };
                }
              },
              0);
          data = w.toByteArray();
        }
        // BedWars protects the whole lobby world, including the remote duel arenas.
        // Only skip this listener for arrows marked at source by MengXinPvP.
        if (z.getName().equals("com/andrei1058/bedwars/listeners/EggBridge.class")) {
          ClassReader r = new ClassReader(data);
          ClassWriter w = new ClassWriter(r, ClassWriter.COMPUTE_MAXS);
          r.accept(
              new ClassVisitor(Opcodes.ASM9, w) {
                @Override
                public MethodVisitor visitMethod(
                    int a, String n, String desc, String sig, String[] ex) {
                  MethodVisitor base = super.visitMethod(a, n, desc, sig, ex);
                  if (!n.equals("onLaunch")
                      || !desc.equals("(Lorg/bukkit/event/entity/ProjectileLaunchEvent;)V"))
                    return base;
                  changes[1]++;
                  return new MethodVisitor(Opcodes.ASM9, base) {
                    private void projectile() {
                      super.visitVarInsn(Opcodes.ALOAD, 1);
                      super.visitMethodInsn(
                          Opcodes.INVOKEVIRTUAL,
                          "org/bukkit/event/entity/ProjectileLaunchEvent",
                          "getEntity",
                          "()Lorg/bukkit/entity/Projectile;",
                          false);
                    }

                    @Override
                    public void visitCode() {
                      super.visitCode();
                      Label vanilla = new Label();
                      projectile();
                      super.visitTypeInsn(Opcodes.INSTANCEOF, "org/bukkit/entity/Arrow");
                      super.visitJumpInsn(Opcodes.IFEQ, vanilla);
                      projectile();
                      super.visitLdcInsn("mengxin_pvp_duel_bow");
                      super.visitMethodInsn(
                          Opcodes.INVOKEINTERFACE,
                          "org/bukkit/entity/Projectile",
                          "hasMetadata",
                          "(Ljava/lang/String;)Z",
                          true);
                      super.visitJumpInsn(Opcodes.IFEQ, vanilla);
                      super.visitInsn(Opcodes.RETURN);
                      super.visitLabel(vanilla);
                      super.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
                    }
                  };
                }
              },
              0);
          data = w.toByteArray();
        }
        // Only ReadyRooms starts a countdown. Arena.addPlayer must not start its own
        // party, population or half-full timer before the roster has voted. Preserve
        // the actual configured min and max for every other arena method.
        if (z.getName().equals("com/andrei1058/bedwars/arena/Arena.class")) {
          ClassReader r = new ClassReader(data);
          ClassWriter w = new ClassWriter(r, ClassWriter.COMPUTE_MAXS);
          r.accept(
              new ClassVisitor(Opcodes.ASM9, w) {
                @Override
                public MethodVisitor visitMethod(
                    int a, String n, String desc, String sig, String[] ex) {
                  MethodVisitor base = super.visitMethod(a, n, desc, sig, ex);
                  if (!n.equals("addPlayer") || !desc.equals("(Lorg/bukkit/entity/Player;Z)Z"))
                    return base;
                  return new MethodVisitor(Opcodes.ASM9, base) {
                    @Override
                    public void visitFieldInsn(int op, String owner, String field, String d) {
                      if (op == Opcodes.GETFIELD
                          && owner.equals("com/andrei1058/bedwars/arena/Arena")
                          && field.equals("minPlayers")
                          && d.equals("I")) {
                        super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL, owner, "getMaxPlayers", "()I", false);
                        super.visitInsn(Opcodes.ICONST_1);
                        super.visitInsn(Opcodes.IADD);
                        changes[2]++;
                      } else super.visitFieldInsn(op, owner, field, d);
                    }
                  };
                }
              },
              0);
          data = w.toByteArray();
        }
        ZipEntry e = new ZipEntry(z.getName());
        e.setTime(z.getTime());
        out.putNextEntry(e);
        out.write(data);
        out.closeEntry();
      }
    }
    if (changes[2] != 3) throw new IllegalStateException("Unexpected BedWars join thresholds");
    if (changes[1] != 1) throw new IllegalStateException("Unexpected BedWars EggBridge");
    if (changes[0] != 1) throw new IllegalStateException("Unexpected BedWars SidebarService");
  }
}
