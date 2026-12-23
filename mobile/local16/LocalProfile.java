// SPDX-License-Identifier: GPL-3.0-only
package io.github.mengxindao.local16;

import com.mojang.authlib.minecraft.OfflineSocialInteractions;
import com.mojang.authlib.minecraft.SocialInteractionsService;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Minecraft 1.16.5 expects online social services even for a local profile.
 * Use its own offline service for the launcher's explicit local profile only.
 */
@Mixin(targets = "net.minecraft.class_310", remap = false)
abstract class LocalProfile {
    @Inject(method = "method_31382", at = @At("HEAD"), cancellable = true, remap = false)
    private void selectLocalService(CallbackInfoReturnable<SocialInteractionsService> result) {
        if (Boolean.getBoolean("mengxindao.localProfile")) {
            result.setReturnValue(new OfflineSocialInteractions());
        }
    }
}
