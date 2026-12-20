package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_64041439;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.unmapped.C_25501528")
abstract class NaturalSpawnerHooks {
    @Inject(method = "m_95125644(Lnet/minecraft/unmapped/C_64041439;)V", at = @At("HEAD"),
        cancellable = true, require = 0)
    private void infdevUseServerSpawner(C_64041439 world, CallbackInfo info) {
        if (InfdevClient.hidesLocalDrops(world)) info.cancel();
    }

    @Inject(method = "m_95125644(Lnet/minecraft/unmapped/C_64041439;)I", at = @At("HEAD"),
        cancellable = true, require = 0)
    private static void infdevUseStaticServerSpawner(C_64041439 world, CallbackInfoReturnable<Integer> info) {
        if (InfdevClient.hidesLocalDrops(world)) info.setReturnValue(0);
    }
}
