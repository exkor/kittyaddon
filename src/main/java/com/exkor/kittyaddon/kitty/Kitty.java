package com.exkor.kittyaddon.kitty;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import com.exkor.kittyaddon.animation.CaseOpening;
import com.exkor.kittyaddon.animation.DropTier;
import com.exkor.kittyaddon.config.KittyConfig;
import com.exkor.kittyaddon.gui.ClickGui;
import com.exkor.kittyaddon.fishgui.KittyMenuScreen;
import com.exkor.kittyaddon.kitty.KittySprite.Eyes;
import com.exkor.kittyaddon.kitty.KittySprite.Look;
import com.exkor.kittyaddon.kitty.KittySprite.Pose;
import com.exkor.kittyaddon.skyblock.OverdueTracker;
import com.exkor.kittyaddon.skyblock.SkyBlockState;
import com.exkor.kittyaddon.skyblock.Slayer;
import com.exkor.kittyaddon.skyblock.SlayerMobs;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fStack;

/**
 * The HUD cat. It sits in a corner (or wherever you drag it), blinks, swishes its tail and wanders around,
 * sometimes chasing a butterfly. It reacts to the game: hops with hearts on rare drops and goes wild on crazy
 * rare / RNGesus ones (batting the dropped item around, then sitting on it proudly), cheers when your slayer boss
 * dies, stares at the boss during the fight, hides with flat ears when you're low, sulks when a drop is very
 * overdue, gets hungry and dramatic over time, and falls asleep when you're AFK. Drops, kills and catches feed
 * it and give XP; levels unlock coats and hats (see {@link KittyData}). Click it with chat open to pet it,
 * drag it to move it.
 */
public final class Kitty {
	private enum Mood { IDLE, SLEEP, HAPPY, ECSTATIC, PET, EAT, SCARED, FOCUS, SAD }

	private static final long AFK_MS = 60_000;
	private static final float WANDER_RANGE = 130;
	private static final float WALK_SPEED = 22;
	private static final float CHASE_SPEED = 42;
	private static final long TOY_MS = 5200;
	private static final long SAVE_EVERY_MS = 60_000;
	/** Hunger lost per tick: one point every two minutes. */
	private static final float HUNGER_PER_TICK = 1F / 2400F;
	private static final String[] HEART = {".X.X.", "XXXXX", ".XXX.", "..X.."};

	private static Mood mood = Mood.IDLE;
	private static long moodStart;
	private static long moodUntil;
	private static long nextBlink = Util.getMillis() + 3000;
	private static long nextChatter = Util.getMillis() + 90_000;
	private static long nextWander = Util.getMillis() + 15_000;
	private static long nextSulk = Util.getMillis() + 60_000;
	private static long lastPetXp;
	private static long lastActive = Util.getMillis();
	private static Vec3 lastPos;
	private static float lastYaw;
	private static boolean bossFight;

	// Wandering
	private static float offsetX;
	private static Float targetX;
	private static boolean facingLeft;
	private static Butterfly butterfly;
	// Playing with a drop
	private static ItemStack toy;
	private static long toyStart;

	private static String bubble;
	private static long bubbleUntil;
	private static final List<Particle> particles = new ArrayList<>();
	private static long lastFrame = Util.getMillis();
	private static boolean dirty;
	private static long lastSave;

	// Where it was drawn, for petting and dragging
	private static int boundsX;
	private static int boundsY;
	private static int boundsW;
	private static int boundsH;
	private static boolean pressed;
	private static boolean dragging;
	private static double pressX;
	private static double pressY;
	private static float grabDx;
	private static float grabDy;

	private Kitty() {
	}

