package coop.infdevmixin;

import coop.InfdevClient;
import java.util.Random;
import net.minecraft.unmapped.C_57199446;
import net.minecraft.unmapped.C_62147686;
import net.minecraft.unmapped.C_64041439;
import net.minecraft.unmapped.C_42232651;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({C_57199446.class, C_62147686.class})
abstract class FarmTickHooks {
    @Inject(method = "m_56075420", at = @At("HEAD"), cancellable = true)
    private void infdevServerGrowth(C_64041439 world, int x, int y, int z, Random random, CallbackInfo info) {
        if (InfdevClient.serverTicksFarms(world)) info.cancel();
    }

    @Inject(method = "m_25225777(Lnet/minecraft/unmapped/C_64041439;III)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void infdevServerStep(C_64041439 world, int x, int y, int z, CallbackInfo info) {
        if (InfdevClient.serverTicksFarms(world)) info.cancel();
    }

    @Inject(method = "m_25225777(Lnet/minecraft/unmapped/C_64041439;IIILnet/minecraft/unmapped/C_42232651;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void infdevServerEntityStep(C_64041439 world, int x, int y, int z, C_42232651 entity, CallbackInfo info) {
        if (InfdevClient.serverTicksFarms(world)) info.cancel();
    }
}
