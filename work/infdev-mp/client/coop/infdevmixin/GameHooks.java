package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MinecraftApplet;
import net.minecraft.unmapped.C_64041439;
import net.minecraft.unmapped.C_85740840;
import org.lwjgl.input.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class GameHooks implements InfdevClient.Access {
    @Shadow public C_64041439 f_26407825;
    @Unique private InfdevClient infdev;

    @Override public InfdevClient infdevSession() {
        if (infdev == null) infdev = new InfdevClient((Minecraft)(Object)this);
        return infdev;
    }

    @Redirect(method = "run()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/unmapped/C_85740840;m_47190451()Z"))
    private boolean infdevPauseOnlyOffline(C_85740840 screen) {
        return !infdevSession().online() && screen.m_47190451();
    }

    @Inject(method = "m_67975642()V", at = @At("HEAD"))
    private void infdevReceive(CallbackInfo info) {
        infdevSession().attach();
        infdevSession().tick();
    }

    @Inject(method = "m_67975642()V", at = @At("RETURN"))
    private void infdevPosition(CallbackInfo info) {
        infdevSession().syncWorldClock();
        infdevSession().sendPosition();
    }

    @Inject(method = "m_28966604()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void infdevServerPortal(CallbackInfo info) {
        if (infdevSession().online()) info.cancel();
    }

    @Inject(method = "m_61857590(I)V", at = @At("HEAD"), cancellable = true)
    private void infdevAttack(int button, CallbackInfo info) {
        if (button == 0) infdevSession().attack();
        if (button == 1 && infdevSession().interactMinecart()) info.cancel();
    }

    @Redirect(method = "m_67975642()V", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/input/Keyboard;next()Z", ordinal = 0))
    private boolean infdevChatKey() {
        if (!Keyboard.next()) return false;
        Minecraft client = (Minecraft)(Object)this;
        if (client.f_70816363 == null && Keyboard.getEventKeyState() && Keyboard.getEventKey() == Keyboard.KEY_Q &&
                infdevSession().dropSelected()) return false;
        if (client.f_70816363 == null && infdevSession().canChat() && Keyboard.getEventKeyState()
                && Keyboard.getEventKey() == Keyboard.KEY_T) {
            infdevSession().openChat();
            return false;
        }
        return true;
    }

    @Redirect(method = "m_67975642()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/unmapped/C_64041439;m_77531466()V"))
    private void infdevTickLoadedPlayer(C_64041439 level) {
        infdevSession().tickNativeWorld(level);
    }

    @Redirect(method = "m_67975642()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/unmapped/C_64041439;m_57128635()V"), require = 0)
    private void infdevTickMarchEntities(C_64041439 level) {
        infdevSession().tickNativeEntities(level);
    }

    @Inject(method = "m_52715402", at = @At("HEAD"), cancellable = true)
    private void infdevCloseContainer(C_85740840 screen, CallbackInfo info) {
        if (infdevSession().requestPersonalInventory(screen)) info.cancel();
        else infdevSession().changingScreen(screen);
    }

    @Inject(method = "m_75727284", at = @At("HEAD"), require = 0)
    private void infdevInstallWorld(C_64041439 level, CallbackInfo info) {
        f_26407825 = level;
    }

    @Redirect(method = "m_75727284", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/MinecraftApplet;getDocumentBase()Ljava/net/URL;", ordinal = 0), require = 0)
    private java.net.URL infdevOfflineWorld(MinecraftApplet applet) {
        // The archived applet's world setter probes a retired account service.
        return null;
    }
}
