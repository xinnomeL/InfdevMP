package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_40996800;
import net.minecraft.unmapped.C_64041439;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = {"net.minecraft.unmapped.C_57247398", "net.minecraft.unmapped.C_83152105",
                  "net.minecraft.unmapped.C_70629407"})
abstract class ContainerBlockHooks {
    @Inject(method = "m_39069644", at = @At("HEAD"), cancellable = true)
    private void infdevOpen(C_64041439 world, int x, int y, int z, C_40996800 player,
                            CallbackInfoReturnable<Boolean> result) {
        if (InfdevClient.openContainer(world, x, y, z)) result.setReturnValue(true);
    }
}

