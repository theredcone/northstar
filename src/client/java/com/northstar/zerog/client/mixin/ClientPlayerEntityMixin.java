package com.northstar.zerog.client.mixin;

import com.northstar.zerog.client.handle.ClientHandleHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientPlayerEntity.class)
public class ClientPlayerEntityMixin {
    @Inject(method = "shouldSlowDown", at = @At("HEAD"), cancellable = true)
    private void northstar$slowWhileMovingSubLevel(CallbackInfoReturnable<Boolean> cir) {
        if (ClientHandleHandler.isMovingSubLevel()) cir.setReturnValue(true);
    }
}
