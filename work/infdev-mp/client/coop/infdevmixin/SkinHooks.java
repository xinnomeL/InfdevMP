package coop.infdevmixin;

import coop.EarlySkin;
import net.minecraft.unmapped.C_53593123;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(C_53593123.class)
abstract class SkinHooks {
    @Inject(method = "m_34708217", at = @At("HEAD"), cancellable = true)
    private void infdevSkin(String url, String fallback, CallbackInfo info) {
        if (EarlySkin.bind(fallback)) info.cancel();
    }
}
