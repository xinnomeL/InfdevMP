package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(C_55401126.class)
abstract class PauseHooks extends C_85740840 {
    @Unique private C_85125467 infdevConnectionButton;

    @Inject(method = "m_41805697", at = @At("RETURN"))
    private void infdevButton(CallbackInfo info) {
        InfdevClient session = InfdevClient.get(f_78495264);
        infdevConnectionButton = null;
        if (!session.online()) return;
        for (Object entry : f_78519977) {
            C_85125467 button = (C_85125467) entry;
            String label = button.f_35112386;
            if (label.startsWith("Save and quit") || label.equals("Quit game")) {
                button.f_35112386 = "Disconnect";
                infdevConnectionButton = button;
            } else if (label.startsWith("Change world")) {
                button.f_89460239 = false;
            }
        }
        if (infdevConnectionButton == null) {
            infdevConnectionButton = new C_85125467(90, f_05230747 / 2 - 100, f_07021018 / 4 + 96,
                "Disconnect");
            f_78519977.add(infdevConnectionButton);
        }
    }

    @Inject(method = "m_30778170", at = @At("HEAD"), cancellable = true)
    private void infdevOpen(C_85125467 button, CallbackInfo info) {
        if (button != infdevConnectionButton) return;
        InfdevClient.get(f_78495264).disconnect();
        f_78495264.m_52715402(new C_95462098());
        info.cancel();
    }
}
