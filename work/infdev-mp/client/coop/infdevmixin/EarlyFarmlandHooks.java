package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_57199446;
import net.minecraft.unmapped.C_64041439;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(C_57199446.class)
abstract class EarlyFarmlandHooks {
    @Inject(method = "m_25225777", at = @At("HEAD"), cancellable = true)
    private void infdevServerFootstep(C_64041439 world, int x, int y, int z, CallbackInfo info) {
        if (InfdevClient.serverTicksEarlyFootsteps(world)) info.cancel();
    }
}
