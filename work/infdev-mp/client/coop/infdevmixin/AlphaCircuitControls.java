package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = {"net.minecraft.unmapped.C_03839261", "net.minecraft.unmapped.C_66522575",
        "net.minecraft.unmapped.C_23969718"})
abstract class AlphaCircuitControls {
    @Inject(method = "m_39069644", at = @At("HEAD"), cancellable = true)
    private void activate(C_64041439 world, int x, int y, int z, C_40996800 player,
                          CallbackInfoReturnable<Boolean> result) {
        if (InfdevClient.activateServerCircuit(world, x, y, z)) result.setReturnValue(true);
    }

    @Inject(method = "m_47302500", at = @At("HEAD"), cancellable = true, require = 0)
    private void click(C_64041439 world, int x, int y, int z, C_40996800 player, CallbackInfo info) {
        if (InfdevClient.activateServerCircuit(world, x, y, z)) info.cancel();
    }
}
