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
import net.minecraft.world.entity.Mob;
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
	private static boolean enabled = true;
	private static boolean onPlayers = true;
	private static boolean onMobs = false;

	// Holat
	private static int remaining = 0;
	private static int ticksLeft = 0;
	private static boolean holding = false;
	private static boolean wasSprinting = false;
	private static boolean resprint = false;

	@Override
	public void onInitializeClient() {
		load();

		KeyMapping.Category category = KeyMapping.Category.register(
				Identifier.fromNamespaceAndPath("modid", "keyhelper"));
		KeyMapping menuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: Menyu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));
		KeyMapping toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: ON/OFF", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, category));

		// Urganda ketma-ketlikni boshlash
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (enabled && level.isClientSide() && player == Minecraft.getInstance().player
					&& ((onPlayers && entity instanceof Player) || (onMobs && entity instanceof Mob))) {
				start();
			}
			return InteractionResult.PASS;
		});

		ClientTickEvents.START_CLIENT_TICK.register(client -> {
			while (toggleKey.consumeClick()) {
				enabled = !enabled;
				save();
				if (!enabled) stop(client);
				if (client.player != null) {
					client.player.displayClientMessage(
							Component.literal("Key Helper: " + onOff(enabled)), true);
				}
			}
			while (menuKey.consumeClick()) {
				if (client.screen == null) client.setScreen(new HelperScreen());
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
		Minecraft client = Minecraft.getInstance();
		wasSprinting = client.player != null && client.player.isSprinting();
	}

	private static String onOff(boolean value) {
		return value ? "ON" : "OFF";
	}

	// Klaviaturada tugma haqiqatan bosib turilganmi
	private static boolean isHeld(Minecraft client, KeyMapping mapping) {
		InputConstants.Key key = KeyBindingHelper.getBoundKeyOf(mapping);
		if (key.getType() != InputConstants.Type.KEYSYM || key.getValue() < 0) return mapping.isDown();
		return InputConstants.isKeyDown(client.getWindow(), key.getValue());
	}

	// S ni qo'yib yuborib, siz bosib turgan tugmalarni qaytarish
	private static void release(Minecraft client) {
		client.options.keyDown.setDown(isHeld(client, client.options.keyDown));
		client.options.keyUp.setDown(isHeld(client, client.options.keyUp));
		holding = false;
		resprint = wasSprinting;
	}

	private static void stop(Minecraft client) {
		if (holding) release(client);
		remaining = 0;
	}

	private static void tick(Minecraft client) {
		// Yugurayotgan bo'lsangiz, S dan keyin yugurishni davom ettirish
		if (resprint && !holding) {
			resprint = false;
			if (client.player != null && client.options.keyUp.isDown()
					&& client.player.getFoodData().getFoodLevel() > 6
					&& !client.player.isShiftKeyDown() && !client.player.isUsingItem()) {
				client.player.setSprinting(true);
			}
		}

		if (remaining <= 0) return;

		// Menyu ochilsa yoki o'yindan chiqilsa, to'xtatish
		if (client.player == null || client.screen != null) {
			stop(client);
			return;
		}

		if (ticksLeft > 0 && --ticksLeft > 0) {
			// S bosilgan paytda W halaqit bermasin
			if (holding) {
				client.options.keyUp.setDown(false);
				client.options.keyDown.setDown(true);
			}
			return;
		}

		if (holding) {
			release(client);
			remaining--;
			ticksLeft = GAP_TICKS;
		} else {
			client.options.keyUp.setDown(false); // W vaqtincha qo'yiladi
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
			enabled = Boolean.parseBoolean(p.getProperty("enabled", "true"));
			onPlayers = Boolean.parseBoolean(p.getProperty("players", "true"));
			onMobs = Boolean.parseBoolean(p.getProperty("mobs", "false"));
		} catch (IOException e) {
			System.err.println("Key Helper: sozlamani o'qib bo'lmadi: " + e.getMessage());
		}
	}

	private static void save() {
		Properties p = new Properties();
		p.setProperty("count", countText);
		p.setProperty("seconds", secondsText);
		p.setProperty("enabled", String.valueOf(enabled));
		p.setProperty("players", String.valueOf(onPlayers));
		p.setProperty("mobs", String.valueOf(onMobs));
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
			int y = height / 2 - 90;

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

			addRenderableWidget(Button.builder(label("Mod", enabled), button -> {
				enabled = !enabled;
				button.setMessage(label("Mod", enabled));
			}).bounds(x, y + 82, 200, 20).build());

			addRenderableWidget(Button.builder(label("O'yinchi", onPlayers), button -> {
				onPlayers = !onPlayers;
				button.setMessage(label("O'yinchi", onPlayers));
			}).bounds(x, y + 106, 200, 20).build());

			addRenderableWidget(Button.builder(label("Mob", onMobs), button -> {
				onMobs = !onMobs;
				button.setMessage(label("Mob", onMobs));
			}).bounds(x, y + 130, 200, 20).build());

			addRenderableWidget(Button.builder(Component.literal("Saqlash"), button -> onClose())
					.bounds(x, y + 158, 200, 20).build());
		}

		private Component label(String name, boolean value) {
			return Component.literal(name + ": " + onOff(value));
		}

		@Override
		public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
			super.render(graphics, mouseX, mouseY, delta);
			int x = width / 2 - 100;
			int y = height / 2 - 90;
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
