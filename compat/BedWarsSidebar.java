import java.nio.file.*;
import java.util.zip.*;
import org.objectweb.asm.*;

// Title refresh traverses the same HashMap that join/quit events mutate on the server thread.
class BedWarsSidebar {
  public static void main(String[] args) throws Exception {
    int[] changes = {0, 0, 0, 0, 0};
    try (ZipInputStream in = new ZipInputStream(Files.newInputStream(Path.of(args[0])));
        ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(Path.of(args[1])))) {
      for (ZipEntry z; (z = in.getNextEntry()) != null; ) {
        byte[] data = in.readAllBytes();
        // MultiArena captures the reconnect ticket before AuthMe has logged the player in.
        // Take its normal hub path. MengXinLobby consumes the same ticket after LoginEvent.
        // Leave the ticket, its expiration task and the in-game command rules intact.
        if (z.getName().equals(
            "com/andrei1058/bedwars/listeners/joinhandler/JoinListenerMultiArena.class")) {
          ClassReader r = new ClassReader(data);
          ClassWriter w = new ClassWriter(r, 0);
          r.accept(
              new ClassVisitor(Opcodes.ASM9, w) {
                @Override
                public MethodVisitor visitMethod(
                    int a, String name, String desc, String sig, String[] ex) {
                  MethodVisitor base = super.visitMethod(a, name, desc, sig, ex);
                  if (!name.equals("onJoin") || !desc.equals("(Lorg/bukkit/event/player/PlayerJoinEvent;)V"))
                    return base;
                  return new MethodVisitor(Opcodes.ASM9, base) {
                    @Override
                    public void visitMethodInsn(
                        int op, String owner, String method, String d, boolean iface) {
                      if (op == Opcodes.INVOKESTATIC
                          && owner.equals("com/andrei1058/bedwars/arena/ReJoin")
                          && method.equals("getPlayer")
                          && d.equals("(Lorg/bukkit/entity/Player;)L" + owner + ";")) {
                        super.visitInsn(Opcodes.POP);
                        super.visitInsn(Opcodes.ACONST_NULL);
                        changes[3]++;
                      } else super.visitMethodInsn(op, owner, method, d, iface);
                    }
                  };
                }
              },
              0);
          data = w.toByteArray();
        }
        if (z.getName().equals("com/andrei1058/bedwars/sidebar/SidebarService.class")) {
          ClassReader r = new ClassReader(data);
          ClassWriter w = new ClassWriter(r, 0);
          r.accept(
              new ClassVisitor(Opcodes.ASM9, w) {
                public MethodVisitor visitMethod(
                    int a, String name, String desc, String sig, String[] ex) {
                  return new MethodVisitor(
                      Opcodes.ASM9, super.visitMethod(a, name, desc, sig, ex)) {
                    @Override
                    public void visitCode() {
                      super.visitCode();
                      // BedWars fires its rejoin event before restoring team membership.
                      // The lobby repeats the tab refresh once the rejoin has succeeded.
                      String arena = "com/andrei1058/bedwars/api/arena/IArena";
                      if (!name.equals("handleReJoin")
                          || !desc.equals("(L" + arena + ";Lorg/bukkit/entity/Player;)V")) return;
                      Label assigned = new Label();
                      super.visitVarInsn(Opcodes.ALOAD, 1);
                      super.visitVarInsn(Opcodes.ALOAD, 2);
                      super.visitMethodInsn(
                          Opcodes.INVOKEINTERFACE,
                          arena,
                          "getTeam",
                          "(Lorg/bukkit/entity/Player;)Lcom/andrei1058/bedwars/api/arena/team/ITeam;",
                          true);
                      super.visitJumpInsn(Opcodes.IFNONNULL, assigned);
                      super.visitInsn(Opcodes.RETURN);
                      super.visitLabel(assigned);
                      super.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
                      changes[4]++;
                    }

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
    if (changes[4] != 1) throw new IllegalStateException("Unexpected BedWars tab refresh");
    if (changes[3] != 1) throw new IllegalStateException("Unexpected BedWars reconnect handler");
    if (changes[2] != 3) throw new IllegalStateException("Unexpected BedWars join thresholds");
    if (changes[1] != 1) throw new IllegalStateException("Unexpected BedWars EggBridge");
    if (changes[0] != 1) throw new IllegalStateException("Unexpected BedWars SidebarService");
  }
}
