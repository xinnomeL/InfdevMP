package coop.infdevmixin;

import coop.InfdevClient;
import net.minecraft.unmapped.C_64041439;
import net.minecraft.unmapped.C_42232651;
import net.minecraft.unmapped.C_06774341;
import net.minecraft.unmapped.C_40996800;
import net.minecraft.unmapped.C_74425583;
import net.minecraft.unmapped.C_29057998;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(C_64041439.class)
abstract class WorldHooks {
    @Inject(method = {"m_70994780", "m_09382204"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void infdevSkipStreamedSave(CallbackInfo info) {
        if (InfdevClient.skipStreamedSave((C_64041439) (Object) this)) info.cancel();
    }

    @Inject(method = "m_42759979()Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void infdevDrainNetherLight(CallbackInfoReturnable<Boolean> info) {
        C_64041439 level = (C_64041439) (Object) this;
        if (InfdevClient.drainStreamedNetherLighting(level)) info.setReturnValue(false);
        else InfdevClient.lightingPass(level, true);
    }

    @ModifyConstant(method = "m_42759979()Z", constant = @Constant(intValue = 100000), require = 0)
    private int infdevLightBudget(int original) {
        return InfdevClient.serverTicksFarms((C_64041439) (Object) this) ? 24 : original;
    }

    @Inject(method = "m_42759979()Z", at = @At("RETURN"), require = 0)
    private void infdevEndLightPass(CallbackInfoReturnable<Boolean> info) {
        InfdevClient.lightingPass((C_64041439) (Object) this, false);
    }

    @Inject(method = "m_09670988(Lnet/minecraft/unmapped/C_42232651;)V", at = @At("HEAD"),
        cancellable = true, require = 0)
    private void infdevServerDrops(C_42232651 entity, CallbackInfo info) {
        if (infdevSuppressEntity(entity)) info.cancel();
    }

    @Inject(method = "m_09670988(Lnet/minecraft/unmapped/C_42232651;)Z", at = @At("HEAD"),
        cancellable = true, require = 0)
    private void infdevServerEntityAdded(C_42232651 entity, CallbackInfoReturnable<Boolean> info) {
        if (infdevSuppressEntity(entity)) info.setReturnValue(false);
    }

    @Unique
    private boolean infdevSuppressEntity(C_42232651 entity) {
        return InfdevClient.hidesLocalDrops((C_64041439)(Object)this)
                && (entity instanceof C_06774341 || entity instanceof net.minecraft.unmapped.C_09140510
                    || entity instanceof C_29057998
                    || entity instanceof C_74425583 && !(entity instanceof C_40996800));
    }

    @Inject(method = "m_33234383", at = @At("HEAD"), cancellable = true)
    private void infdevWaitForTerrain(int x, int y, int z, CallbackInfoReturnable<Integer> result) {
        if (y >= 0 && y < 128 && InfdevClient.awaitingChunk((C_64041439)(Object)this, x, z)) {
            result.setReturnValue(0);
        }
    }

    @Inject(method = "m_41448427", at = @At("HEAD"), cancellable = true)
    private void infdevEdit(int x, int y, int z, int block, CallbackInfoReturnable<Boolean> result) {
        if (!InfdevClient.allowEdit((C_64041439)(Object)this, x, y, z, block)) result.setReturnValue(false);
    }

    @Inject(method = "m_73656961(IIII)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void infdevServerNeighbors(int x, int y, int z, int changedBlock, CallbackInfo info) {
        if (InfdevClient.hidesLocalDrops((C_64041439) (Object) this)) info.cancel();
    }
}
