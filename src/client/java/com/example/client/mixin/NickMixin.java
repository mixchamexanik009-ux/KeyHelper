package com.example.mixin.client;

import com.example.client.ExampleModClient;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.network.chat.FormattedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ClientLanguage.class)
public class NickMixin {
	@ModifyVariable(method = "getVisualOrder", at = @At("HEAD"), argsOnly = true)
	private FormattedText keyhelper$hideNick(FormattedText text) {
		return ExampleModClient.hideNick(text);
	}
}
