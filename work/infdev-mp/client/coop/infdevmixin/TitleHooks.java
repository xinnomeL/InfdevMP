package coop.infdevmixin;

import coop.InfdevConnectScreen;
import coop.InfdevClient;
import net.minecraft.unmapped.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(C_95462098.class)
abstract class TitleHooks extends C_85740840 {
    @Unique private C_85125467 infdevMultiplayerButton;

    @Inject(method = "m_41805697", at = @At("RETURN"))
    private void infdevButton(CallbackInfo info) {
        infdevMultiplayerButton = null;
        C_85125467 tutorial = null;
        C_85125467 vanillaMultiplayer = null;
        boolean separate = InfdevClient.separateAlphaMultiplayerButton();
        for (Object entry : f_78519977) {
            C_85125467 button = (C_85125467) entry;
            if (button.f_92999450 == 2 &&
                    ("Multi player".equals(button.f_35112386) || "Multiplayer".equals(button.f_35112386))) {
                vanillaMultiplayer = button;
            }
            if (button.f_92999450 == 3 && (separate || !button.f_89460239) &&
                    "Play tutorial level".equals(button.f_35112386)) tutorial = button;
        }
        if (!separate) infdevMultiplayerButton = vanillaMultiplayer;
        if (infdevMultiplayerButton == null && tutorial != null) {
            infdevMultiplayerButton = tutorial;
            tutorial.f_35112386 = separate ? "AlphaMP" : "Multi player";
        }
        if (separate && infdevMultiplayerButton == null && vanillaMultiplayer != null) {
            infdevMultiplayerButton = InfdevClient.addAlphaMultiplayerRow(f_78519977, vanillaMultiplayer);
            f_78519977.add(infdevMultiplayerButton);
        }
        if (infdevMultiplayerButton != null) infdevMultiplayerButton.f_89460239 = true;
    }

    @Inject(method = "m_30778170", at = @At("HEAD"), cancellable = true)
    private void infdevOpen(C_85125467 button, CallbackInfo info) {
        if (button != infdevMultiplayerButton) return;
        f_78495264.m_52715402(new InfdevConnectScreen(this));
        info.cancel();
    }
}
