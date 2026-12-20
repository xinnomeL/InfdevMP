package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({C_16776552.class, C_21231729.class})
abstract class FoodHooks {
    @Inject(method = "m_94551825", at = @At("HEAD"), cancellable = true)
    private void infdevEat(C_88708284 food, C_64041439 world, C_40996800 player,
                           CallbackInfoReturnable<C_88708284> result) {
        if (InfdevClient.useServerItem(world)) result.setReturnValue(food);
    }
}
