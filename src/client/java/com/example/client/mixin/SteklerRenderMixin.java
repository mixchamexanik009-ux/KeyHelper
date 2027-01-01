package com.example.client.mixin;

import com.example.client.ExampleModClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Stekler yoniq bo'lsa, o'z personajingizning boshi va tanasi nishonga qarab chiziladi (kamera burilmaydi)
@Mixin(LivingEntityRenderer.class)
public class SteklerRenderMixin {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void stekler$look(LivingEntity entity, LivingEntityRenderState state, float partialTick, CallbackInfo ci) {
        if (entity != Minecraft.getInstance().player || !ExampleModClient.isSteklerActive()) return;
        state.bodyRot = ExampleModClient.getSteklerYaw(); // tana
        state.yRot = 0.0f;                                // bosh tanaga nisbatan to'g'ri
        state.xRot = ExampleModClient.getSteklerPitch();  // bosh yuqori/pastga
    }
}
