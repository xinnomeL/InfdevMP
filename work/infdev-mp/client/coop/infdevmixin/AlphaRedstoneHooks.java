package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_40996800;
import net.minecraft.unmapped.C_64041439;
import net.minecraft.unmapped.C_88708284;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(C_88708284.class)
abstract class AlphaRedstoneHooks {
    @Inject(method = "m_45093273", at = @At("HEAD"), cancellable = true)
    private void useCircuitItem(C_40996800 player, C_64041439 world, int x, int y, int z, int face,
                         CallbackInfoReturnable<Boolean> result) {
        C_88708284 stack = (C_88708284)(Object)this;
        if (!InfdevClient.alphaCircuitItem(stack.f_59294634)) return;
        Boolean used = InfdevClient.useServerTool(world, stack, x, y, z, face);
        if (used != null) result.setReturnValue(used);
    }
}
