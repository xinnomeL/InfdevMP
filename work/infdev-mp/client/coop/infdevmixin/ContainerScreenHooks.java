package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_85740840;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.unmapped.C_87711245")
abstract class ContainerScreenHooks extends C_85740840 {
    @Inject(method = "m_23755539", at = @At("HEAD"), cancellable = true)
    private void infdevContainerClick(int x, int y, int button, CallbackInfo info) {
        if (InfdevClient.get(f_78495264).clickContainer(this, x, y, button)) info.cancel();
    }
}
