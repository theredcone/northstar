package com.northstar.zerog.client.mixin;

import com.northstar.zerog.client.handle.ClientHandleHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.Mouse;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public class MouseMixin {
    @Inject(method = "onMouseScroll", at = @At("HEAD"), cancellable = true)
    private void northstar$scrollRange(long window, double horizontal, double vertical, CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();

        if (window != client.getWindow().getHandle() || client.currentScreen != null) return;
        if (!ClientHandleHandler.isActive()) return;

        ClientHandleHandler.onScroll(vertical * client.options.getMouseWheelSensitivity().getValue());

        ci.cancel();
    }
}
