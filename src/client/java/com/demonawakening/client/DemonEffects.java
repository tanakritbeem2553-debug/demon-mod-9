package com.demonawakening.client;

import com.demonawakening.DemonAwakening;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** เอฟเฟกต์ภาพทั้งหมด: ออร่า, วงเวทหลัง, ดวงตา, สกิล G (เสาแสง), สกิล H (ระเบิดพลัง/ฟัน/วงไฟ/ลูกแสง) */
public final class DemonEffects {
	private DemonEffects() {}

	private static final Random RNG = new Random();
	private static final DustParticleEffect PURPLE = new DustParticleEffect(new Vector3f(0.55f, 0.25f, 0.95f), 0.5f);
	private static final DustParticleEffect BLUE   = new DustParticleEffect(new Vector3f(0.30f, 0.55f, 1.00f), 0.45f);

	private static Identifier tex(String n) { return new Identifier(DemonAwakening.MOD_ID, "textures/gui/" + n + ".png"); }
	private static final Identifier EYE_SMALL = tex("eye_small");
	private static final Identifier CIRCLE    = tex("magic_circle");
	private static final Identifier CIRCLE_BIG = tex("circle_big");
	private static final Identifier BURST  = tex("fx_burst");    // ระเบิดพลัง (รูป 1)
	private static final Identifier SLASH  = tex("fx_slash");    // รอยฟันดำ-แดง (รูป 2)
	private static final Identifier RING   = tex("fx_ring");     // วงแหวนไฟ (รูป 3)
	private static final Identifier SWIRL  = tex("fx_swirl");    // เสี้ยวพลัง + สายฟ้า (ออรารูป 4)
	private static final Identifier STREAK = tex("fx_streak");   // เส้นแสงแนวตั้ง
	private static final Identifier GLOW   = tex("fx_glow");     // ลูกแสงกลม

	// ============================ ออร่าอนุภาค ============================
	/** ออร่าตามรูป 5: เปลวไฟสีน้ำเงิน-ม่วงโอบรอบตัวช่วงล่าง + ประกายสายฟ้า (เสี้ยวพลังวาดใน render) */
	public static void aura(ClientWorld w, PlayerEntity p, int t) {
		double px = p.getX(), py = p.getY(), pz = p.getZ();

		for (int k = 0; k < 2; k++) {   // ไฟวิญญาณสีน้ำเงินลุกขึ้นจากขา
			double a = RNG.nextDouble() * Math.PI * 2, r = 0.25 + RNG.nextDouble() * 0.4;
			w.addParticle(ParticleTypes.SOUL_FIRE_FLAME, px + Math.cos(a) * r, py + 0.05 + RNG.nextDouble() * 0.8, pz + Math.sin(a) * r, 0, 0.03, 0);
		}

		if (t % 2 == 0) {   // เปลวม่วง/น้ำเงินพลิ้วขึ้นตามตัว
			double a = RNG.nextDouble() * Math.PI * 2, r = 0.4 + RNG.nextDouble() * 0.35, ph = RNG.nextDouble() * 6.28;
			double rx = Math.cos(a), rz = Math.sin(a), lx = -rz, lz = rx;
			for (int i = 0; i < 9; i++) {
				double y = 0.1 + i * 0.2, sway = 0.15 * Math.sin(i * 0.8 + ph + t * 0.25);
				w.addParticle(i % 2 == 0 ? PURPLE : BLUE, px + rx * r + lx * sway, py + y, pz + rz * r + lz * sway, 0, 0, 0);
			}
		}

		if (t % 5 == 0)   // ประกายสายฟ้า
			w.addParticle(ParticleTypes.ELECTRIC_SPARK, px + (RNG.nextDouble() - 0.5) * 1.2, py + RNG.nextDouble() * 1.8, pz + (RNG.nextDouble() - 0.5) * 1.2,
				(RNG.nextDouble() - 0.5) * 0.2, (RNG.nextDouble() - 0.5) * 0.2, (RNG.nextDouble() - 0.5) * 0.2);
	}

