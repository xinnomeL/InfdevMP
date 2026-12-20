package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.client.Minecraft;
import net.minecraft.unmapped.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(C_24384787.class)
abstract class RendererHooks implements InfdevClient.RendererAccess {
    @Shadow private Minecraft f_73590604;

    @Override @Invoker("m_24883255")
    public abstract void infdevDirty(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);

    @Inject(method = "m_24883255", at = @At("HEAD"), cancellable = true)
    private void infdevBatchLighting(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, CallbackInfo info) {
        if (f_73590604 != null && InfdevClient.get(f_73590604)
                .deferLightingRebuild(minX, minY, minZ, maxX, maxY, maxZ)) info.cancel();
    }

    @Inject(method = "m_55621942(Lnet/minecraft/unmapped/C_24654288;ILnet/minecraft/unmapped/C_88708284;)V",
            at = @At("HEAD"), require = 0)
    private void infdevEarlyCaptureBreaking(C_24654288 hit, int pass, C_88708284 held, CallbackInfo info) {
        InfdevClient.get(f_73590604).captureBreaking(this, hit);
    }

    @Inject(method = "m_55621942(Lnet/minecraft/unmapped/C_40996800;Lnet/minecraft/unmapped/C_24654288;ILnet/minecraft/unmapped/C_88708284;F)V",
            at = @At("HEAD"), require = 0)
    private void infdevCaptureBreaking(C_40996800 player, C_24654288 hit, int pass,
            C_88708284 held, float delta, CallbackInfo info) {
        InfdevClient.get(f_73590604).captureBreaking(this, hit);
    }

    @Inject(method = "m_75596854", at = @At("RETURN"))
    private void infdevRenderBreaking(C_94584382 camera, @Coerce Object frustum, float delta, CallbackInfo info) {
        InfdevClient.get(f_73590604).renderBreaking(this, delta);
    }

    @Inject(method = "m_75596854", at = @At("HEAD"))
    private void infdevMarchAvatars(C_94584382 camera, @Coerce Object frustum, float delta, CallbackInfo info) {
        InfdevClient.get(f_73590604).renderMarchPlayers(delta);
    }

    @Inject(method = "m_75596854", at = {
        @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/unmapped/C_32232284;m_62512441(Lnet/minecraft/unmapped/C_64041439;Lnet/minecraft/unmapped/C_82920792;Lnet/minecraft/unmapped/C_40996800;F)V"),
        @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/unmapped/C_32232284;m_62512441(Lnet/minecraft/unmapped/C_64041439;Lnet/minecraft/unmapped/C_82920792;Lnet/minecraft/unmapped/C_23014920;Lnet/minecraft/unmapped/C_40996800;F)V"),
        @At(value = "INVOKE", shift = At.Shift.AFTER, target = "Lnet/minecraft/unmapped/C_32232284;m_62512441(Lnet/minecraft/unmapped/C_64041439;Lnet/minecraft/unmapped/C_82920792;Lnet/minecraft/unmapped/C_23014920;Lnet/minecraft/unmapped/C_40996800;Lnet/minecraft/unmapped/C_76792751;F)V")
    })
    private void infdevAvatars(C_94584382 camera, @Coerce Object frustum, float delta, CallbackInfo info) {
        InfdevClient.get(f_73590604).renderPlayers(delta);
    }
}

