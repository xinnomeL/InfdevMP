package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_40996800;
import net.minecraft.unmapped.C_64041439;
import net.minecraft.unmapped.C_88708284;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "net.minecraft.unmapped.C_20443579")
abstract class MinecartHooks {
    @Inject(method = "m_93921076", at = @At("HEAD"), cancellable = true)
    private void infdevPlaceMinecart(C_88708284 item, C_40996800 player, C_64041439 world,
                                   int x, int y, int z, int face, CallbackInfoReturnable<Boolean> result) {
        Boolean used = InfdevClient.useServerTool(world, item, x, y, z, face);
        if (used != null) result.setReturnValue(used);
    }
}
