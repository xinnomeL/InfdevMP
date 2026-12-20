package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_72377497;
import net.minecraft.unmapped.C_95462098;
import net.minecraft.unmapped.C_85125467;
import net.minecraft.unmapped.C_85740840;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(C_72377497.class)
abstract class DeathHooks extends C_85740840 {
    @Inject(method = "m_41805697", at = @At("RETURN"))
    private void infdevDeathButtons(CallbackInfo info) {
        if (!InfdevClient.get(f_78495264).online()) return;
        f_78519977.clear();
        int x = f_05230747 / 2 - 100;
        int y = f_07021018 / 4 + 72;
        f_78519977.add(new C_85125467(90, x, y, "Respawn"));
        f_78519977.add(new C_85125467(91, x, y + 24, "Disconnect"));
    }

    @Inject(method = "m_30778170", at = @At("HEAD"), cancellable = true)
    private void infdevDeathButton(C_85125467 button, CallbackInfo info) {
        InfdevClient session = InfdevClient.get(f_78495264);
        if (!session.online()) return;
        if (button.f_92999450 == 90) {
            session.respawn();
        } else if (button.f_92999450 == 91) {
            session.disconnect();
            f_78495264.m_52715402(new C_95462098());
        }
        info.cancel();
    }
}
