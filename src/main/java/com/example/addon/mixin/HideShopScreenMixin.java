package com.example.addon.mixin;

import com.example.addon.modules.AutoShopModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class HideShopScreenMixin {
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void autoExp$hideShopScreen(Screen screen, CallbackInfo ci) {
        MinecraftClient client = (MinecraftClient) (Object) this;

        if (screen instanceof HandledScreen<?>
            && AutoShopModule.shouldHideShopGui()
            && client.player != null
            && client.player.currentScreenHandler != client.player.playerScreenHandler) {
            ci.cancel();
        }
    }
}
