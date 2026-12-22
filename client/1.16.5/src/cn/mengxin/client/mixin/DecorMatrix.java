package cn.mengxin.client.mixin;

import cn.mengxin.client.Decor;
import net.minecraft.class_1159;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** The 1.16 matrix API has no array constructor. Only populate our own instances. */
@Mixin(value = class_1159.class, remap = false)
public abstract class DecorMatrix implements Decor.MatrixAccess {
  @Shadow protected float field_21652, field_21653, field_21654, field_21655;
  @Shadow protected float field_21656, field_21657, field_21658, field_21659;
  @Shadow protected float field_21660, field_21661, field_21662, field_21663;
  @Shadow protected float field_21664, field_21665, field_21666, field_21667;

  @Override
  public void mengxin$setColumnMajor(float[] a) {
    field_21652 = a[0];
    field_21653 = a[4];
    field_21654 = a[8];
    field_21655 = a[12];
    field_21656 = a[1];
    field_21657 = a[5];
    field_21658 = a[9];
    field_21659 = a[13];
    field_21660 = a[2];
    field_21661 = a[6];
    field_21662 = a[10];
    field_21663 = a[14];
    field_21664 = a[3];
    field_21665 = a[7];
    field_21666 = a[11];
    field_21667 = a[15];
  }
}
