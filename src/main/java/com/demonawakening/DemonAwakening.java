package com.demonawakening;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.DamageUtil;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** ฝั่งเซิร์ฟเวอร์ (รวมถึง Singleplayer): ตรวจเลือด, ให้พลัง, นับการฆ่า, เปิด/ปิดพลัง */
public class DemonAwakening implements ModInitializer {
	public static final String MOD_ID = "demon_awakening";

	public static final Identifier S2C_PROMPT = new Identifier(MOD_ID, "prompt");
	public static final Identifier S2C_STATE  = new Identifier(MOD_ID, "state");
	public static final Identifier S2C_SELF   = new Identifier(MOD_ID, "self");
	public static final Identifier C2S_ANSWER = new Identifier(MOD_ID, "answer");
	public static final Identifier C2S_TOGGLE = new Identifier(MOD_ID, "toggle");
	public static final Identifier C2S_DASH   = new Identifier(MOD_ID, "dash");     // สกิลวาบ
	public static final Identifier S2C_WARP   = new Identifier(MOD_ID, "warp");     // วงเวทที่จุดวาป (ground xyz + หน่วงกี่ tick)
	public static final Identifier S2C_GSTATE = new Identifier(MOD_ID, "gstate");   // สถานะสกิล G + คูลดาวน์ (ส่งให้เจ้าของ)
	public static final Identifier C2S_CIRCLE = new Identifier(MOD_ID, "circle");   // สกิลวงเวทใหญ่ตามตัว
	public static final Identifier S2C_CIRCLE = new Identifier(MOD_ID, "circlefx"); // uuid + วงเวทใหญ่เปิดอยู่หรือไม่

	// ===== ค่าปรับแต่ง =====
	public static final float  PROMPT_HEALTH = 6.0f;    // เลือด <= 3 หัวใจ จะมีคำเชิญปีศาจเด้ง
	public static final float  LOW_HEALTH = 2.0f;       // เลือด <= 1 หัวใจ (ตอนมีพลัง) จะไม่ตาย
	public static final int    KILL_GOAL = 66;          // ครบแล้ว: ฆ่าแล้วเลือดเด้งเต็ม + ปลดล็อกปุ่มเปิด/ปิดพลัง
	public static final double SPEED_BONUS = 0.6;       // +60% ความเร็ว
	public static final double ATTACK_BONUS = 10.0;     // +10 ดาเมจ (5 หัวใจ)
	public static final double KNOCKBACK_RESIST = 0.6;  // ความอึด: ต้านแรงสะท้อน
	// สกิลวาป (ปุ่ม G): กด → วงเวทกางออก → โหมดสเปกเตเตอร์บินไปเลือกจุด → กดอีกครั้ง → วงเวทกางออก → กลับโหมดเดิม
	public static final int    G_IDLE = 0, G_ENTER = 1, G_SELECT = 2, G_EXIT = 3;
	public static final int    G_ANIM = 30;             // วงเวทกางออก 1.5 วินาที
	public static final int    WARP_COOLDOWN = 100;     // คูลดาวน์ 5 วินาที (เริ่มนับหลังกลับโหมดเดิม)
	// สกิลวงเวทใหญ่ (ปุ่ม H): วงเวทตามตัว ทำดาเมจมอนสเตอร์ในวง
	public static final double CIRCLE_RADIUS = 15.0;    // รัศมีวง (บล็อก) 15 = วงกว้าง 30 บล็อก
	public static final float  CIRCLE_DAMAGE = 50f;     // ดาเมจต่อมอนสเตอร์ต่อครั้ง
	public static final int    CIRCLE_GROW = 30;        // วงค่อยๆ กางออกใน 1.5 วินาที
	public static final int    CIRCLE_TICK = 20;        // ทำดาเมจทุก 1 วินาที
	public static final int    CIRCLE_DURATION = 300;   // วงเวทอยู่เต็มวง 15 วินาที (ครบเวลาคูลดาวน์พอดี)
	public static final int    CIRCLE_SHRINK = 30;      // แล้วค่อยๆ เล็กลงและหายไปใน 1.5 วินาที
	public static final int    CIRCLE_COOLDOWN = 300;   // คูลดาวน์ 15 วินาที (เริ่มนับตอนใช้)
	public static final int    RESISTANCE_LEVEL = 2;    // ความอึด: Resistance III (ลดดาเมจ 60%) ใส่ -1 เพื่อปิด

