package com.example.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public class ExampleModClient implements ClientModInitializer {
	// Ikki bosish orasidagi tanaffus (tick). 20 tick = 1 soniya.
	private static final int GAP_TICKS = 2;
	private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("keyhelper.properties");

	// Sozlamalar
	private static String countText = "2";
	private static String secondsText = "0.6";
	private static boolean playersOnly = true;

	// Holat
	private static int remaining = 0;
	private static int ticksLeft = 0;
	private static boolean holding = false;

	@Override
	public void onInitializeClient() {
		load();

		KeyMapping.Category category = KeyMapping.Category.register(
				Identifier.fromNamespaceAndPath("modid", "keyhelper"));
		KeyMapping openR = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper menyu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, category));
		KeyMapping openShift = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper menyu 2", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));

		// O'yinchini urganda ketma-ketlikni boshlash
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (level.isClientSide() && player == Minecraft.getInstance().player
					&& (!playersOnly || entity instanceof Player)) {
				start();
			}
			return InteractionResult.PASS;
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			boolean open = false;
			while (openR.consumeClick()) open = true;
			while (openShift.consumeClick()) open = true;
			if (open && client.screen == null) {
				client.setScreen(new HelperScreen());
			}
			tick(client);
		});
	}

	private static void start() {
		// Ketma-ketlik tugamaguncha yangi zarba hisobga olinmaydi
		if (remaining > 0) return;
		if (getCount() <= 0 || getHoldTicks() <= 0) return;
		remaining = getCount();
		ticksLeft = 0;
		holding = false;
	}

	private static void tick(Minecraft client) {
		if (remaining <= 0) return;

		// Menyu ochilsa yoki o'yindan chiqilsa, to'xtatish
		if (client.player == null || client.screen != null) {
			if (holding) client.options.keyDown.setDown(false);
			remaining = 0;
			holding = false;
			return;
		}

		if (ticksLeft > 0 && --ticksLeft > 0) return;

		if (holding) {
			client.options.keyDown.setDown(false); // S ni qo'yib yuborish
			holding = false;
			remaining--;
			ticksLeft = GAP_TICKS;
		} else {
			client.options.keyDown.setDown(true); // S ni bosish
			holding = true;
			ticksLeft = getHoldTicks();
		}
	}

	private static int getCount() {
		try {
			return Integer.parseInt(countText);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static int getHoldTicks() {
		try {
			double seconds = Double.parseDouble(secondsText);
			if (seconds <= 0) return 0;
			return Math.max(1, (int) Math.round(seconds * 20));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static void load() {
		if (!Files.exists(CONFIG)) return;
		try (Reader reader = Files.newBufferedReader(CONFIG)) {
			Properties p = new Properties();
			p.load(reader);
			countText = p.getProperty("count", countText);
			secondsText = p.getProperty("seconds", secondsText);
			playersOnly = Boolean.parseBoolean(p.getProperty("playersOnly", "true"));
		} catch (IOException e) {
			System.err.println("Key Helper: sozlamani o'qib bo'lmadi: " + e.getMessage());
		}
	}

	private static void save() {
		Properties p = new Properties();
		p.setProperty("count", countText);
		p.setProperty("seconds", secondsText);
		p.setProperty("playersOnly", String.valueOf(playersOnly));
		try (Writer writer = Files.newBufferedWriter(CONFIG)) {
			p.store(writer, "Key Helper");
		} catch (IOException e) {
			System.err.println("Key Helper: sozlamani saqlab bo'lmadi: " + e.getMessage());
		}
	}

	private static class HelperScreen extends Screen {
		HelperScreen() {
			super(Component.literal("Key Helper"));
		}

		@Override
		protected void init() {
			int x = width / 2 - 100;
			int y = height / 2 - 70;

			// Necha marta: faqat butun raqam
			EditBox countBox = new EditBox(font, x, y + 12, 200, 20, Component.literal("Necha marta"));
			countBox.setMaxLength(3);
			countBox.setFilter(s -> s.matches("[0-9]*"));
			countBox.setValue(countText);
			countBox.setResponder(s -> countText = s);
			addRenderableWidget(countBox);

			// Necha soniya: raqam va bitta nuqta
			EditBox secondsBox = new EditBox(font, x, y + 52, 200, 20, Component.literal("Necha soniya"));
			secondsBox.setMaxLength(5);
			secondsBox.setFilter(s -> s.matches("[0-9]*\\.?[0-9]*"));
			secondsBox.setValue(secondsText);
			secondsBox.setResponder(s -> secondsText = s);
			addRenderableWidget(secondsBox);

			addRenderableWidget(Button.builder(targetLabel(), button -> {
				playersOnly = !playersOnly;
				button.setMessage(targetLabel());
			}).bounds(x, y + 82, 200, 20).build());

			addRenderableWidget(Button.builder(Component.literal("Saqlash"), button -> onClose())
					.bounds(x, y + 108, 200, 20).build());
		}

		private Component targetLabel() {
			return Component.literal(playersOnly ? "Nishon: faqat o'yinchi" : "Nishon: hamma mob");
		}

		@Override
		public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
			super.render(graphics, mouseX, mouseY, delta);
			int x = width / 2 - 100;
			int y = height / 2 - 70;
			graphics.drawCenteredString(font, title, width / 2, y - 18, 0xFFFFFFFF);
			graphics.drawString(font, "Necha marta:", x, y, 0xFFFFFFFF);
			graphics.drawString(font, "Necha soniya:", x, y + 40, 0xFFFFFFFF);
		}

		@Override
		public void removed() {
			save();
		}

		@Override
		public boolean isPauseScreen() {
			return false;
		}
	}
}
