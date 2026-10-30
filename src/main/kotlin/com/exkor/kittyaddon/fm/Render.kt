// World drawing for features adapted from FishMod (CC0 1.0). FishMod's no-depth fill/line layers are done with
// always-on-top gizmos here, which work the same on 26.2 and 26.3.
package com.exkor.kittyaddon.fm

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.Minecraft
import net.minecraft.gizmos.GizmoStyle
import net.minecraft.gizmos.Gizmos
import net.minecraft.gizmos.TextGizmo
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.concurrent.CopyOnWriteArrayList

class SimpleHandler<T> {
    private val listeners = CopyOnWriteArrayList<T>()
    fun register(listener: T) { listeners.add(listener) }
    fun size(): Int = listeners.size
    fun invoke(action: (T) -> Unit) {
        for (l in listeners) try { action(l) } catch (t: Throwable) { com.exkor.kittyaddon.KittyAddon.LOGGER.warn("Render listener failed", t) }
    }
}

fun interface GizmoEvent { fun emit(ctx: LevelRenderContext?) }
/** FishMod's buffer-based world layer; here {@code vc} is a stand-in and the helpers below emit gizmos. */
fun interface RenderingEvent { fun render(ctx: LevelRenderContext?, ps: PoseStack, vc: VertexConsumer?) }

object RenderingEvents {
    @JvmField var GIZMO = SimpleHandler<GizmoEvent>()
    @JvmField var NO_DEPTH_FILLED = SimpleHandler<RenderingEvent>()
    @JvmField var NO_DEPTH_LINE = SimpleHandler<RenderingEvent>()
    private var registered = false

    @JvmStatic
    fun init() {
        if (registered) return
        registered = true
        LevelRenderEvents.BEFORE_GIZMOS.register(LevelRenderEvents.BeforeGizmos { ctx ->
            if (Minecraft.getInstance().level == null) return@BeforeGizmos
            GIZMO.invoke { it.emit(ctx) }
            val ps = PoseStack()
            RenderUtils.noDepth = true
            try {
                NO_DEPTH_FILLED.invoke { it.render(ctx, ps, null) }
                NO_DEPTH_LINE.invoke { it.render(ctx, ps, null) }
            } finally {
                RenderUtils.noDepth = false
            }
        })
    }
}

object RenderUtils {
    /** True while the no-depth layers run: their boxes and lines show through walls. */
    @JvmField var noDepth = false

