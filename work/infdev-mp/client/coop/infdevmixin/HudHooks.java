package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.client.Minecraft;
import net.minecraft.unmapped.C_97866173;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(C_97866173.class)
abstract class HudHooks {
    @Shadow private Minecraft f_18124716;

    @Inject(method = "m_94668477", at = @At("RETURN"))
    private void infdevChat(CallbackInfo info) {
        InfdevClient.get(f_18124716).renderChat();
    }
}


