package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({C_49594631.class, C_76558927.class, C_50960081.class, C_64607668.class})
abstract class ToolHooks {
    @Inject(method = "m_93921076(Lnet/minecraft/unmapped/C_88708284;Lnet/minecraft/unmapped/C_64041439;IIII)Z",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void infdevUse(C_88708284 item, C_64041439 world, int x, int y, int z, int face,
                           CallbackInfoReturnable<Boolean> result) {
        Boolean used = InfdevClient.useServerTool(world, item, x, y, z, face);
        if (used != null) result.setReturnValue(used);
    }

    @Inject(method = "m_93921076(Lnet/minecraft/unmapped/C_88708284;Lnet/minecraft/unmapped/C_40996800;Lnet/minecraft/unmapped/C_64041439;IIII)Z",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void infdevUseWithPlayer(C_88708284 item, C_40996800 player, C_64041439 world, int x, int y, int z,
                                     int face, CallbackInfoReturnable<Boolean> result) {
        Boolean used = InfdevClient.useServerTool(world, item, x, y, z, face);
        if (used != null) result.setReturnValue(used);
    }
}
