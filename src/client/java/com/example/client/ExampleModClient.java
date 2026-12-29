package com.example.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.IntConsumer;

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

	// Stat bo'limi (Key Helper dan mustaqil ishlaydi)
	private static boolean statOn = false;
	private static int range = 3;       // 3-6 blok
	private static int speed = 18;      // 0-100, tickiga (1/20 soniya) necha gradus
	private static boolean onServer = false; // ruxsat beradigan serverlar uchun
	private static long lastFrame = 0;

	// Holat
	private static int remaining = 0;
	private static int ticksLeft = 0;
	private static boolean holding = false;
	private static boolean wasSprinting = false;
	private static boolean resprint = false;

	@Override
	public void onInitializeClient() {
		load();

		// Minecraft: Options -> Controls -> Key Binds bo'limidan o'zgartirish mumkin
		KeyMapping.Category category = KeyMapping.Category.register(
				Identifier.fromNamespaceAndPath("modid", "keyhelper"));
		KeyMapping menuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: Menyu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));
		KeyMapping toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: ON/OFF", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, category));
		KeyMapping statKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: Stat ON/OFF", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, category));

		// Har bir kadrda silliq burilish (mob va o'yinchilarga)
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("modid", "stat"),
				(graphics, deltaTracker) -> lookAtTarget(Minecraft.getInstance()));

		// Urganda Key Helper ketma-ketligini boshlash (faqat R ON bo'lganda)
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
			while (statKey.consumeClick()) {
				statOn = !statOn;
				save();
				if (client.player != null) {
					client.player.displayClientMessage(
							Component.literal("Stat: " + onOff(statOn)), true);
				}
			}
			while (menuKey.consumeClick()) {
				if (client.screen == null) client.setScreen(new HelperScreen());
			}
			tick(client);
		});
	}

	// Stat: Key Helper (R) dan mustaqil ishlaydi.
	// J bosib yoqilsa, Mob / O'yinchilar va Serverda sozlamasiga qarab darhol ishlaydi.
	private static void lookAtTarget(Minecraft client) {
		long now = System.nanoTime();
		float seconds = Math.min((now - lastFrame) / 1_000_000_000f, 0.05f);
		lastFrame = now;

		if (!statOn || (!onMobs && !onPlayers) || speed <= 0) return;
		LocalPlayer player = client.player;
		if (player == null || client.level == null || client.screen != null) return;
		boolean ownWorld = client.hasSingleplayerServer() && !client.getSingleplayerServer().isPublished();
		if (!ownWorld && !onServer) return;

		// Masofa ichidagi, ko'rinib turgan eng yaqin nishon (mob yoki o'yinchi)
		LivingEntity target = null;
		double best = range;
		for (LivingEntity entity : client.level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(range))) {
			if (entity == player) continue;
			boolean allowed = (onMobs && entity instanceof Mob) || (onPlayers && entity instanceof Player);
			if (!allowed) continue;
			if (entity instanceof Player other && other.isSpectator()) continue;

			double distance = player.distanceTo(entity);
			if (entity.isAlive() && !entity.isInvisible() && distance <= best && player.hasLineOfSight(entity)) {
				target = entity;
				best = distance;
			}
		}
		if (target == null) return;

		Vec3 diff = target.getBoundingBox().getCenter().subtract(player.getEyePosition());
		float yaw = (float) Math.toDegrees(Math.atan2(diff.z, diff.x)) - 90f;
		float pitch = (float) -Math.toDegrees(Math.atan2(diff.y, Math.hypot(diff.x, diff.z)));
		float step = speed * 20f * seconds;

		player.setYRot(player.getYRot() + Mth.clamp(Mth.wrapDegrees(yaw - player.getYRot()), -step, step));
		player.setXRot(player.getXRot() + Mth.clamp(pitch - player.getXRot(), -step, step));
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
			statOn = Boolean.parseBoolean(p.getProperty("stat", "false"));
			onServer = Boolean.parseBoolean(p.getProperty("server", "false"));
			try {
				range = Mth.clamp(Integer.parseInt(p.getProperty("range", "3")), 3, 6);
				speed = Mth.clamp(Integer.parseInt(p.getProperty("speed", "18")), 0, 100);
			} catch (NumberFormatException e) {
				System.err.println("Key Helper: stat sozlamasi noto'g'ri, standart qiymat olinadi");
			}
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
		p.setProperty("stat", String.valueOf(statOn));
		p.setProperty("server", String.valueOf(onServer));
		p.setProperty("range", String.valueOf(range));
		p.setProperty("speed", String.valueOf(speed));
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

			addRenderableWidget(Button.builder(Component.literal("Stat bo'limi"),
							button -> minecraft.setScreen(new StatScreen()))
					.bounds(x, y + 182, 200, 20).build());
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

	// Music sozlamalaridagi kabi suriladigan slayder
	private static class IntSlider extends AbstractSliderButton {
		private final String name;
		private final int min;
		private final int max;
		private final IntConsumer setter;

		IntSlider(int x, int y, String name, int min, int max, int current, IntConsumer setter) {
			super(x, y, 200, 20, Component.empty(), (current - min) / (double) (max - min));
			this.name = name;
			this.min = min;
			this.max = max;
			this.setter = setter;
			updateMessage();
		}

		private int current() {
			return min + (int) Math.round(value * (max - min));
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(name + ": " + current()));
		}

		@Override
		protected void applyValue() {
			setter.accept(current());
		}
	}

	private static class StatScreen extends Screen {
		StatScreen() {
			super(Component.literal("Stat"));
		}

		@Override
		protected void init() {
			int x = width / 2 - 100;
			int y = height / 2 - 64;

			addRenderableWidget(Button.builder(Component.literal("Stat: " + onOff(statOn)), button -> {
				statOn = !statOn;
				button.setMessage(Component.literal("Stat: " + onOff(statOn)));
			}).bounds(x, y, 200, 20).build());

			addRenderableWidget(new IntSlider(x, y + 26, "Masofa", 3, 6, range, v -> range = v));
			addRenderableWidget(new IntSlider(x, y + 52, "Tezlik", 0, 100, speed, v -> speed = v));

			// Mob va O'yinchilar tugmalari yonma-yon (ON/OFF)
			addRenderableWidget(Button.builder(Component.literal("Mob: " + onOff(onMobs)), button -> {
				onMobs = !onMobs;
				button.setMessage(Component.literal("Mob: " + onOff(onMobs)));
			}).bounds(x, y + 78, 98, 20).build());

			addRenderableWidget(Button.builder(Component.literal("O'yinchilar: " + onOff(onPlayers)), button -> {
				onPlayers = !onPlayers;
				button.setMessage(Component.literal("O'yinchilar: " + onOff(onPlayers)));
			}).bounds(x + 102, y + 78, 98, 20).build());

			addRenderableWidget(Button.builder(Component.literal("Serverda: " + onOff(onServer)), button -> {
				onServer = !onServer;
				button.setMessage(Component.literal("Serverda: " + onOff(onServer)));
			}).bounds(x, y + 104, 200, 20).build());

			addRenderableWidget(Button.builder(Component.literal("Orqaga"),
							button -> minecraft.setScreen(new HelperScreen()))
					.bounds(x, y + 134, 200, 20).build());
		}

		@Override
		public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
			super.render(graphics, mouseX, mouseY, delta);
			graphics.drawCenteredString(font, title, width / 2, height / 2 - 82, 0xFFFFFFFF);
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