	// ============================ เรนเดอร์ 3D ============================
	public static void renderEyes(WorldRenderContext ctx) {
		ClientWorld world = ctx.world();
		if (world == null || ctx.consumers() == null) return;
		if (DemonAwakeningClient.ACTIVE.isEmpty() && DemonAwakeningClient.MARKS.isEmpty() && DemonAwakeningClient.BIG.isEmpty()) return;
		MinecraftClient mc = MinecraftClient.getInstance();
		Camera cam = ctx.camera();
		Vec3d cp = cam.getPos();
		float td = ctx.tickDelta();
		MatrixStack m = ctx.matrixStack();

		// ---------- ผู้เล่นที่มีพลัง: วงเวทหลัง + เสี้ยวพลังหมุน + ดวงตา ----------
		for (UUID id : DemonAwakeningClient.ACTIVE) {
			PlayerEntity p = world.getPlayerByUuid(id);
			if (p == null) continue;
			float time = p.age + td;
			Vec3d feet = p.getLerpedPos(td);

			// วงเวทติดอยู่ด้านหลังผู้เล่น (หมุนช้าๆ)
			float yaw = MathHelper.lerpAngleDegrees(td, p.prevBodyYaw, p.bodyYaw);
			float bs = 1.15f * (1f + 0.04f * (float) Math.sin(time * 0.15));
			m.push();
			m.translate(feet.x - cp.x, feet.y + 1.25 - cp.y, feet.z - cp.z);
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yaw));
			m.translate(0, 0, -0.45);
			m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(time * 1.5f));
			VertexConsumer cvc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(CIRCLE));
			MatrixStack.Entry ce = m.peek();
			Matrix4f cpm = ce.getPositionMatrix();
			Matrix3f cnm = ce.getNormalMatrix();
			vtx(cvc, cpm, cnm, -bs, -bs, 0, 0f, 1f, 255);
			vtx(cvc, cpm, cnm, -bs,  bs, 0, 0f, 0f, 255);
			vtx(cvc, cpm, cnm,  bs,  bs, 0, 1f, 0f, 255);
			vtx(cvc, cpm, cnm,  bs, -bs, 0, 1f, 1f, 255);
			m.pop();

			// เสี้ยวพลังสีแดง-ชมพู + สายฟ้าม่วง หมุนรอบเอว (ออรารูป 4)
			flat(ctx, feet.add(0, 0.9, 0).subtract(cp), SWIRL, 1.5f, time * 4f, 255, 255, 255, 200);
			flat(ctx, feet.add(0, 1.6, 0).subtract(cp), SWIRL, 1.15f, -time * 5f, 255, 255, 255, 150);

			if (p == mc.player && !cam.isThirdPerson()) continue;
			Vec3d pos = feet.add(0, p.getHeight() + 0.8 + 0.08 * Math.sin(time * 0.15), 0);
			float half = 0.45f * (1f + 0.08f * (float) Math.sin(time * 0.3));
			billboard(ctx, cam, pos.subtract(cp), EYE_SMALL, half, 255, 255, 255, 255);
		}

		// ---------- สกิล G: วงเวทกางออก + เสาแสง ----------
		for (DemonAwakeningClient.Mark mk : DemonAwakeningClient.MARKS) {
			float t = mk.age + td;
			float grow = Math.min(1f, t / Math.max(1f, mk.life - 15f));   // ค่อยๆ กางออกจากกลางวง
			grow = 1f - (1f - grow) * (1f - grow);
			float fadeStart = mk.life - 15f;
			float fade = t > fadeStart ? Math.max(0f, 1f - (t - fadeStart) / 15f) : 1f;
			if (fade <= 0f) continue;
			float size = 3.4f * grow * (1f + 0.03f * (float) Math.sin(t * 0.3f));
			int al = (int) (255 * fade * Math.min(1f, 0.25f + grow));
			flat(ctx, mk.pos.add(0, 0.04, 0).subtract(cp), CIRCLE, size, t * 6f * (1.3f - grow), 255, 255, 255, al);
			// เสาแสงสีฟ้าพุ่งขึ้นจากวงเวท (เหมือนประตูมิติ)
			cylinder(ctx, mk.pos.add(0, 0.05, 0).subtract(cp), 1.9f * grow, 2.3f * grow, 6.5f * grow, 1f, 0f, 90, 170, 255, (int) (210 * fade * grow), t);
		}

		// ---------- ตัวอย่างจุดที่จะวาบไป ตอนอยู่โหมดเลือกจุด ----------
		if (DemonAwakeningClient.gState == DemonAwakening.G_SELECT && mc.player != null) {
			Vec3d pp = mc.player.getPos();
			BlockHitResult gh = world.raycast(new RaycastContext(pp.add(0, 0.5, 0), pp.add(0, -64, 0),
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
			if (gh.getType() != HitResult.Type.MISS) {
				Vec3d g = gh.getPos();
				float t = mc.player.age + td;
				float size = 1.9f * (1f + 0.05f * (float) Math.sin(t * 0.2f));
				flat(ctx, g.add(0, 0.05, 0).subtract(cp), CIRCLE, size, t * 3f, 255, 255, 255, 220);
				cylinder(ctx, g.add(0, 0.06, 0).subtract(cp), 1.0f, 1.25f, 5.0f, 1f, 0f, 90, 170, 255, 130, t);
			}
		}

		// ---------- สกิล H: วงเวทใหญ่ + เอฟเฟกต์ตอนกด + ลูกแสงพร้อมม่านแสง ----------
		float R = (float) DemonAwakening.CIRCLE_RADIUS;
		float dur = DemonAwakening.CIRCLE_DURATION, shr = DemonAwakening.CIRCLE_SHRINK;
		for (Map.Entry<UUID, Integer> en : DemonAwakeningClient.BIG.entrySet()) {
			PlayerEntity p = world.getPlayerByUuid(en.getKey());
			if (p == null) continue;
			float time = p.age + td;
			Vec3d feet = p.getLerpedPos(td);
			float age = DemonAwakeningClient.tickCount - en.getValue() + td;
			float g = Math.min(1f, age / DemonAwakening.CIRCLE_GROW);      // วงค่อยๆ กางออกจากกลางวง
			g = 1f - (1f - g) * (1f - g);
			float sh = age > dur ? Math.max(0f, 1f - (age - dur) / shr) : 1f;   // ครบ 15 วิ วงค่อยๆ เล็กลงแล้วหาย
			if (sh <= 0f) continue;
			float vis = Math.min(1f, 0.3f + g) * sh;
			float size = R * 1.02f * g * sh * (1f + 0.02f * (float) Math.sin(time * 0.1f));
			flat(ctx, feet.add(0, 0.02, 0).subtract(cp), CIRCLE_BIG, size, time * 0.8f + (1f - g) * 240f + (1f - sh) * 240f, 255, 255, 255, (int) (235 * vis));

			// เอฟเฟกต์ตอนกดสกิล (ราว 1.5 วินาทีแรก)
			if (age < 32f) {
				float e = 1f - (1f - Math.min(1f, age / 20f)) * (1f - Math.min(1f, age / 20f));
				float fade = 1f - age / 32f;
				// รูป 1: ระเบิดพลังที่กลางตัว + คลื่นกระแทกบนพื้น
				billboard(ctx, cam, feet.add(0, 1.0, 0).subtract(cp), BURST, 0.6f + 3.2f * e, 255, 255, 255, (int) (255 * fade));
				flat(ctx, feet.add(0, 0.06, 0).subtract(cp), BURST, 1f + R * 0.5f * e, age * 4f, 255, 255, 255, (int) (200 * fade));
				// รูป 3: วงแหวนไฟ แผ่ออกบนพื้น + อีกวงลอยขึ้นตามตัว
				float e2 = 1f - (1f - Math.min(1f, age / 28f)) * (1f - Math.min(1f, age / 28f));
				flat(ctx, feet.add(0, 0.08, 0).subtract(cp), RING, 0.8f + R * 0.7f * e2, -age * 3f, 255, 255, 255, (int) (255 * (1f - e2 * e2)));
				flat(ctx, feet.add(0, 0.2 + 3.5 * e2, 0).subtract(cp), RING, 1.7f, age * 10f, 255, 255, 255, (int) (230 * (1f - e2)));
				// รูป 2: รอยฟันสีดำ-แดงตัดผ่านรอบตัว
				float sc = 0.6f + 0.4f * e;
				for (int i = 0; i < 3; i++)
					upright(ctx, feet.add(0, 1.1, 0).subtract(cp), SLASH, 3.2f * sc, 1.8f * sc, i * 120f + age * 14f, 255, 255, 255, (int) (235 * fade));
			}

			// รูปที่ 2 ของข้อความล่าสุด: ลูกแสงสีทองลอยเหนือหัว + ม่านแสงทองไหลลงสู่วงเวท
			float orbVis = Math.min(1f, age / 20f) * sh;
			Vec3d orb = feet.add(0, 4.2, 0);
			float pulse = 1f + 0.08f * (float) Math.sin(time * 0.3f);
			cylinder(ctx, feet.add(0, 0.1, 0).subtract(cp), 1.5f, 0.5f, 4.1f, 0.35f, 1f, 255, 190, 70, (int) (170 * orbVis), time);
			cylinder(ctx, feet.add(0, 0.1, 0).subtract(cp), 1.0f, 0.3f, 4.1f, 0.35f, 1f, 255, 220, 120, (int) (120 * orbVis), time + 40f);
			billboard(ctx, cam, orb.subtract(cp), GLOW, 1.5f * pulse, 255, 140, 30, (int) (200 * orbVis));
			billboard(ctx, cam, orb.subtract(cp), GLOW, 0.65f * pulse, 255, 235, 170, (int) (255 * orbVis));
		}
	}

	// ============================ ตัวช่วยวาด ============================
	/** สี่เหลี่ยมแนวนอน (บนพื้น) หมุนรอบแกน Y */
	private static void flat(WorldRenderContext ctx, Vec3d rel, Identifier tex, float half, float rotDeg, int r, int g, int b, int a) {
		if (a <= 0 || half <= 0.001f) return;
		MatrixStack m = ctx.matrixStack();
		m.push();
		m.translate(rel.x, rel.y, rel.z);
		m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(rotDeg));
		VertexConsumer vc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(tex));
		MatrixStack.Entry e = m.peek();
		Matrix4f pm = e.getPositionMatrix(); Matrix3f nm = e.getNormalMatrix();
		vtxC(vc, pm, nm, -half, 0, -half, 0f, 0f, r, g, b, a);
		vtxC(vc, pm, nm, -half, 0,  half, 0f, 1f, r, g, b, a);
		vtxC(vc, pm, nm,  half, 0,  half, 1f, 1f, r, g, b, a);
		vtxC(vc, pm, nm,  half, 0, -half, 1f, 0f, r, g, b, a);
		m.pop();
	}

	/** สี่เหลี่ยมแนวตั้ง หันตามมุม yaw */
	private static void upright(WorldRenderContext ctx, Vec3d rel, Identifier tex, float halfW, float halfH, float yawDeg, int r, int g, int b, int a) {
		if (a <= 0) return;
		MatrixStack m = ctx.matrixStack();
		m.push();
		m.translate(rel.x, rel.y, rel.z);
		m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yawDeg));
		VertexConsumer vc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(tex));
		MatrixStack.Entry e = m.peek();
		Matrix4f pm = e.getPositionMatrix(); Matrix3f nm = e.getNormalMatrix();
		vtxC(vc, pm, nm, -halfW, -halfH, 0, 0f, 1f, r, g, b, a);
		vtxC(vc, pm, nm,  halfW, -halfH, 0, 1f, 1f, r, g, b, a);
		vtxC(vc, pm, nm,  halfW,  halfH, 0, 1f, 0f, r, g, b, a);
		vtxC(vc, pm, nm, -halfW,  halfH, 0, 0f, 0f, r, g, b, a);
		m.pop();
	}

	/** สี่เหลี่ยมหันเข้าหากล้องเสมอ */
	private static void billboard(WorldRenderContext ctx, Camera cam, Vec3d rel, Identifier tex, float half, int r, int g, int b, int a) {
		if (a <= 0) return;
		MatrixStack m = ctx.matrixStack();
		m.push();
		m.translate(rel.x, rel.y, rel.z);
		m.multiply(cam.getRotation());
		VertexConsumer vc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(tex));
		MatrixStack.Entry e = m.peek();
		Matrix4f pm = e.getPositionMatrix(); Matrix3f nm = e.getNormalMatrix();
		vtxC(vc, pm, nm, -half, -half, 0f, 1f, 1f, r, g, b, a);
		vtxC(vc, pm, nm, -half,  half, 0f, 1f, 0f, r, g, b, a);
		vtxC(vc, pm, nm,  half,  half, 0f, 0f, 0f, r, g, b, a);
		vtxC(vc, pm, nm,  half, -half, 0f, 0f, 1f, r, g, b, a);
		m.pop();
	}

	/** ทรงกระบอกเส้นแสงแนวตั้ง (เสาแสง/ม่านแสง) aBottom/aTop = ความทึบที่ฐาน/ยอด (0-1) */
	private static void cylinder(WorldRenderContext ctx, Vec3d base, float r0, float r1, float h, float aBottom, float aTop,
								 int cr, int cg, int cb, int alpha, float time) {
		if (alpha <= 0 || h <= 0.01f) return;
		MatrixStack m = ctx.matrixStack();
		m.push();
		m.translate(base.x, base.y, base.z);
		VertexConsumer vc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(STREAK));
		MatrixStack.Entry e = m.peek();
		Matrix4f pm = e.getPositionMatrix(); Matrix3f nm = e.getNormalMatrix();
		int n = 16;
		for (int i = 0; i < n; i++) {
			double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
			float x0 = (float) Math.cos(a0), z0 = (float) Math.sin(a0), x1 = (float) Math.cos(a1), z1 = (float) Math.sin(a1);
			float flick = 0.65f + 0.35f * (float) Math.sin(time * 0.25f + i * 1.7f);
			int ab = (int) (alpha * aBottom * flick), at = (int) (alpha * aTop * flick);
			vtxC(vc, pm, nm, x0 * r0, 0, z0 * r0, 0f, 1f, cr, cg, cb, ab);
			vtxC(vc, pm, nm, x1 * r0, 0, z1 * r0, 1f, 1f, cr, cg, cb, ab);
			vtxC(vc, pm, nm, x1 * r1, h, z1 * r1, 1f, 0f, cr, cg, cb, at);
			vtxC(vc, pm, nm, x0 * r1, h, z0 * r1, 0f, 0f, cr, cg, cb, at);
		}
		m.pop();
	}

	private static void vtx(VertexConsumer vc, Matrix4f pm, Matrix3f nm, float x, float y, float z, float u, float v, int alpha) {
		vtxC(vc, pm, nm, x, y, z, u, v, 255, 255, 255, alpha);
	}

	private static void vtxC(VertexConsumer vc, Matrix4f pm, Matrix3f nm, float x, float y, float z, float u, float v, int r, int g, int b, int alpha) {
		vc.vertex(pm, x, y, z).color(r, g, b, Math.max(0, Math.min(255, alpha))).texture(u, v)
			.overlay(OverlayTexture.DEFAULT_UV).light(0xF000F0).normal(nm, 0f, 1f, 0f).next();
	}
}
