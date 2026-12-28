package com.northstar.zerog.client.mixin;

import com.northstar.zerog.client.handle.ClientHandleHandler;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {
    @Inject(method = "doItemUse", at = @At("HEAD"), cancellable = true)
    private void northstar$noUseWhileHolding(CallbackInfo ci) {
        if (ClientHandleHandler.isActive()) ci.cancel();
    }

    @Inject(method = "doItemUse", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ActionResult;shouldSwingHand()Z"))
    private void northstar$countUse(CallbackInfo ci) {
        ClientHandleHandler.markBlockUsed();
    }

    @Inject(method = "doAttack", at = @At("HEAD"), cancellable = true)
    private void northstar$noAttackWhileHolding(CallbackInfoReturnable<Boolean> cir) {
        if (ClientHandleHandler.isActive()) cir.setReturnValue(false);
    }

    @Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
    private void northstar$noBreakingWhileHolding(boolean breaking, CallbackInfo ci) {
        if (ClientHandleHandler.isActive()) ci.cancel();
    }
}
