package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_40996800;
import net.minecraft.unmapped.C_64041439;
import net.minecraft.unmapped.C_88708284;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.unmapped.C_90405103")
abstract class AlphaFishingItemHooks {
    @Inject(method = "m_94551825", at = @At("HEAD"), cancellable = true)
    private void alphaUseFishingRod(C_88708284 rod, C_64041439 world, C_40996800 player,
                                CallbackInfoReturnable<C_88708284> result) {
        if (InfdevClient.useServerFishingRod(world)) result.setReturnValue(rod);
    }
}