    @JvmStatic fun toFloats(argb: Int) = floatArrayOf(((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f, ((argb shr 24) and 0xFF) / 255f)

    @JvmStatic fun cameraLineStart(ahead: Double): Vec3 {
        val cam = Minecraft.getInstance().gameRenderer.mainCamera()
        return cam.position().add(Vec3.directionFromRotation(cam.xRot(), cam.yRot()).scale(ahead))
    }

    @JvmStatic fun gizmoBox(box: AABB, fillArgb: Int, strokeArgb: Int) = gizmoBox(box, fillArgb, strokeArgb, false)

    @JvmStatic fun gizmoBox(box: AABB, fillArgb: Int, strokeArgb: Int, throughWalls: Boolean) {
        if ((fillArgb ushr 24) != 0) Gizmos.cuboid(box, GizmoStyle.fill(fillArgb)).also { if (throughWalls) it.setAlwaysOnTop() }
        if ((strokeArgb ushr 24) != 0) Gizmos.cuboid(box, GizmoStyle.stroke(strokeArgb)).also { if (throughWalls) it.setAlwaysOnTop() }
    }

    @JvmStatic fun gizmoYawBox(base: Vec3, halfWidth: Double, height: Double, yawDeg: Double, fillArgb: Int, throughWalls: Boolean) {
        if ((fillArgb ushr 24) == 0) return
        val rad = Math.toRadians(yawDeg); val c = Math.cos(rad); val s = Math.sin(rad)
        fun pt(lx: Double, y: Double, lz: Double) = Vec3(base.x + lx * c - lz * s, base.y + y, base.z + lx * s + lz * c)
        val h = halfWidth
        val b = arrayOf(pt(-h, 0.0, -h), pt(h, 0.0, -h), pt(h, 0.0, h), pt(-h, 0.0, h))
        val t = arrayOf(pt(-h, height, -h), pt(h, height, -h), pt(h, height, h), pt(-h, height, h))
        val style = GizmoStyle.fill(fillArgb)
        fun face(a: Vec3, bb: Vec3, cc: Vec3, d: Vec3) {
            for (q in arrayOf(arrayOf(a, bb, cc, d), arrayOf(d, cc, bb, a))) Gizmos.rect(q[0], q[1], q[2], q[3], style).also { if (throughWalls) it.setAlwaysOnTop() }
        }
        face(b[0], b[1], b[2], b[3]); face(t[0], t[1], t[2], t[3])
        for (i in 0..3) { val j = (i + 1) % 4; face(b[i], b[j], t[j], t[i]) }
    }

    @JvmStatic fun gizmoLine(a: Vec3, b: Vec3, argb: Int) { Gizmos.line(a, b, opaque(argb)) }
    @JvmStatic fun gizmoLine(a: Vec3, b: Vec3, argb: Int, width: Float) = gizmoLine(a, b, argb, width, false)
    @JvmStatic fun gizmoLine(a: Vec3, b: Vec3, argb: Int, width: Float, throughWalls: Boolean) {
        Gizmos.line(a, b, opaque(argb), width).also { if (throughWalls) it.setAlwaysOnTop() }
    }

    private fun opaque(argb: Int) = if ((argb ushr 24) == 0) argb or (0xFF shl 24) else argb

    @JvmStatic fun safeViewDistance(): Double = maxOf(32.0, Minecraft.getInstance().options.getEffectiveRenderDistance() * 16 * 0.8)

    @JvmStatic fun pullIn(p: Vec3, cam: Vec3): Pair<Vec3, Double> {
        val d = p.distanceTo(cam)
        val max = safeViewDistance()
        if (d <= max) return p to 1.0
        val k = max / d
        return cam.add(p.subtract(cam).scale(k)) to k
    }

    /** A line {@code px} pixels wide (FishMod draws it as a camera-facing ribbon; a gizmo line does the same). */
    @JvmStatic fun screenLine(ps: PoseStack, vc: VertexConsumer?, a: Vec3, b: Vec3, argb: Int, px: Float) {
        val cam = Minecraft.getInstance().gameRenderer.mainCamera().position()
        gizmoLine(pullIn(a, cam).first, pullIn(b, cam).first, argb, px, noDepth)
    }

    @JvmStatic fun fillBox(ps: PoseStack, vc: VertexConsumer?, b: AABB, argb: Int) {
        Gizmos.cuboid(b, GizmoStyle.fill(argb)).also { if (noDepth) it.setAlwaysOnTop() }
    }

    @JvmStatic fun gizmoRibbon(pts: List<Vec3>, halfWidth: Double, argb: Int, throughWalls: (Vec3) -> Boolean) {
        if (pts.size < 2 || (argb ushr 24) == 0) return
        val up = Vec3(0.0, halfWidth, 0.0)
        val side = pts.indices.map { i ->
            val d = pts[minOf(i + 1, pts.size - 1)].subtract(pts[maxOf(i - 1, 0)])
            val h = Vec3(-d.z, 0.0, d.x)
            if (h.lengthSqr() < 1.0e-9) Vec3(halfWidth, 0.0, 0.0) else h.normalize().scale(halfWidth)
        }
        for (i in 1 until pts.size) {
            val a = pts[i - 1]; val b = pts[i]; val sa = side[i - 1]; val sb = side[i]
            val top = throughWalls(b)
            Gizmos.rect(a.subtract(sa), a.add(sa), b.add(sb), b.subtract(sb), GizmoStyle.fill(argb)).also { if (top) it.setAlwaysOnTop() }
            Gizmos.rect(a.subtract(up), a.add(up), b.add(up), b.subtract(up), GizmoStyle.fill(argb)).also { if (top) it.setAlwaysOnTop() }
        }
    }

    @JvmStatic fun gizmoText(text: Component, pos: Vec3, scale: Float, argb: Int) = gizmoText(text, pos, scale, argb, false)
    @JvmStatic fun gizmoText(text: Component, pos: Vec3, scale: Float, argb: Int, throughWalls: Boolean) {
        Gizmos.billboardText(text.string, pos, TextGizmo.Style.forColorAndCentered(argb).withScale(scale)).also { if (throughWalls) it.setAlwaysOnTop() }
    }

    @JvmStatic fun renderText(ctx: LevelRenderContext?, ps: PoseStack, text: Component, pos: Vec3, scale: Float) = gizmoText(text, pos, scale * 40f, -1, noDepth)
    @JvmStatic fun renderSeeThroughText(ctx: LevelRenderContext?, ps: PoseStack, text: Component, pos: Vec3, pxSize: Float, argb: Int, shadow: Boolean) =
        gizmoText(text, pos, pxSize, argb, true)
}

object EntityUtil {
    @JvmStatic fun getLerpedPos(e: net.minecraft.world.entity.Entity): Vec3 =
        e.getPosition(Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(true))
}
