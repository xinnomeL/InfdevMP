package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_42232651;
import net.minecraft.unmapped.C_64041439;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.unmapped.C_92949082")
abstract class AlphaPressurePlate {
    @Inject(method = "m_36335635", at = @At("HEAD"), cancellable = true)
    private void collide(C_64041439 world, int x, int y, int z, C_42232651 entity, CallbackInfo info) {
        if (InfdevClient.hidesLocalDrops(world)) info.cancel();
    }
}