	private static final UUID SPEED_ID  = UUID.fromString("5b0d6e0e-1c0a-4d3a-9f6e-d3a10e000001");
	private static final UUID ATTACK_ID = UUID.fromString("5b0d6e0e-1c0a-4d3a-9f6e-d3a10e000002");
	private static final UUID KB_ID     = UUID.fromString("5b0d6e0e-1c0a-4d3a-9f6e-d3a10e000003");

	private static class St {
		boolean accepted;      // ยอมรับสัญญาแล้ว (อยู่จนกว่าจะตาย)
		boolean enabled = true; // สวิตช์เปิด/ปิดพลัง (ใช้ได้เมื่อฆ่าครบ 66)
		boolean active;        // พลังกำลังทำงานจริง = accepted && enabled
		boolean armed = true;  // พร้อมเด้งหน้าต่าง (รีเซ็ตเมื่อเลือด > 3 หัวใจ)
		boolean waiting;
		int kills;
		int gState, gTicks, warpCd, circleTicks, circleCd;
		Vec3d origin;                       // ตำแหน่งก่อนเข้าโหมดเลือกจุด
		Vec3d landing;                      // จุดบนพื้นที่วงเวทกางออก (ที่จะลงไปยืน)
		GameMode origMode = GameMode.SURVIVAL;   // โหมดเดิมก่อนกดสกิล
	}
	private static final Map<UUID, St> STATES = new HashMap<>();
	private static St st(ServerPlayerEntity p) { return STATES.computeIfAbsent(p.getUuid(), k -> new St()); }

