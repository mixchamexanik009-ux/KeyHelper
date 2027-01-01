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
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.StringDecomposer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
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

	// Naykl
	private static boolean naykl = false;
	private static boolean shash = false; // qalqon bilan urish (faqat Naykl ON bo'lsa)
	private static final float HIT_CHARGE = 0.85f; // oddiy zarba
	private static final float CRIT_CHARGE = 0.9f; // crit uchun 90% dan yuqori shart (o'yin qoidasi)

	// Stuk (qalqon sindirish): 0 = OFF, 1 = ON (faqat Stat ON bo'lsa), 2 = EN (Stat shart emas)
	private static int stuk = 0;
	private static int stukStep = 0;      // 0 = bo'sh, 1 = urish, 2 = qaytarish
	private static int stukPrevSlot = -1; // hotbarda almashtirilgan bo'lsa, eski slot
	private static int stukSwapSlot = -1; // inventardan olingan bo'lsa, boltaning joyi
	private static int stukSwapHotbar = 0;
	private static int stukDelay = 0;

	// Berkit: nik faqat sizning ekraningizda o'zgaradi
	private static boolean berkit = false;
	private static String berkitText = "";

	private static KeyMapping menuKey;
	private static KeyMapping toggleKey;
	private static KeyMapping statKey;
	private static KeyMapping nayklKey;

	// Bir xil klavishli bindlar hammasi ishlashi uchun holatni o'zimiz kuzatamiz
	private static final java.util.Set<KeyMapping> down = new java.util.HashSet<>();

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
		menuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: Menyu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, category));
		toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: ON/OFF", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, category));
		statKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: Stat ON/OFF", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, category));
		nayklKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"Key Helper: Naykl ON/OFF", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N, category));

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
			// Har birini alohida tekshiramiz (bitta klavishga bir nechtasi bo'lishi mumkin)
			boolean togglePressed = pressed(client, toggleKey);
			boolean statPressed = pressed(client, statKey);
			boolean nayklPressed = pressed(client, nayklKey);
			boolean menuPressed = pressed(client, menuKey);

			if (client.screen == null && client.player != null) {
				java.util.List<String> messages = new java.util.ArrayList<>();
				// Birga bosilganlar bir xil holatga o'tadi: bittasi OFF bo'lsa hammasi ON, aks holda hammasi OFF
				boolean turnOn = (togglePressed && !enabled) || (statPressed && !statOn) || (nayklPressed && !naykl);
				if (togglePressed) {
					enabled = turnOn;
					if (!enabled) stop(client);
					messages.add("Key Helper: " + onOff(enabled));
				}
				if (statPressed) {
					statOn = turnOn;
					messages.add("Stat: " + onOff(statOn));
				}
				if (nayklPressed) {
					naykl = turnOn;
					messages.add("Naykl: " + onOff(naykl));
				}
				if (!messages.isEmpty()) {
					save();
					client.player.displayClientMessage(
							Component.literal(String.join(" | ", messages)), true);
				}
				if (menuPressed) client.setScreen(new HelperScreen());
			}
			if (!stuk(client)) naykl(client); // Stuk ishlayotganda Naykl kutadi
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

	// Nishon mob/o'yinchida bo'lsa, o'zi uradi
	private static void naykl(Minecraft client) {
		if (!naykl) return;
		LocalPlayer player = client.player;
		if (player == null || client.level == null || client.gameMode == null || client.screen != null) return;
		boolean ownWorld = client.hasSingleplayerServer() && !client.getSingleplayerServer().isPublished();
		if (!ownWorld && !onServer) return;
		if (player.isSpectator()) return;
		// Nayzaning urish usuli boshqacha, shuning uchun u hisobga olinmaydi
		if (player.getMainHandItem().is(ItemTags.SPEARS)) return;
		// Qurol 85% da, qo'l va boshqa buyumlar 100% da uradi
		boolean weapon = isWeapon(player.getMainHandItem());
		float hitCharge = weapon ? HIT_CHARGE : 1.0f;

		if (!(client.hitResult instanceof EntityHitResult hit)) return;
		if (!(hit.getEntity() instanceof LivingEntity target) || !target.isAlive()) return;
		if (!((onMobs && target instanceof Mob) || (onPlayers && target instanceof Player))) return;

		// Ovqat, kamon va h.k. ishlatilayotganda urmaydi. Qalqon: faqat Shash ON bo'lsa
		boolean blocking = player.isUsingItem() && player.getUseItem().is(Items.SHIELD);
		if (player.isUsingItem() && !(shash && blocking)) return;

		float charge = player.getAttackStrengthScale(0.5f);
		// Suvda, narvonda, uchayotganda va h.k. crit bo'lmaydi: oddiy zarba
		boolean critPossible = !player.isInWater() && !player.onClimbable() && !player.isPassenger()
				&& !player.getAbilities().flying && !player.isFallFlying()
				&& !player.hasEffect(MobEffects.BLINDNESS);
		boolean jumping = !player.onGround() || client.options.keyJump.isDown();

		if (critPossible && jumping) {
			// Sakrash: pastga tusha boshlaguncha kutamiz
			if (player.onGround() || player.getDeltaMovement().y >= 0 || player.fallDistance <= 0) return;
			if (weapon ? charge <= CRIT_CHARGE : charge < hitCharge) return;
			// Yugurayotganda crit bo'lmaydi
			if (player.isSprinting() && client.getConnection() != null) {
				client.getConnection().send(new ServerboundPlayerCommandPacket(
						player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
				player.setSprinting(false);
			}
		} else if (charge < hitCharge) {
			return;
		}

		// Qalqonni tushiramiz. O'ng tugma bosib turilsa, o'yin uni o'zi qayta ko'taradi
		if (blocking) client.gameMode.releaseUsingItem(player);
		client.gameMode.attack(player, target);
		player.swing(InteractionHand.MAIN_HAND);
	}

	// true qaytarsa, Stuk hozir band
	private static boolean stuk(Minecraft client) {
		LocalPlayer player = client.player;
		if (player == null || client.level == null || client.gameMode == null) {
			stukStep = 0;
			return false;
		}
		if (stukDelay > 0) stukDelay--;

		if (stukStep == 1) {
			Player target = blockingTarget(client);
			if (client.screen == null && target != null) {
				if (player.isUsingItem()) client.gameMode.releaseUsingItem(player);
				client.gameMode.attack(player, target);
				player.swing(InteractionHand.MAIN_HAND);
			}
			stukStep = 2;
			return true;
		}
		if (stukStep == 2) {
			if (stukSwapSlot >= 0) {
				if (player.containerMenu != player.inventoryMenu) return true; // sandiq yopilguncha kutamiz
				swap(client, stukSwapSlot, stukSwapHotbar);
			} else if (stukPrevSlot >= 0) {
				player.getInventory().setSelectedSlot(stukPrevSlot);
			}
			stukSwapSlot = -1;
			stukPrevSlot = -1;
			stukStep = 0;
			stukDelay = 10;
			return true;
		}

		if (stuk == 0 || (stuk == 1 && !statOn) || stukDelay > 0) return false;
		if (client.screen != null || player.isSpectator() || player.containerMenu != player.inventoryMenu) return false;
		boolean ownWorld = client.hasSingleplayerServer() && !client.getSingleplayerServer().isPublished();
		if (!ownWorld && !onServer) return false;
		if (player.isUsingItem() && !player.getUseItem().is(Items.SHIELD)) return false;
		if (blockingTarget(client) == null) return false;

		int selected = player.getInventory().getSelectedSlot();
		if (!player.getMainHandItem().is(ItemTags.AXES)) {
			int axe = -1;
			for (int i = 0; i < 36; i++) { // 0-8 hotbar, 9-35 inventar
				if (player.getInventory().getItem(i).is(ItemTags.AXES)) {
					axe = i;
					break;
				}
			}
			if (axe < 0) return false;
			if (axe < 9) {
				stukPrevSlot = selected;
				player.getInventory().setSelectedSlot(axe);
			} else {
				stukSwapSlot = axe;
				stukSwapHotbar = selected;
				swap(client, axe, selected);
			}
		}
		stukStep = 1;
		return true;
	}

	// Nishondagi qalqon ko'targan o'yinchi
	private static Player blockingTarget(Minecraft client) {
		if (client.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Player target
				&& target.isAlive() && !target.isSpectator() && target.isBlocking()
				&& inFrontOfShield(client.player, target)) {
			return target;
		}
		return null;
	}

	// Siz nishonning old yoki yon tomonidamisiz (orqadan qalqon to'smaydi)
	private static boolean inFrontOfShield(LocalPlayer player, Player target) {
		double yaw = Math.toRadians(target.getYHeadRot());
		double dx = player.getX() - target.getX();
		double dz = player.getZ() - target.getZ();
		return -Math.sin(yaw) * dx + Math.cos(yaw) * dz >= 0;
	}

	// Inventarni ochmasdan inventar sloti bilan hotbar slotini almashtirish
	private static void swap(Minecraft client, int slot, int hotbar) {
		client.gameMode.handleInventoryMouseClick(
				client.player.inventoryMenu.containerId, slot, hotbar, ClickType.SWAP, client.player);
	}

	private static String stukText() {
		return stuk == 0 ? "\u00a7cOFF" : stuk == 1 ? "\u00a7aON" : "\u00a7eEN";
	}

	// Ekranda chiqadigan matndagi nikingizni almashtiradi, har harf rangi saqlanadi
	public static FormattedText hideNick(FormattedText text) {
		if (!berkit || berkitText.isBlank()) return text;
		String nick = Minecraft.getInstance().getUser().getName();
		String plain = text.getString();
		if (nick.isEmpty() || !plain.toLowerCase().contains(nick.substring(0, 1).toLowerCase())) return text;

		StringBuilder chars = new StringBuilder();
		java.util.List<Style> styles = new java.util.ArrayList<>();
		StringDecomposer.iterateFormatted(text, Style.EMPTY, (index, style, codePoint) -> {
			chars.appendCodePoint(codePoint);
			while (styles.size() < chars.length()) styles.add(style);
			return true;
		});

		String all = chars.toString();
		MutableComponent result = Component.empty();
		int from = 0;
		boolean found = false;
		for (int i = 0; i + nick.length() <= all.length(); i++) {
			int end = i + nick.length();
			if (!all.regionMatches(true, i, nick, 0, nick.length())
					|| (i > 0 && isNameChar(all.charAt(i - 1)))
					|| (end < all.length() && isNameChar(all.charAt(end)))) continue;
			append(result, all, styles, from, i);
			// Gradient (olov va h.k.) ranglar yangi nikka cho'ziladi
			for (int k = 0; k < berkitText.length(); k++) {
				Style style = styles.get(i + k * nick.length() / berkitText.length());
				result.append(Component.literal(String.valueOf(berkitText.charAt(k))).setStyle(style));
			}
			from = end;
			i = end - 1;
			found = true;
		}
		if (!found) return text;
		append(result, all, styles, from, all.length());
		return result;
	}

	private static boolean isNameChar(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}

	private static void append(MutableComponent result, String all, java.util.List<Style> styles, int from, int to) {
		int start = from;
		for (int i = from + 1; i <= to; i++) {
			if (i == to || !styles.get(i).equals(styles.get(start))) {
				result.append(Component.literal(all.substring(start, i)).setStyle(styles.get(start)));
				start = i;
			}
		}
	}

	private static boolean isWeapon(ItemStack stack) {
		return stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES) || stack.is(ItemTags.PICKAXES)
				|| stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES)
				|| stack.is(Items.TRIDENT) || stack.is(Items.MACE);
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
		return value ? "\u00a7aON" : "\u00a7cOFF";
	}

	// Klaviaturada tugma haqiqatan bosib turilganmi
	private static boolean isHeld(Minecraft client, KeyMapping mapping) {
		InputConstants.Key key = KeyBindingHelper.getBoundKeyOf(mapping);
		if (key.getType() != InputConstants.Type.KEYSYM || key.getValue() < 0) return mapping.isDown();
		return InputConstants.isKeyDown(client.getWindow(), key.getValue());
	}

	// Tugma hozirgina bosildimi
	private static boolean pressed(Minecraft client, KeyMapping mapping) {
		boolean clicked = false;
		while (mapping.consumeClick()) clicked = true; // qisqa bosishlar ham yo'qolmasin
		boolean held = isHeld(client, mapping);
		boolean wasDown = down.contains(mapping);
		if (held) down.add(mapping);
		else down.remove(mapping);
		return !wasDown && (held || clicked);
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
			naykl = Boolean.parseBoolean(p.getProperty("naykl", "false"));
			shash = Boolean.parseBoolean(p.getProperty("shash", "false"));
			berkit = Boolean.parseBoolean(p.getProperty("berkit", "false"));
			berkitText = p.getProperty("berkitText", "");
			stuk = "ON".equals(p.getProperty("stuk")) ? 1 : "EN".equals(p.getProperty("stuk")) ? 2 : 0;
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
		p.setProperty("naykl", String.valueOf(naykl));
		p.setProperty("shash", String.valueOf(shash));
		p.setProperty("berkit", String.valueOf(berkit));
		p.setProperty("berkitText", berkitText);
		p.setProperty("stuk", stuk == 1 ? "ON" : stuk == 2 ? "EN" : "OFF");
		p.setProperty("range", String.valueOf(range));
		p.setProperty("speed", String.valueOf(speed));
		try (Writer writer = Files.newBufferedWriter(CONFIG)) {
			p.store(writer, "Key Helper");
		} catch (IOException e) {
			System.err.println("Key Helper: sozlamani saqlab bo'lmadi: " + e.getMessage());
		}
	}

	private static class HelperScreen extends Screen {
		private KeyMapping waiting; // hozir qaysi bind o'zgartirilyapti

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

			int side = Math.max(80, Math.min(140, width / 2 - 110));

			// O'ng tepada: bindlar
			addBindButton("Menyu", menuKey, 18, side);
			addBindButton("Helper", toggleKey, 42, side);
			addBindButton("Stat", statKey, 66, side);
			addBindButton("Naykl", nayklKey, 90, side);

			// Chap tomonda: funksiyalar
			addRenderableWidget(NeonButton.builder(label("Naykl", naykl), button -> {
				naykl = !naykl;
				button.setMessage(label("Naykl", naykl));
			}).bounds(6, 18, side, 20).build());
			addRenderableWidget(NeonButton.builder(label("Shash", shash), button -> {
				shash = !shash;
				button.setMessage(label("Shash", shash));
			}).bounds(6, 42, side, 20).build());
			addRenderableWidget(NeonButton.builder(Component.literal("Stuk: " + stukText()), button -> {
				stuk = (stuk + 1) % 3;
				button.setMessage(Component.literal("Stuk: " + stukText()));
			}).bounds(6, 66, side, 20).build());

			// Chap pastda: Berkit bo'limi
			addRenderableWidget(NeonButton.builder(label("Berkit", berkit),
							button -> minecraft.setScreen(new BerkitScreen()))
					.bounds(6, height - 26, side, 20).build());

			addRenderableWidget(NeonButton.builder(label("Mod", enabled), button -> {
				enabled = !enabled;
				button.setMessage(label("Mod", enabled));
			}).bounds(x, y + 82, 200, 20).build());

			addRenderableWidget(NeonButton.builder(label("O'yinchi", onPlayers), button -> {
				onPlayers = !onPlayers;
				button.setMessage(label("O'yinchi", onPlayers));
			}).bounds(x, y + 106, 200, 20).build());

			addRenderableWidget(NeonButton.builder(label("Mob", onMobs), button -> {
				onMobs = !onMobs;
				button.setMessage(label("Mob", onMobs));
			}).bounds(x, y + 130, 200, 20).build());

			addRenderableWidget(NeonButton.builder(Component.literal("Saqlash"), button -> onClose())
					.bounds(x, y + 158, 200, 20).build());

			addRenderableWidget(NeonButton.builder(Component.literal("Stat bo'limi"),
							button -> minecraft.setScreen(new StatScreen()))
					.bounds(x, y + 182, 200, 20).build());
		}

		private void addBindButton(String name, KeyMapping mapping, int y, int side) {
			Component text = waiting == mapping
					? Component.literal(name + ": > ? <")
					: Component.literal(name + ": ").append(mapping.getTranslatedKeyMessage());
			addRenderableWidget(NeonButton.builder(text, button -> {
				waiting = mapping;
				rebuildWidgets();
			}).bounds(width - side - 6, y, side, 20).build());
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (waiting == null) return super.keyPressed(event);
			// ESC bekor qiladi
			if (event.key() != GLFW.GLFW_KEY_ESCAPE) {
				waiting.setKey(InputConstants.getKey(event));
				KeyMapping.resetMapping();
				minecraft.options.save();
			}
			waiting = null;
			rebuildWidgets();
			return true;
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
			int side = Math.max(80, Math.min(140, width / 2 - 110));
			graphics.drawString(font, "Bindlar:", width - side - 6, 6, 0xFFFFFFFF);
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

	private static class BerkitScreen extends Screen {
		BerkitScreen() {
			super(Component.literal("Berkit"));
		}

		@Override
		protected void init() {
			int x = width / 2 - 100;
			int y = height / 2 - 40;

			addRenderableWidget(NeonButton.builder(Component.literal("Berkit: " + onOff(berkit)), button -> {
				berkit = !berkit;
				button.setMessage(Component.literal("Berkit: " + onOff(berkit)));
			}).bounds(x, y, 200, 20).build());

			EditBox nameBox = new EditBox(font, x, y + 26, 200, 20, Component.literal("Yangi nik"));
			nameBox.setMaxLength(32);
			nameBox.setValue(berkitText);
			nameBox.setResponder(value -> berkitText = value);
			addRenderableWidget(nameBox);

			addRenderableWidget(NeonButton.builder(Component.literal("Orqaga"),
							button -> minecraft.setScreen(new HelperScreen()))
					.bounds(x, y + 56, 200, 20).build());
		}

		@Override
		public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
			super.render(graphics, mouseX, mouseY, delta);
			graphics.drawCenteredString(font, title, width / 2, height / 2 - 58, 0xFFFFFFFF);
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

	// Hover animatsiyasi: 0 dan 1 gacha silliq o'zgaradi
	private static class Glow {
		private float value = 0;
		private long last = System.nanoTime();

		float update(boolean hovered) {
			long now = System.nanoTime();
			float seconds = Math.min((now - last) / 1_000_000_000f, 0.05f);
			last = now;
			value += ((hovered ? 1f : 0f) - value) * Math.min(1f, seconds * 12f);
			return value;
		}
	}

	// Ko'kdan (oddiy) binafshaga (hover) o'tadigan neon rang
	private static int neon(float t, int alpha) {
		int r = (int) Mth.lerp(t, 0, 200);
		int g = (int) Mth.lerp(t, 220, 80);
		int b = 255;
		return (alpha << 24) | (r << 16) | (g << 8) | b;
	}

	// Yumaloq burchakdagi qatorning chetdan surilishi
	private static int inset(int row, int height, int radius) {
		int edge = Math.min(row, height - 1 - row);
		if (edge >= radius) return 0;
		double d = radius - edge - 0.5;
		return radius - (int) Math.round(Math.sqrt(radius * radius - d * d));
	}

	private static void rounded(GuiGraphics graphics, int x, int y, int w, int h, int radius, int color) {
		for (int row = 0; row < h; row++) {
			int in = inset(row, h, radius);
			graphics.fill(x + in, y + row, x + w - in, y + row + 1, color);
		}
	}

	// Faqat chegara chizig'i (ichi shaffof qoladi)
	private static void outline(GuiGraphics graphics, int x, int y, int w, int h, int radius, int color) {
		for (int row = 0; row < h; row++) {
			int in = inset(row, h, radius);
			if (row == 0 || row == h - 1) {
				graphics.fill(x + in, y + row, x + w - in, y + row + 1, color);
				continue;
			}
			int next = Math.max(inset(row - 1, h, radius), inset(row + 1, h, radius));
			int thick = Math.max(1, next - in);
			graphics.fill(x + in, y + row, x + in + thick, y + row + 1, color);
			graphics.fill(x + w - in - thick, y + row, x + w - in, y + row + 1, color);
		}
	}

	// Shaffof shisha + neon yog'du
	private static void glass(GuiGraphics graphics, int x, int y, int w, int h, float t) {
		int radius = 5;
		// Tashqi yog'du
		outline(graphics, x - 2, y - 2, w + 4, h + 4, radius + 2, neon(t, (int) (12 + 40 * t)));
		outline(graphics, x - 1, y - 1, w + 2, h + 2, radius + 1, neon(t, (int) (30 + 70 * t)));
		// Shisha
		rounded(graphics, x, y, w, h, radius, ((int) (0x50 + 0x30 * t) << 24) | 0x101828);
		graphics.fill(x + radius, y + 1, x + w - radius, y + h / 2, ((int) (18 + 22 * t) << 24) | 0xFFFFFF);
		// Neon chegara
		outline(graphics, x, y, w, h, radius, neon(t, (int) (150 + 105 * t)));
	}

	private static class NeonButton extends AbstractWidget {
		private final java.util.function.Consumer<NeonButton> action;
		private final Glow glow = new Glow();

		private NeonButton(int x, int y, int w, int h, Component text, java.util.function.Consumer<NeonButton> action) {
			super(x, y, w, h, text);
			this.action = action;
		}

		static Builder builder(Component text, java.util.function.Consumer<NeonButton> action) {
			return new Builder(text, action);
		}

		static class Builder {
			private final Component text;
			private final java.util.function.Consumer<NeonButton> action;
			private int x, y, w, h;

			Builder(Component text, java.util.function.Consumer<NeonButton> action) {
				this.text = text;
				this.action = action;
			}

			Builder bounds(int x, int y, int w, int h) {
				this.x = x;
				this.y = y;
				this.w = w;
				this.h = h;
				return this;
			}

			NeonButton build() {
				return new NeonButton(x, y, w, h, text, action);
			}
		}

		@Override
		protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
			float t = glow.update(isHovered() || isFocused());
			glass(graphics, getX(), getY(), getWidth(), getHeight(), t);
			graphics.drawCenteredString(Minecraft.getInstance().font, getMessage(),
					getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, 0xFFFFFFFF);
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			action.accept(this);
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			if (active && visible && (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_SPACE)) {
				playDownSound(Minecraft.getInstance().getSoundManager());
				action.accept(this);
				return true;
			}
			return false;
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	// Music sozlamalaridagi kabi suriladigan slayder
	private static class IntSlider extends AbstractSliderButton {
		private final Glow glow = new Glow();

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
		public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
			float t = glow.update(isHovered() || isFocused());
			glass(graphics, getX(), getY(), getWidth(), getHeight(), t);
			// Surgich
			int knob = getX() + 3 + (int) (value * (getWidth() - 10));
			rounded(graphics, knob, getY() + 3, 4, getHeight() - 6, 2, neon(t, 0xFF));
			graphics.drawCenteredString(Minecraft.getInstance().font, getMessage(),
					getX() + getWidth() / 2, getY() + (getHeight() - 8) / 2, 0xFFFFFFFF);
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

			addRenderableWidget(NeonButton.builder(Component.literal("Stat: " + onOff(statOn)), button -> {
				statOn = !statOn;
				button.setMessage(Component.literal("Stat: " + onOff(statOn)));
			}).bounds(x, y, 200, 20).build());

			addRenderableWidget(new IntSlider(x, y + 26, "Masofa", 3, 6, range, v -> range = v));
			addRenderableWidget(new IntSlider(x, y + 52, "Tezlik", 0, 100, speed, v -> speed = v));

			// Mob va O'yinchilar tugmalari yonma-yon (ON/OFF)
			addRenderableWidget(NeonButton.builder(Component.literal("Mob: " + onOff(onMobs)), button -> {
				onMobs = !onMobs;
				button.setMessage(Component.literal("Mob: " + onOff(onMobs)));
			}).bounds(x, y + 78, 98, 20).build());

			addRenderableWidget(NeonButton.builder(Component.literal("O'yinchilar: " + onOff(onPlayers)), button -> {
				onPlayers = !onPlayers;
				button.setMessage(Component.literal("O'yinchilar: " + onOff(onPlayers)));
			}).bounds(x + 102, y + 78, 98, 20).build());

			addRenderableWidget(NeonButton.builder(Component.literal("Serverda: " + onOff(onServer)), button -> {
				onServer = !onServer;
				button.setMessage(Component.literal("Serverda: " + onOff(onServer)));
			}).bounds(x, y + 104, 200, 20).build());

			addRenderableWidget(NeonButton.builder(Component.literal("Orqaga"),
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