	public static void register() {
		KittyData.load();
		// Pet it by clicking, move it by dragging: with chat or the click GUI open (the HUD shows behind both)
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof ChatScreen || screen instanceof ClickGui || screen instanceof KittyMenuScreen) {
				hookMouse(screen);
			}
		});
	}

	private static void hookMouse(Screen screen) {
		ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
			if (!KittyConfig.get().kitty || click.button() != 0 || !inBounds(click.x(), click.y())) {
				return true;
			}
			pressed = true;
			dragging = false;
			pressX = click.x();
			pressY = click.y();
			grabDx = (float) (click.x() - homeX(s.width) - offsetX);
			grabDy = (float) (click.y() - groundY(s.height));
			return false;
		});
		ScreenMouseEvents.allowMouseDrag(screen).register((s, click, dx, dy) -> {
			if (!pressed) {
				return true;
			}
			if (Math.abs(click.x() - pressX) + Math.abs(click.y() - pressY) > 4) {
				dragging = true;
			}
			if (dragging) {
				KittyConfig config = KittyConfig.get();
				int scale = scale();
				// Stored as the home spot's left edge and ground line, as fractions of the screen
				float left = (float) Mth.clamp(click.x() - grabDx, 4, s.width - 16 * scale - 4);
				float ground = (float) Mth.clamp(click.y() - grabDy, 15 * scale + 20, s.height - 4);
				config.kittyX = left / s.width;
				config.kittyY = ground / s.height;
				offsetX = 0;
				targetX = null;
			}
			return false;
		});
		ScreenMouseEvents.allowMouseRelease(screen).register((s, click) -> {
			if (!pressed) {
				return true;
			}
			pressed = false;
			if (dragging) {
				KittyConfig.save();
				say("here?", 1200);
			} else {
				pet();
			}
			return false;
		});
	}

	private static boolean inBounds(double x, double y) {
		return x >= boundsX && x < boundsX + boundsW && y >= boundsY && y < boundsY + boundsH;
	}

	// ---- Reactions and rewards ----

	/** A drop or case opening: hearts, or a full freak-out for crazy rare and up, and it plays with the item. */
	public static void react(DropTier tier, ItemStack icon, String item, String odds) {
		if (!KittyConfig.get().kitty) {
			return;
		}
		boolean wild = tier.ordinal() >= DropTier.CRAZY_RARE.ordinal();
		setMood(wild ? Mood.ECSTATIC : Mood.HAPPY, wild ? 5000 : 3000);
		lastActive = Util.getMillis();
		say(switch (tier) {
			case RARE -> "mrrp!";
			case VERY_RARE -> "meow!!";
			case CRAZY_RARE -> "MEOW!!!";
			case RNGESUS -> "MEOWWW!!!";
		}, wild ? 3000 : 2000);
		meow(wild ? 1.4F : 1.2F);
		if (icon != null && !icon.isEmpty()) {
			toy = icon;
			toyStart = Util.getMillis();
			targetX = null;
			butterfly = null;
		}

		// Stats and unlocks only count for real drops, not singleplayer tests
		if (Minecraft.getInstance().hasSingleplayerServer()) {
			return;
		}
		KittyData data = KittyData.get();
		data.celebrate(tier, item, odds);
		dirty = true;
		if (tier == DropTier.RNGESUS) {
			unlock(KittySprite.Accessory.CROWN);
		}
		if (item != null && item.contains("Necron")) {
			unlock(KittySprite.Accessory.NECRON_HELMET);
		}
		reward(switch (tier) {
			case RARE -> 10;
			case VERY_RARE -> 25;
			case CRAZY_RARE -> 60;
			case RNGESUS -> 150;
		}, 15);
	}

	/** Your slayer boss died. */
	public static void onBossKilled() {
		if (!KittyConfig.get().kitty) {
			return;
		}
		setMood(Mood.HAPPY, 2000);
		say(ThreadLocalRandom.current().nextBoolean() ? "gg!" : "got 'em!", 1600);
		reward(8, 10);
	}

	/** You caught a sea creature (rare ones are worth more). */
	public static void onCatch(boolean rare) {
		reward(rare ? 20 : 1, 3);
	}

	/** You caught a trophy fish. */
	public static void onTrophyFish(String tier) {
		reward(switch (tier) {
			case "DIAMOND" -> 50;
			case "GOLD" -> 15;
			case "SILVER" -> 2;
			default -> 1;
		}, 3);
	}

	private static void reward(int xp, float food) {
		// Only real progress counts, not singleplayer tests
		if (!KittyConfig.get().kitty || Minecraft.getInstance().hasSingleplayerServer()) {
			return;
		}
		KittyData data = KittyData.get();
		int before = data.level();
		data.xp += xp;
		feed(food);
		int after = data.level();
		if (after > before) {
			levelUp(after);
		}
		dirty = true;
	}

	private static void feed(float food) {
		KittyData data = KittyData.get();
		boolean wasHungry = data.hunger < 50;
		data.hunger = Math.min(100, data.hunger + food);
		if (wasHungry && mood == Mood.IDLE) {
			setMood(Mood.EAT, 1200);
			say("nom!", 1200);
		}
	}

	private static void levelUp(int level) {
		KittyData data = KittyData.get();
		setMood(Mood.ECSTATIC, 3500);
		say("LEVEL " + level + "!", 3000);
		List<String> unlocks = new ArrayList<>();
		for (KittySprite.Coat coat : KittySprite.Coat.values()) {
			if (coat.level == level) {
				unlocks.add(coat.label + " coat");
			}
		}
		for (KittySprite.Accessory accessory : KittySprite.Accessory.values()) {
			if (accessory.level() == level) {
				unlocks.add(accessory.label);
			}
		}
		var message = Component.literal(data.name + " reached level " + level + "!").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD);
		if (!unlocks.isEmpty()) {
			message.append(Component.literal(" Unlocked: " + String.join(", ", unlocks) + " (/kittyaddon kitty)")
					.withStyle(ChatFormatting.GRAY).withStyle(s -> s.withBold(false)));
		}
		Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(message);
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.6F, 0.6F));
	}

	private static void unlock(KittySprite.Accessory accessory) {
		KittyData data = KittyData.get();
		if (data.unlocked.add(accessory.name())) {
			dirty = true;
			Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component.literal(data.name + " unlocked the " + accessory.label
					+ "! Put it on in /kittyaddon kitty").withStyle(ChatFormatting.LIGHT_PURPLE));
		}
	}

	public static void pet() {
		setMood(Mood.PET, 2200);
		lastActive = Util.getMillis();
		say(KittyData.get().hunger < 30 ? "purr... (hungry)" : "purr~", 1800);
		for (int i = 0; i < 4; i++) {
			spawnHeart();
		}
		KittyData data = KittyData.get();
		data.petted++;
		dirty = true;
		if (Util.getMillis() - lastPetXp > 30_000) {
			lastPetXp = Util.getMillis();
			reward(2, 0);
		}
		if (KittyConfig.get().sounds) {
			Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.CAT_PURR_BABY.value(), 1.0F, 0.9F));
		}
	}

	private static void meow(float pitch) {
		if (KittyConfig.get().sounds) {
			Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.CAT_AMBIENT_BABY.value(), pitch, 0.6F));
		}
	}

	/** For /kittyaddon kitty &lt;mood&gt;. Previews don't give XP, except "levelup" which is only for show. */
	public static boolean preview(String what) {
		long now = Util.getMillis();
		switch (what) {
			case "happy" -> react(DropTier.VERY_RARE, new ItemStack(net.minecraft.world.item.Items.DIAMOND), null, null);
			case "wild" -> react(DropTier.RNGESUS, new ItemStack(net.minecraft.world.item.Items.NETHER_STAR), null, null);
			case "pet" -> pet();
			case "sleep" -> {
				lastActive = now - AFK_MS;
				mood = Mood.IDLE;
			}
			case "scared" -> setMood(Mood.SCARED, 3000);
			case "sad" -> {
				setMood(Mood.SAD, 4000);
				say("so dry...", 3000);
			}
			case "walk" -> nextWander = 0;
			case "butterfly" -> startWander(true);
			case "hungry" -> {
				KittyData.get().hunger = 8;
				nextChatter = 0;
			}
			case "levelup" -> levelUp(KittyData.get().level());
			default -> {
				return false;
			}
		}
		return true;
	}

	private static void setMood(Mood next, long ms) {
		mood = next;
		moodStart = Util.getMillis();
		moodUntil = moodStart + ms;
	}

	private static void say(String text, long ms) {
		bubble = text;
		bubbleUntil = Util.getMillis() + ms;
	}

	// ---- Per tick ----

	/** Called every client tick: hunger, saving, and moods from the game state. */
	public static void tick() {
		Minecraft client = Minecraft.getInstance();
		if (!KittyConfig.get().kitty || client.player == null) {
			return;
		}
		KittyData data = KittyData.get();
		if (!client.isPaused()) {
			data.hunger = Math.max(0, data.hunger - HUNGER_PER_TICK);
		}
		if (dirty && Util.getMillis() - lastSave > SAVE_EVERY_MS) {
			lastSave = Util.getMillis();
			dirty = false;
			KittyData.save();
		}

		// Boss fight start/end
		boolean fighting = Slayer.state() == Slayer.State.BOSS;
		if (bossFight && !fighting && Slayer.state() == Slayer.State.SLAIN) {
			onBossKilled();
		}
		bossFight = fighting;
	}

	/** Saves now, e.g. when leaving a world. */
	public static void flush() {
		if (dirty) {
			dirty = false;
			KittyData.save();
		}
	}

	// ---- Drawing ----

	private static int scale() {
		return Mth.clamp(KittyConfig.get().kittyScale, 1, 6);
	}

	/** Left edge of the cat's home spot. */
	private static float homeX(int screenWidth) {
		KittyConfig config = KittyConfig.get();
		int size = 16 * scale();
		if (config.kittyX >= 0) {
			return Mth.clamp(config.kittyX * screenWidth, 4, screenWidth - size - 4);
		}
		return config.kittyCorner == KittySprite.Corner.BOTTOM_LEFT ? 6 : screenWidth - size - 6;
	}

	/** Where its feet are. */
	private static float groundY(int screenHeight) {
		KittyConfig config = KittyConfig.get();
		if (config.kittyY >= 0) {
			return Mth.clamp(config.kittyY * screenHeight, 15 * scale() + 20, screenHeight - 4);
		}
		return screenHeight - 6;
	}

	/** Which way it wanders: toward the middle of the screen. */
	private static int inward(int screenWidth) {
		return homeX(screenWidth) > screenWidth / 2F ? -1 : 1;
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		KittyConfig config = KittyConfig.get();
		// During a case opening it's on the case instead
		if (!config.kitty || client.gui.hud.isHidden() || client.player == null || CaseOpening.isActive()) {
			return;
		}
		long now = Util.getMillis();
		float dt = Math.min((now - lastFrame) / 1000F, 0.1F);
		lastFrame = now;
		updateMood(client, now);

		int s = scale();
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		float home = homeX(width);
		float ground = groundY(height);
		updateWander(now, dt, width, s);

		// Center of the cat's body
		float cx = home + offsetX + 7 * s;
		boolean playing = toy != null && now - toyStart < TOY_MS;
		if (!playing) {
			toy = null;
		}
		boolean walking = targetX != null && !playing;
		Pose pose = walking ? ((now / (butterfly != null ? 100 : 160)) % 2 == 0 ? Pose.WALK_A : Pose.WALK_B)
				: mood == Mood.SCARED ? Pose.SCARED : Pose.SIT;

		long toyT = now - toyStart;
		int toyDir = inward(width);
		float toyX = cx + toyDir * (9 * s + 4);
		float lift = 0;
		if (playing) {
			if (toyT >= 600 && toyT < 2800) {
				pose = (toyT / 220) % 2 == 0 ? Pose.BAT : Pose.SIT;
				facingLeft = toyDir < 0;
			} else if (toyT >= 2800) {
				// Sits on its prize
				toyX = cx;
				lift = 13;
			}
		}

		long t = now - moodStart;
		float hop = 0;
		float spin = 0;
		float shake = 0;
		switch (mood) {
			case HAPPY -> hop = Math.abs(Mth.sin(t / 160F)) * 5 * s / 2F;
			case ECSTATIC -> {
				hop = Math.abs(Mth.sin(t / 130F)) * 9 * s / 2F;
				if (t > 300 && t < 900) {
					spin = (t - 300) / 600F * 360F;
				}
				if (chance(10, dt)) {
					spawnSparkle(s);
				}
			}
			case SCARED -> shake = (now / 40) % 2 == 0 ? -0.6F * s : 0.6F * s;
			case EAT -> hop = (now / 150) % 2 == 0 ? s : 0;
			default -> {
			}
		}
		if (butterfly != null && walking && Math.abs(butterfly.x - cx) < 10 * s && (now / 600) % 3 == 0) {
			// Pounce!
			hop = Math.max(hop, Math.abs(Mth.sin(now / 90F)) * 6 * s / 2F);
		}
		if (mood == Mood.HAPPY && chance(3, dt)) {
			spawnHeart();
		}
		if (mood == Mood.SLEEP && chance(0.6F, dt)) {
			particles.add(new Particle(Particle.Kind.ZZZ, 10 * s, -2 * s, 6, -10, 2.2F));
		}

		// The dropped item: falls in with a bounce, gets batted around, then sat on
		if (playing) {
			float fall = Math.min(toyT / 600F, 1F);
			float bounce = fall < 1 ? (1 - fall) * (1 - fall) * 60 : 0;
			float nudge = toyT >= 600 && toyT < 2800 ? Mth.sin(toyT / 110F) * 2.5F * s / 2F : 0;
			float fade = toyT > TOY_MS - 400 ? (TOY_MS - toyT) / 400F : 1F;
			if (fade > 0.05F) {
				Matrix3x2fStack pose2 = graphics.pose();
				pose2.pushMatrix();
				pose2.translate(toyX + nudge, ground - 8 - bounce);
				pose2.scale(fade, fade);
				pose2.rotate(toyT >= 600 && toyT < 2800 ? Mth.sin(toyT / 140F) * 0.4F : 0F);
				graphics.item(toy, -8, -8);
				pose2.popMatrix();
			}
		}

		// Shadow
		float shadow = 1F - Math.min(hop / (10F * s), 0.6F);
		int shadowW = (int) (12 * s * shadow);
		graphics.fill((int) cx - shadowW / 2, (int) ground - s / 2 - 1, (int) cx + shadowW / 2, (int) ground + s / 2, 0x50000000);

		Look look = new Look(coat(), accessory(), eyes(now, cx, client), mood == Mood.HAPPY || mood == Mood.ECSTATIC || mood == Mood.EAT && (now / 150) % 2 == 0,
				tailUp(now), mood == Mood.SAD, pose.walking() ? facingLeft : pose == Pose.BAT && facingLeft);
		int artLeft = pose.walking() ? (facingLeft ? 12 : 9) : 7;
		float drawX = cx - artLeft * s + shake;
		float drawY = ground - pose.height * s - hop - lift;

		Matrix3x2fStack matrices = graphics.pose();
		matrices.pushMatrix();
		matrices.translate(drawX, drawY);
		if (spin != 0) {
			matrices.translate(artLeft * s, pose.height * s / 2F);
			matrices.rotate((float) Math.toRadians(spin));
			matrices.translate(-artLeft * s, -pose.height * s / 2F);
		}
		if (mood == Mood.PET) {
			float squash = 1F - 0.06F * Math.abs(Mth.sin(t / 120F));
			matrices.translate(artLeft * s, pose.height * s);
			matrices.scale(1F / squash * 0.5F + 0.5F, squash);
			matrices.translate(-artLeft * s, -pose.height * s);
		}
		if (mood == Mood.SLEEP) {
			float breathe = 1F + 0.03F * Mth.sin(now / 700F);
			matrices.translate(0, pose.height * s);
			matrices.scale(1F, breathe);
			matrices.translate(0, -pose.height * s);
		}
		KittySprite.draw(graphics, pose, look, s, now);
		matrices.popMatrix();

		boundsX = (int) (cx - 8 * s);
		boundsY = (int) (ground - 16 * s);
		boundsW = 16 * s;
		boundsH = 16 * s;

		if (butterfly != null) {
			butterfly.render(graphics, now, s);
		}
		renderParticles(graphics, (int) (cx - 8 * s), (int) (ground - 15 * s), dt, s);
		if (config.kittyShowName) {
			Font font = client.font;
			String name = KittyData.get().name;
			graphics.text(font, name, (int) cx - font.width(name) / 2, (int) (drawY - 8 - (accessory() != KittySprite.Accessory.NONE ? 6 * s : 0)),
					0xC0FFFFFF, true);
		}
		renderBubble(graphics, client.font, (int) cx, (int) (drawY - (config.kittyShowName ? 10 : 0) - (accessory() != KittySprite.Accessory.NONE ? 6 * s : 0)), now);
	}

	private static KittySprite.Coat coat() {
		KittySprite.Coat coat = KittyConfig.get().kittyCoat;
		return coat != null && KittyData.get().hasCoat(coat) ? coat : KittySprite.Coat.BLACK;
	}

	private static KittySprite.Accessory accessory() {
		KittySprite.Accessory accessory = KittyConfig.get().kittyAccessory;
		return accessory != null && KittyData.get().hasAccessory(accessory) ? accessory : KittySprite.Accessory.NONE;
	}

	private static boolean tailUp(long now) {
		long period = switch (mood) {
			case SLEEP, SCARED -> Long.MAX_VALUE;
			case HAPPY, PET, EAT -> 180;
			case ECSTATIC -> 110;
			case FOCUS -> 120;
			default -> targetX != null ? 250 : 900;
		};
		return period != Long.MAX_VALUE && (now / period) % 2 == 0 || mood == Mood.SCARED;
	}

	private static Eyes eyes(long now, float cx, Minecraft client) {
		boolean onToy = toy != null && now - toyStart >= 2800;
		return switch (mood) {
			case SLEEP -> Eyes.CLOSED;
			case HAPPY, PET, EAT -> Eyes.HAPPY;
			case ECSTATIC -> Eyes.STARS;
			case SCARED -> Eyes.WIDE;
			case SAD -> Eyes.SAD;
			case FOCUS -> bossOnLeft(client) ? Eyes.LOOK_LEFT : Eyes.LOOK_RIGHT;
			case IDLE -> {
				if (onToy) {
					yield Eyes.HAPPY;
				}
				if (now > nextBlink + 140) {
					nextBlink = now + 2500 + ThreadLocalRandom.current().nextInt(3500);
				}
				yield now >= nextBlink ? Eyes.CLOSED : Eyes.OPEN;
			}
		};
	}

	/** Whether your boss is to the left of where you're looking, so the cat stares the right way. */
	private static boolean bossOnLeft(Minecraft client) {
		LivingEntity boss = SlayerMobs.boss();
		if (boss == null || client.player == null) {
			return false;
		}
		Vec3 to = boss.position().subtract(client.player.position());
		double angle = Math.toDegrees(Math.atan2(-to.x, to.z));
		return Mth.wrapDegrees(angle - client.player.getYRot()) < 0;
	}

	private static void updateMood(Minecraft client, long now) {
		Vec3 pos = client.player.position();
		float yaw = client.player.getYRot();
		// Only moving or looking around counts: sitting in a menu for a minute is AFK enough for a cat
		if (lastPos == null || pos.distanceToSqr(lastPos) > 0.01 || Math.abs(yaw - lastYaw) > 1) {
			lastActive = now;
			lastPos = pos;
			lastYaw = yaw;
		}
		boolean timed = mood == Mood.HAPPY || mood == Mood.ECSTATIC || mood == Mood.PET || mood == Mood.EAT || mood == Mood.SAD
				|| mood == Mood.SCARED && now < moodUntil;
		if (timed && now <= moodUntil) {
			return;
		}

		KittyData data = KittyData.get();
		boolean lowHealth = client.player.isAlive() && client.player.getHealth() < client.player.getMaxHealth() * 0.3F;
		if (lowHealth) {
			if (mood != Mood.SCARED) {
				say("eep!", 1000);
				targetX = null;
			}
			mood = Mood.SCARED;
			moodUntil = 0;
			return;
		}
		if (Slayer.state() == Slayer.State.BOSS) {
			mood = Mood.FOCUS;
			targetX = null;
			return;
		}
		if (mood == Mood.FOCUS || mood == Mood.SCARED || timed) {
			mood = Mood.IDLE;
		}

		if (mood == Mood.IDLE && now - lastActive > AFK_MS) {
			mood = Mood.SLEEP;
			moodStart = now;
			targetX = null;
			butterfly = null;
		} else if (mood == Mood.SLEEP && now - lastActive < 1000) {
			mood = Mood.IDLE;
			say("*yawn*", 1500);
		}
		if (mood != Mood.IDLE) {
			return;
		}

		// Sulks now and then while something is very overdue, or when it's starving
		if (now > nextSulk) {
			nextSulk = now + 180_000 + ThreadLocalRandom.current().nextInt(120_000);
			if (veryOverdue()) {
				setMood(Mood.SAD, 4000);
				say("so dry...", 3000);
				return;
			}
		}
		if (now > nextChatter) {
			nextChatter = now + 100_000 + ThreadLocalRandom.current().nextInt(120_000);
			if (data.hunger < 10) {
				setMood(Mood.SAD, 4000);
				say("I'm wasting away...", 3000);
			} else if (data.hunger < 30) {
				say("feed me...", 2000);
			} else if (data.hunger > 70) {
				say("purr", 1500);
			} else {
				say(ThreadLocalRandom.current().nextBoolean() ? "meow" : "mrrp?", 1500);
			}
		}
	}

	/** Whether something for what you're doing is at twice its odds or more. */
	private static boolean veryOverdue() {
		if (!SkyBlockState.isOnSkyBlock()) {
			return false;
		}
		OverdueTracker.Activity activity = OverdueTracker.currentActivity();
		return activity != null && OverdueTracker.rows(activity, 5).stream().anyMatch(r -> r.ratio() != null && r.ratio() >= 2);
	}

	// ---- Wandering ----

	private static void updateWander(long now, float dt, int width, int s) {
		if (mood != Mood.IDLE || toy != null) {
			if (mood != Mood.IDLE) {
				targetX = null;
			}
			return;
		}
		if (targetX == null && now > nextWander) {
			startWander(ThreadLocalRandom.current().nextFloat() < 0.35F);
		}
		if (butterfly != null) {
			butterfly.update(now, dt);
			targetX = butterfly.x - homeX(width) - 7 * s;
			if (butterfly.gone(now)) {
				butterfly = null;
				// Wander back home after the chase
				targetX = 0F;
			}
		}
		if (targetX == null) {
			return;
		}
		float range = WANDER_RANGE * inward(width);
		targetX = range < 0 ? Mth.clamp(targetX, range, 0) : Mth.clamp(targetX, 0, range);
		float speed = (butterfly != null ? CHASE_SPEED : WALK_SPEED) * dt;
		float diff = targetX - offsetX;
		if (Math.abs(diff) <= speed) {
			offsetX = targetX;
			if (butterfly == null) {
				targetX = null;
				nextWander = now + 20_000 + ThreadLocalRandom.current().nextInt(25_000);
			}
		} else {
			offsetX += Math.signum(diff) * speed;
			facingLeft = diff < 0;
		}
	}

	private static void startWander(boolean chase) {
		Minecraft client = Minecraft.getInstance();
		int width = client.getWindow().getGuiScaledWidth();
		int height = client.getWindow().getGuiScaledHeight();
		int dir = inward(width);
		ThreadLocalRandom random = ThreadLocalRandom.current();
		if (chase) {
			float start = homeX(width) + dir * (40 + random.nextFloat() * 60);
			butterfly = new Butterfly(start, groundY(height) - 30, Util.getMillis(), dir);
			targetX = 0F;
		} else {
			// Out toward the middle, or back home if it's already out
			targetX = Math.abs(offsetX) > 20 && random.nextBoolean() ? 0F : dir * random.nextFloat() * WANDER_RANGE;
		}
		nextWander = Util.getMillis() + 30_000;
	}

	// ---- Case opening cameo ----

	/**
	 * Draws the cat for the case opening at (x, y) (its feet), {@code s} pixels per art pixel: watching the reel,
	 * then happy (or starry-eyed for a gold) once it lands.
	 */
	public static void drawCameo(GuiGraphicsExtractor graphics, float x, float y, int s, boolean landed, boolean gold, long t, float alpha) {
		if (!KittyConfig.get().kitty || alpha <= 0.05F) {
			return;
		}
		long now = Util.getMillis();
		Eyes eyes = landed ? (gold ? Eyes.STARS : Eyes.HAPPY) : (now / 400) % 2 == 0 ? Eyes.LOOK_LEFT : Eyes.LOOK_RIGHT;
		float hop = landed ? Math.abs(Mth.sin(t / (gold ? 120F : 170F))) * (gold ? 8 : 4) * s / 2F : 0;
		Look look = new Look(coat(), accessory(), eyes, landed, (now / (landed ? 140 : 600)) % 2 == 0, false, false);
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x - 7 * s, y - Pose.SIT.height * s - hop);
		KittySprite.draw(graphics, Pose.SIT, look, s, now);
		pose.popMatrix();
	}

	/** Draws the cat sitting still, for the wardrobe and previews. */
	public static void drawPortrait(GuiGraphicsExtractor graphics, KittySprite.Coat coat, KittySprite.Accessory accessory, Eyes eyes, int s) {
		KittySprite.draw(graphics, Pose.SIT, new Look(coat, accessory, eyes, false, (Util.getMillis() / 900) % 2 == 0, false, false),
				s, Util.getMillis());
	}

	/** The live expression, for the wardrobe's big portrait. */
	public static Eyes currentEyes() {
		long now = Util.getMillis();
		if (now > nextBlink + 140) {
			nextBlink = now + 2500 + ThreadLocalRandom.current().nextInt(3500);
		}
		return mood == Mood.PET ? Eyes.HAPPY : now >= nextBlink ? Eyes.CLOSED : Eyes.OPEN;
	}

	// ---- Particles and speech ----

	/** True on average {@code perSecond} times a second, whatever the frame rate. */
	private static boolean chance(float perSecond, float dt) {
		return ThreadLocalRandom.current().nextFloat() < perSecond * dt;
	}

	private static void spawnHeart() {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		int s = scale();
		particles.add(new Particle(Particle.Kind.HEART, 16 * s * (0.2F + random.nextFloat() * 0.6F), 3 * s,
				random.nextFloat() * 16 - 8, -18 - random.nextFloat() * 12, 1.6F));
	}

	private static void spawnSparkle(int s) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		// Around the cat rather than over its face
		float side = random.nextBoolean() ? -0.25F + random.nextFloat() * 0.3F : 0.95F + random.nextFloat() * 0.3F;
		particles.add(new Particle(Particle.Kind.SPARKLE, 16 * s * side, 15 * s * random.nextFloat(),
				random.nextFloat() * 60 - 30, -random.nextFloat() * 50, 0.8F));
	}

	private static void renderParticles(GuiGraphicsExtractor graphics, int x, int y, float dt, int s) {
		Font font = Minecraft.getInstance().font;
		Iterator<Particle> it = particles.iterator();
		while (it.hasNext()) {
			Particle p = it.next();
			p.life -= dt;
			if (p.life <= 0) {
				it.remove();
				continue;
			}
			p.x += p.vx * dt;
			p.y += p.vy * dt;
			float alpha = Math.min(p.life / 0.5F, 1F);
			int px = x + (int) p.x;
			int py = y + (int) p.y;
			switch (p.kind) {
				case HEART -> {
					int size = Math.max(1, s / 2);
					for (int r = 0; r < HEART.length; r++) {
						for (int c = 0; c < HEART[r].length(); c++) {
							if (HEART[r].charAt(c) == 'X') {
								graphics.fill(px + c * size, py + r * size, px + c * size + size, py + r * size + size, argb(alpha, 0xFF4F8F));
							}
						}
					}
				}
				case SPARKLE -> graphics.fill(px, py, px + s, py + s, argb(alpha, Mth.hsvToRgb((p.life * 2) % 1F, 0.6F, 1F)));
				case ZZZ -> graphics.text(font, p.life > 1.2F ? "z" : "Z", px, py, argb(alpha, 0xC8C8FF), true);
			}
		}
	}

	private static void renderBubble(GuiGraphicsExtractor graphics, Font font, int cx, int top, long now) {
		if (bubble == null || now > bubbleUntil) {
			return;
		}
		int w = font.width(bubble) + 8;
		int bx = Mth.clamp(cx - w / 2, 2, graphics.guiWidth() - w - 2);
		int by = top - 18 - (mood == Mood.ECSTATIC ? 10 : 0);
		graphics.fill(bx, by, bx + w, by + 13, 0xF0FFFFFF);
		graphics.outline(bx, by, w, 13, 0xFF222222);
		graphics.fill(cx - 1, by + 13, cx + 2, by + 15, 0xF0FFFFFF);
		graphics.text(font, bubble, bx + 4, by + 3, mood == Mood.ECSTATIC ? 0xFFFF2F8F : 0xFF222222, false);
	}

	private static int argb(float alpha, int rgb) {
		return (int) (Mth.clamp(alpha, 0, 1) * 255) << 24 | rgb & 0xFFFFFF;
	}

	/** Mood summary for the stats card. */
	public static String moodName() {
		return switch (mood) {
			case IDLE -> KittyData.get().hunger < 30 ? "Hungry" : "Content";
			case SLEEP -> "Napping";
			case HAPPY, PET, EAT -> "Happy";
			case ECSTATIC -> "Ecstatic";
			case SCARED -> "Scared";
			case FOCUS -> "Focused";
			case SAD -> "Sulking";
		};
	}

	private static final class Particle {
		enum Kind { HEART, SPARKLE, ZZZ }

		final Kind kind;
		float x;
		float y;
		final float vx;
		final float vy;
		float life;

		Particle(Kind kind, float x, float y, float vx, float vy, float life) {
			this.kind = kind;
			this.x = x;
			this.y = y;
			this.vx = vx;
			this.vy = vy;
			this.life = life;
		}
	}

	/** A butterfly that flutters along for the cat to chase, then flies off. */
	private static final class Butterfly {
		private static final long LIFE_MS = 7000;
		float x;
		float y;
		final float baseY;
		final long born;
		final int dir;
		final int color = Mth.hsvToRgb(ThreadLocalRandom.current().nextFloat(), 0.5F, 1F);

		Butterfly(float x, float y, long born, int dir) {
			this.x = x;
			this.y = y;
			this.baseY = y;
			this.born = born;
			this.dir = dir;
		}

		void update(long now, float dt) {
			float age = (now - born) / 1000F;
			// Drifts in a lazy zigzag, then flies up and away at the end
			x += Mth.sin(age * 1.7F) * 30 * dt * dir;
			y = baseY + Mth.sin(age * 3.1F) * 8 - (now - born > LIFE_MS - 1500 ? (now - born - (LIFE_MS - 1500)) / 15F : 0);
		}

		boolean gone(long now) {
			return now - born > LIFE_MS;
		}

		void render(GuiGraphicsExtractor graphics, long now, int s) {
			boolean open = (now / 120) % 2 == 0;
			int px = (int) x;
			int py = (int) y;
			int u = Math.max(1, s / 2);
			int c = 0xFF000000 | color;
			if (open) {
				graphics.fill(px - 2 * u, py - u, px, py + u, c);
				graphics.fill(px + u, py - u, px + 3 * u, py + u, c);
			} else {
				graphics.fill(px - u, py - u, px, py + u, c);
				graphics.fill(px + u, py - u, px + 2 * u, py + u, c);
			}
			graphics.fill(px, py - u, px + u, py + u, 0xFF222222);
		}
	}
}