	@Override
	public void onInitialize() {
		ServerPlayNetworking.registerGlobalReceiver(C2S_ANSWER, (server, player, handler, buf, sender) -> {
			boolean yes = buf.readBoolean();
			server.execute(() -> {
				St s = st(player);
				if (!s.waiting) return;
				s.waiting = false;
				if (yes && player.isAlive()) {
					s.accepted = true;
					s.enabled = true;
					s.kills = 0;
					player.setHealth(player.getMaxHealth());      // เลือดเด้งเต็มทันที
					player.getHungerManager().setFoodLevel(20);
					setActive(player, s, true);
				}
			});
		});

		ServerPlayNetworking.registerGlobalReceiver(C2S_TOGGLE, (server, player, handler, buf, sender) -> {
			boolean on = buf.readBoolean();
			server.execute(() -> {
				St s = st(player);
				if (!s.accepted || s.kills < KILL_GOAL || !player.isAlive()) return;   // ต้องยอมรับ + ฆ่าครบ 66 แล้วเท่านั้น
				s.enabled = on;
				setActive(player, s, on);
			});
		});

		ServerPlayNetworking.registerGlobalReceiver(C2S_DASH, (server, player, handler, buf, sender) -> server.execute(() -> {
			St s = st(player);
			if (!s.active || !player.isAlive()) return;   // ต้องมีพลังเปิดอยู่
			if (s.gState == G_IDLE) {
				if (s.warpCd > 0) return;
				s.gState = G_ENTER; s.gTicks = G_ANIM;
				s.origin = player.getPos();
				s.origMode = player.interactionManager.getGameMode();
				sendWarpFx(player, player.getPos());
				sendG(player, s);
			} else if (s.gState == G_SELECT) {   // เลือกจุดเสร็จ กดอีกครั้ง
				s.gState = G_EXIT; s.gTicks = G_ANIM;
				s.landing = groundBelow(player);          // วงเวทกางออกบนพื้น ณ จุดนี้ แล้วผู้เล่นจะลงมาวาบที่วงเวท
				sendWarpFx(player, s.landing);
				sendG(player, s);
			}
		}));

		ServerPlayNetworking.registerGlobalReceiver(C2S_CIRCLE, (server, player, handler, buf, sender) -> server.execute(() -> {
			St s = st(player);
			if (!s.active || s.circleCd > 0 || s.gState != G_IDLE || !player.isAlive()) return;
			boolean was = s.circleTicks > 0;
			s.circleCd = CIRCLE_COOLDOWN;
			s.circleTicks = CIRCLE_DURATION + CIRCLE_SHRINK;
			broadcastCircle(player, true);   // ส่งทุกครั้งที่ใช้ เพื่อให้ไคลเอนต์เล่นอนิเมชันกางวง/เอฟเฟกต์ใหม่
		}));

		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (!(entity instanceof ServerPlayerEntity p)) return true;
			St s = STATES.get(p.getUuid());
			if (s == null) return true;
			if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;   // ตกโลกว่างเปล่า / คำสั่ง /kill

			// 1) มีพลังอยู่และเลือด <= 1 หัวใจ หรือกำลังเลือกคำเชิญอยู่ = ไม่โดนดาเมจ
			if ((s.active && p.getHealth() <= LOW_HEALTH) || s.waiting) return false;

			// 2) ยังไม่ยอมรับ แต่โดนโจมตีครั้งเดียวแล้วจะตาย (ไม่ว่าจากอะไร) → รอดที่ 1 HP แล้วปีศาจเสนอพลัง
			if (!s.accepted && s.armed) {
				float dmg = amount;
				if (!source.isIn(DamageTypeTags.BYPASSES_ARMOR))
					dmg = DamageUtil.getDamageLeft(dmg, (float) p.getArmor(), (float) p.getAttributeValue(EntityAttributes.GENERIC_ARMOR_TOUGHNESS));
				if (p.getHealth() + p.getAbsorptionAmount() - dmg <= 0f) {
					p.setHealth(1.0f);
					offer(p, s);
					return false;
				}
			}
			return true;
		});

		ServerTickEvents.END_SERVER_TICK.register(this::tick);

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayerEntity p) { resetPlayer(p); return; }
			if (!(entity instanceof Monster)) return;
			if (!(source.getAttacker() instanceof ServerPlayerEntity killer)) return;
			St s = st(killer);
			if (!s.accepted || !s.active) return;
			s.kills++;
			if (s.kills >= KILL_GOAL) {                       // ครบ 66: ฆ่าแล้วเลือดเด้งเต็ม
				killer.setHealth(killer.getMaxHealth());
				((ServerWorld) killer.getWorld()).spawnParticles(ParticleTypes.HEART,
					killer.getX(), killer.getY() + 1.0, killer.getZ(), 8, 0.4, 0.5, 0.4, 0.02);
			}
			sendSelf(killer, s, true);
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			for (ServerPlayerEntity o : server.getPlayerManager().getPlayerList()) {
				St s = STATES.get(o.getUuid());
				if (s != null && s.active) sendState(handler.player, o.getUuid(), true);
				if (s != null && s.circleTicks > 0) sendCircle(handler.player, o.getUuid(), true);
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			resetPlayer(handler.player);
			STATES.remove(handler.player.getUuid());
		});
	}

	private static void offer(ServerPlayerEntity p, St s) {
		s.armed = false;
		s.waiting = true;
		ServerPlayNetworking.send(p, S2C_PROMPT, PacketByteBufs.create());
	}

	private void tick(MinecraftServer server) {
		for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
			St s = st(p);
			if (!p.isAlive()) continue;

			if (s.accepted) {
				if (s.enabled != s.active) setActive(p, s, s.enabled);
				if (s.active && RESISTANCE_LEVEL >= 0 && server.getTicks() % 20 == 0)       // ความอึด
					p.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 60, RESISTANCE_LEVEL, false, false, false));
				if (s.active) skillTick(p, s);
				continue;
			}

			boolean low = p.getHealth() <= PROMPT_HEALTH;
			if (!low) s.armed = true;
			else if (s.armed && !s.waiting) offer(p, s);
		}
	}

	private void skillTick(ServerPlayerEntity p, St s) {
		if (s.warpCd > 0) s.warpCd--;
		if (s.circleCd > 0) s.circleCd--;

		if (s.gState == G_ENTER && --s.gTicks <= 0) {            // วงเวทกางเสร็จ → เข้าโหมดสเปกเตเตอร์
			p.changeGameMode(GameMode.SPECTATOR);
			s.gState = G_SELECT;
			sendG(p, s);
		} else if (s.gState == G_EXIT && --s.gTicks <= 0) {       // วงเวทกางเสร็จ → กลับโหมดเดิม
			finishWarp(p, s);
		}

		if (s.circleTicks > 0) {
			s.circleTicks--;
			if (s.circleTicks % CIRCLE_TICK == 0) {
				int elapsed = CIRCLE_DURATION + CIRCLE_SHRINK - s.circleTicks;
				float g = Math.min(1f, elapsed / (float) CIRCLE_GROW);      // วงค่อยๆ กางออก ดาเมจครอบคลุมตามขนาดวงจริง
				g = 1f - (1f - g) * (1f - g);
				float sh = elapsed > CIRCLE_DURATION ? Math.max(0f, 1f - (elapsed - CIRCLE_DURATION) / (float) CIRCLE_SHRINK) : 1f;   // ช่วงท้ายค่อยๆ เล็กลง
				damageAround(p, CIRCLE_RADIUS * g * sh);
			}
			if (s.circleTicks == 0) broadcastCircle(p, false);
		}
	}

	private void finishWarp(ServerPlayerEntity p, St s) {
		Vec3d spot = safeSpot(p, s.landing != null ? s.landing : p.getPos(), s.origin);
		p.changeGameMode(s.origMode);
		p.networkHandler.requestTeleport(spot.x, spot.y, spot.z, p.getYaw(), p.getPitch());
		p.setVelocity(Vec3d.ZERO);
		p.fallDistance = 0;
		s.gState = G_IDLE; s.gTicks = 0; s.origin = null; s.landing = null;
		s.warpCd = WARP_COOLDOWN;
		sendG(p, s);
	}

	/** ลงยืนที่ base (กลางวงเวทบนพื้น) กันฝังบล็อก: ถ้าตันให้ยกขึ้นจนมีที่ว่าง */
	private static Vec3d safeSpot(ServerPlayerEntity p, Vec3d base, Vec3d fallback) {
		Vec3d cur = p.getPos();
		for (double dy = 0; dy <= 32; dy += 0.5) {
			Vec3d delta = base.subtract(cur).add(0, dy, 0);
			if (p.getWorld().isSpaceEmpty(p, p.getBoundingBox().offset(delta))) return base.add(0, dy, 0);
		}
		return fallback != null ? fallback : cur;
	}

	private static Vec3d groundBelow(ServerPlayerEntity p) {
		Vec3d pos = p.getPos();
		BlockHitResult down = p.getWorld().raycast(new RaycastContext(pos.add(0, 0.5, 0), pos.add(0, -64, 0),
			RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
		return down.getType() != HitResult.Type.MISS ? down.getPos() : pos;
	}

	/** วงเวทกางออกที่จุดหนึ่ง (ทุกคนเห็น) */
	private static void sendWarpFx(ServerPlayerEntity p, Vec3d pos) {
		PacketByteBuf b = PacketByteBufs.create();
		b.writeDouble(pos.x); b.writeDouble(pos.y); b.writeDouble(pos.z);
		b.writeInt(G_ANIM + 15);
		for (ServerPlayerEntity o : p.getServer().getPlayerManager().getPlayerList()) ServerPlayNetworking.send(o, S2C_WARP, b);
	}

	private static void sendG(ServerPlayerEntity p, St s) {
		PacketByteBuf b = PacketByteBufs.create();
		b.writeInt(s.gState); b.writeInt(s.warpCd);
		ServerPlayNetworking.send(p, S2C_GSTATE, b);
	}

	/** ทำดาเมจมอนสเตอร์ทุกตัวในวงเวท (นับเป็นการฆ่าของผู้เล่น) */
	private void damageAround(ServerPlayerEntity p, double radius) {
		ServerWorld w = (ServerWorld) p.getWorld();
		Box box = p.getBoundingBox().expand(radius, 4.0, radius);
		double r2 = radius * radius;
		for (MobEntity m : w.getEntitiesByClass(MobEntity.class, box, e -> e instanceof Monster && e.isAlive()
				&& (e.getX() - p.getX()) * (e.getX() - p.getX()) + (e.getZ() - p.getZ()) * (e.getZ() - p.getZ()) <= r2))
			m.damage(p.getDamageSources().playerAttack(p), CIRCLE_DAMAGE);
	}

	/** ยกเลิกสกิล: ถ้าอยู่โหมดเลือกจุด จะกลับโหมดเดิมและกลับตำแหน่งเดิม */
	private void cancelSkills(ServerPlayerEntity p, St s) {
		if (s.gState == G_SELECT || s.gState == G_EXIT) {
			p.changeGameMode(s.origMode);
			Vec3d o = s.origin;
			if (o != null) {
				if (p.networkHandler != null) p.networkHandler.requestTeleport(o.x, o.y, o.z, p.getYaw(), p.getPitch());
				else p.refreshPositionAndAngles(o.x, o.y, o.z, p.getYaw(), p.getPitch());
			}
		}
		s.gState = G_IDLE; s.gTicks = 0; s.origin = null; s.landing = null;
		if (s.circleTicks > 0) { s.circleTicks = 0; broadcastCircle(p, false); }
		sendG(p, s);
	}

	private static void broadcastCircle(ServerPlayerEntity p, boolean on) {
		for (ServerPlayerEntity o : p.getServer().getPlayerManager().getPlayerList()) sendCircle(o, p.getUuid(), on);
	}

	private static void sendCircle(ServerPlayerEntity to, UUID who, boolean on) {
		PacketByteBuf b = PacketByteBufs.create();
		b.writeUuid(who); b.writeBoolean(on);
		ServerPlayNetworking.send(to, S2C_CIRCLE, b);
	}

	private void setActive(ServerPlayerEntity p, St s, boolean on) {
		s.active = on;
		EntityAttributeInstance spd = p.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
		EntityAttributeInstance atk = p.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
		EntityAttributeInstance kb  = p.getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE);
		if (spd != null) spd.removeModifier(SPEED_ID);
		if (atk != null) atk.removeModifier(ATTACK_ID);
		if (kb != null) kb.removeModifier(KB_ID);
		if (on) {
			if (spd != null) spd.addTemporaryModifier(new EntityAttributeModifier(SPEED_ID, "demon_speed", SPEED_BONUS, EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
			if (atk != null) atk.addTemporaryModifier(new EntityAttributeModifier(ATTACK_ID, "demon_attack", ATTACK_BONUS, EntityAttributeModifier.Operation.ADDITION));
			if (kb != null) kb.addTemporaryModifier(new EntityAttributeModifier(KB_ID, "demon_kb", KNOCKBACK_RESIST, EntityAttributeModifier.Operation.ADDITION));
		} else {
			p.removeStatusEffect(StatusEffects.RESISTANCE);
			cancelSkills(p, s);
		}
		for (ServerPlayerEntity o : p.getServer().getPlayerManager().getPlayerList())
			sendState(o, p.getUuid(), on);
		sendSelf(p, s, false);
	}

	private void resetPlayer(ServerPlayerEntity p) {
		St s = STATES.get(p.getUuid());
		if (s == null) return;
		if (s.active) setActive(p, s, false);
		s.accepted = false; s.enabled = true; s.waiting = false; s.armed = true; s.kills = 0;
		cancelSkills(p, s); s.warpCd = 0; s.circleCd = 0;
		sendSelf(p, s, false);
	}

	private static void sendState(ServerPlayerEntity to, UUID who, boolean active) {
		PacketByteBuf b = PacketByteBufs.create();
		b.writeUuid(who); b.writeBoolean(active);
		ServerPlayNetworking.send(to, S2C_STATE, b);
	}

	private static void sendSelf(ServerPlayerEntity p, St s, boolean killedNow) {
		PacketByteBuf b = PacketByteBufs.create();
		b.writeBoolean(s.accepted); b.writeInt(s.kills); b.writeBoolean(killedNow);
		ServerPlayNetworking.send(p, S2C_SELF, b);
	}
}
