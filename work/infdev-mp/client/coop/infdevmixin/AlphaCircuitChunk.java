package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_64041439;
import net.minecraft.unmapped.C_81592558;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "net.minecraft.unmapped.C_14917579")
abstract class AlphaCircuitChunk {
    @Redirect(method = {"m_94848226", "m_09335939"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/unmapped/C_81592558;m_69334720(Lnet/minecraft/unmapped/C_64041439;III)V"))
    private void added(C_81592558 block, C_64041439 world, int x, int y, int z) {
        if (!InfdevClient.usesServerCircuit(world, block.f_84602679)) block.m_69334720(world, x, y, z);
    }

    @Redirect(method = {"m_94848226", "m_09335939"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/unmapped/C_81592558;m_13356966(Lnet/minecraft/unmapped/C_64041439;III)V"))
    private void removed(C_81592558 block, C_64041439 world, int x, int y, int z) {
        if (!InfdevClient.usesServerCircuit(world, block.f_84602679)) block.m_13356966(world, x, y, z);
    }
}
