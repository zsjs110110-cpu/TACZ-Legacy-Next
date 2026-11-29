package com.tacz.legacy.client.renderer.scope

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IAttachment
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.attachment.AttachmentType
import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.index.ClientAttachmentIndex
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig
import com.tacz.legacy.client.resource.pojo.display.attachment.ScopeVisionMode
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.item.LegacyVariantHelper
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.renderer.Tessellator
import net.minecraft.client.renderer.vertex.DefaultVertexFormats
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GLContext

/**
 * S4.1 镜片屏幕空间 pass（上游 ScopeLensRenderer 的 1.12.2 等价）。
 *
 * 上游机制：capture（渲染瞄具时记录目镜几何与配置）→ 帧末把主帧颜色 blit 进独立 FBO，
 * 再用 scope_lens.fsh（畸变/色差/边缘柔化/暗角/染色/夜视/热成像）把效果写回主帧。
 *
 * 1.12.2 等价与降级（差异登记 UPSTREAM-DIFF §9）：
 * - 无 stencil blit：镜筒遮罩仍由既有 stencil 机制负责；镜头效果用圆形 TRIANGLE_FAN
 *   （SDF 恒为上游 ContourReady==0 的椭圆兜底路径——圆），圆心/半径与遮罩圆盘同源
 *   （BedrockAttachmentModel.renderOcularAndDivision 的 fan 参数）。
 * - 主帧快照用 glCopyTexSubImage2D（GL1.1），无 FBO 切换与反馈环。
 * - GLSL 120 降级：texture2D/gl_FragColor；JFA contour 不移植（上游精确边缘距离场
 *   本侧用椭圆 SDF 近似）。
 * - 热成像使用同帧主世界深度测试实体 AABB，缺少兼容世界深度时回退场景亮度伪彩。
 * - 分划保持既有路径（与场景一起被镜头效果采样畸变；上游分划延后重放不畸变）。
 */
@SideOnly(Side.CLIENT)
public object LegacyScopeLensRenderer {

    // ---------------------------------------------------------------------
    // capture 状态（渲染瞄具期间记录；GL 线程独占）
    // ---------------------------------------------------------------------

    /** 当前正在渲染的瞄具的镜片配置（AttachmentRender 入口设置）。 */
    private var lensConfig: ScopeLensConfig? = null

    /** 本帧是否捕获到目镜圆盘（遮罩 fan 循环处记录）。 */
    private var hasCapture: Boolean = false

    /**
     * 捕获时刻的镜片配置快照。审计 §20：endAttachmentRender 在瞄具渲染 finally 里清 lensConfig，
     * 而 pass 在帧末 RenderWorldLast 才消费——读活变量必为 null。配置必须随捕获一起存下。
     */
    private var capturedConfig: ScopeLensConfig? = null

    /** 目镜圆盘中心与半径（854x480 基准画布像素，与遮罩圆盘同一坐标系）。A05b：多目镜列表。 */
    internal data class CapturedOcular(val canvasX: Float, val canvasY: Float, val canvasRadius: Float)

    /**
     * 本帧全部目镜捕获（上游 ScopeLensRenderer.LENSES 列表语义：每目镜独立 center/radius，
     * 渲染时逐目镜各画各的镜头效果；上游 1.2.0 双目镜瞄具 scope_amg_10/hamr/mk5hd/
     * standard_8x/vudu = ocular_scope_N + ocular_sight_N 各自独立）。
     */
    private val capturedOculars = java.util.ArrayList<CapturedOcular>()

    /** 最后一次捕获的目镜（诊断探针兼容读；空列表时无意义）。 */
    private var capturedCenterX: Float = 0f
    private var capturedCenterY: Float = 0f
    private var capturedRadius: Float = 0f

    private var snapshotTexture: Int = 0
    private var snapshotWidth: Int = 0
    private var snapshotHeight: Int = 0
    private var program: Int = 0
    private var shaderFailed: Boolean = false

    /** 已经注册过 Forge 事件总线（进程一次）。 */
    private var registered: Boolean = false

    /** capture 有意义的门槛（与遮罩 fan 的 continue 条件对齐）。 */
    private const val MIN_CAPTURE_RADIUS = 0.01f

    // ---------------------------------------------------------------------
    // capture / begin / end（AttachmentRender 与 BedrockAttachmentModel 调用）
    // ---------------------------------------------------------------------

    /** 瞄具渲染入口调用：提供镜片配置（null 表示该瞄具无配置，镜头 pass 跳过）。 */
    @JvmStatic
    public fun beginAttachmentRender(index: ClientAttachmentIndex?) {
        lensConfig = index?.scopeLens
    }

    /**
     * RES-03：变体自带镜片配置时覆盖附件自身的配置（AttachmentRender 变体路径调用）。
     * config 传 null = 回退附件自身配置。
     */
    @JvmStatic
    public fun beginAttachmentRender(index: ClientAttachmentIndex?, config: com.tacz.legacy.client.resource.pojo.display.attachment.ScopeLensConfig?) {
        lensConfig = config ?: index?.scopeLens
    }

    /** 瞄具渲染结束调用（AttachmentRender finally）。 */
    @JvmStatic
    public fun endAttachmentRender() {
        lensConfig = null
    }

    /**
     * 目镜圆盘记录（BedrockAttachmentModel.renderOcularAndDivision 的 fan 循环调用；
     * 参数与遮罩圆盘相同：854x480 基准画布像素）。A05b：多目镜逐条累积（config 取首个非 null——
     * 上游同瞄具附件的所有目镜共享同一份 ScopeLensConfig）。
     */
    @JvmStatic
    public fun captureOcular(centerX: Float, centerY: Float, radius: Float) {
        val config = lensConfig ?: return
        if (!centerX.isFinite() || !centerY.isFinite() || !radius.isFinite() || radius <= MIN_CAPTURE_RADIUS) {
            return
        }
        hasCapture = true
        if (capturedConfig == null) capturedConfig = config
        capturedOculars.add(CapturedOcular(centerX, centerY, radius))
        capturedCenterX = centerX
        capturedCenterY = centerY
        capturedRadius = radius
    }

    /** 测试访问器：本帧目镜捕获列表（快照副本；纯 JVM 安全）。 */
    @JvmStatic
    internal fun debugOculars(): List<CapturedOcular> = java.util.ArrayList(capturedOculars)

    /** 测试访问器：本帧是否有任何捕获。 */
    @JvmStatic
    internal fun debugHasCapture(): Boolean = hasCapture

    /** 每帧世界渲染前清空上帧捕获。 */
    @JvmStatic
    public fun beginFrame() {
        ScopeApertureMask.beginFrame()
        ScopeApertureDistance.beginFrame()
        ScopeThermalMask.beginFrame()
        ocularBoundsCount = 0
        singleOcularModel = true
        boundsMinX = Float.POSITIVE_INFINITY; boundsMinY = Float.POSITIVE_INFINITY
        boundsMaxX = Float.NEGATIVE_INFINITY; boundsMaxY = Float.NEGATIVE_INFINITY
        hasCapture = false
        capturedConfig = null
        capturedRadius = 0f
        capturedOculars.clear()
    }

    /** 事件注册（ClientProxy 客户端 setup 调一次）。 */
    @JvmStatic
    public fun register() {
        if (!registered) {
            registered = true
            MinecraftForge.EVENT_BUS.register(this)
            MinecraftForge.EVENT_BUS.register(ScopeThermalMask)
        }
    }

    internal fun shouldCaptureThermal(player: EntityPlayerSP): Boolean {
        if (!lensPassEnabled() || !LegacyConfigManager.client.scopeThermalEnable ||
            IGunOperator.fromLivingEntity(player).getSynAimingProgress() <= 0.01f) return false
        val gunStack = player.heldItemMainhand
        val gun = IGun.getIGunOrNull(gunStack) ?: return false
        var scope = gun.getAttachment(gunStack, AttachmentType.SCOPE)
        if (scope.isEmpty) scope = gun.getBuiltinAttachment(gunStack, AttachmentType.SCOPE)
        val attachment = IAttachment.getIAttachmentOrNull(scope) ?: return false
        val index = TACZClientAssetManager.getAttachmentIndex(attachment.getAttachmentId(scope)) ?: return false
        val variant = LegacyVariantHelper.getVariant(scope)?.let(TACZClientAssetManager::getAttachmentVariantIndex)
        val config = variant?.scopeLens ?: index.scopeLens
        return config?.visionMode?.isThermal == true && !isOptifineShaderPackActive()
    }

    // ---------------------------------------------------------------------
    // render（RenderGameOverlayEvent.Pre(ALL)：光影 composite 完成、HUD 绘制前）
    // ---------------------------------------------------------------------

    /**
     * v17：消费时机 Pre(ALL)（v1 验证过此时机完美；v14 回滚 RenderWorldLast 仍异常→时机不是根因，
     * canvasRadius 才是。现在 v16 修好 radius（393）→ 测 Pre(ALL) 是否恢复 v1 完美）。
     */
    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public fun onRenderGameOverlayPre(event: net.minecraftforge.client.event.RenderGameOverlayEvent.Pre) {
        if (event.type != net.minecraftforge.client.event.RenderGameOverlayEvent.ElementType.ALL) {
            return
        }
        try {
            if (!lensPassEnabled()) {
                return
            }
            // B2 光影降级：OptiFine 光影激活时跳过镜头 pass（1.12 OptiFine 下 fov 缩放被
            // Shaders 绕过=宽视野+composite 阶段重写 framebuffer，镜头 pass 的 copy/写入
            // 均不可靠且污染 MRT——上游 1.20 Iris 无此限制，属 1.12 平台限制，登记
            // UPSTREAM-DIFF。降级=玩家看原始游戏画面（含瞄具模型开孔）。
            if (isOptifineShaderPackActive()) {
                return
            }
            if (!ScopeApertureMask.valid) {
                return
            }
            val config = capturedConfig
            if (!hasCapture || config == null || capturedOculars.isEmpty()) {
                return
            }
            if (!GLContext.getCapabilities().OpenGL20 || shaderFailed) {
                return
            }
            renderLensPass(config)
        } finally {
            beginFrame()
        }
    }

    /** OptiFine 光影激活检测（B2 降级用）。反射缓存方法，invoke 每帧（支持运行中切光影）。 */
    private var optifineShadersMethod: java.lang.reflect.Method? = null
    private var optifineChecked = false

    private fun isOptifineShaderPackActive(): Boolean {
        if (!optifineChecked) {
            optifineChecked = true
            // OptiFine 1.12.2 HD U G5：net.optifine.shaders.Shaders.getShaderPackName()
            // 返回 String（null / "OFF" / 包名）。getShaderPack() 在 shaderPack:OFF 时也返回
            // 非 null 对象（误判），getShaderPackName() 更准。
            val log = org.apache.logging.log4j.LogManager.getLogger("tacz")
            for (clsName in arrayOf("net.optifine.shaders.Shaders", "shadersmod.client.Shaders")) {
                try {
                    val cls = Class.forName(clsName)
                    try {
                        optifineShadersMethod = cls.getMethod("getShaderPackName")
                        log.info("[ScopeLens] OptiFine detect: found {}.getShaderPackName", clsName)
                        break
                    } catch (t: Throwable) {
                        log.info("[ScopeLens] OptiFine class {} found but no getShaderPackName", clsName)
                    }
                } catch (t: Throwable) {
                    log.info("[ScopeLens] OptiFine class {} not found", clsName)
                }
            }
        }
        val m = optifineShadersMethod ?: return false
        return try {
            val name = m.invoke(null) as? String
            val active = name != null && name.isNotEmpty() && !name.equals("OFF", ignoreCase = true)
            if (!reportedShaderActiveOnce) {
                reportedShaderActiveOnce = true
                org.apache.logging.log4j.LogManager.getLogger("tacz").info("[ScopeLens] OptiFine shader pack name={} active={} (first query)", name, active)
            }
            active
        } catch (t: Throwable) {
            false
        }
    }

    @JvmStatic
    public fun captureStencilAperture() {
        if (lensPassEnabled() && hasCapture) {
            val mc = Minecraft.getMinecraft()
            val faultFile = System.getProperty("tacz.scopeMaskFaultFile")?.let { java.io.File(it) }
            val testState = java.lang.Boolean.getBoolean("tacz.scopeMaskTest") && faultFile?.isFile == true && faultFile.readText().trim() == "state"
            if (!testState) {
                ScopeApertureMask.capture(mc.displayWidth, mc.displayHeight)
            } else {
                GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS)
                try {
                    GL11.glEnable(GL11.GL_SCISSOR_TEST)
                    GL11.glScissor(17, 19, 23, 29)
                    GL11.glColorMask(false, true, false, true)
                    GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_LINE)
                    GL13.glActiveTexture(GL13.GL_TEXTURE2)
                    val before = maskStateSignature()
                    ScopeApertureMask.capture(mc.displayWidth, mc.displayHeight)
                    val after = maskStateSignature()
                    if (!reportedStateProbe) {
                        reportedStateProbe = true
                        org.apache.logging.log4j.LogManager.getLogger("tacz").info("[ScopeMaskState] restored={} valid={} before={} after={}", before == after, ScopeApertureMask.valid, before, after)
                    }
                } finally { GL11.glPopAttrib() }
            }
        }
    }

    private fun lensPassEnabled(): Boolean = LegacyConfigManager.client.experimentalScopeLens &&
        !java.lang.Boolean.getBoolean("tacz.scopeLensDisabled")

    private var reportedStateProbe = false
    private fun maskStateSignature(): String {
        val values = intArrayOf(GL20.GL_CURRENT_PROGRAM, GL13.GL_ACTIVE_TEXTURE, GL30.GL_READ_FRAMEBUFFER_BINDING,
            GL30.GL_DRAW_FRAMEBUFFER_BINDING, GL30.GL_RENDERBUFFER_BINDING, GL11.GL_MATRIX_MODE).map { GL11.glGetInteger(it) }.toMutableList()
        for (name in intArrayOf(GL11.GL_VIEWPORT, GL11.GL_SCISSOR_BOX, GL11.GL_COLOR_WRITEMASK, GL11.GL_POLYGON_MODE)) {
            val buffer = org.lwjgl.BufferUtils.createIntBuffer(16)
            GL11.glGetInteger(name, buffer)
            for (i in 0 until if (name == GL11.GL_POLYGON_MODE) 2 else 4) values.add(buffer[i])
        }
        values.add(if (GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)) 1 else 0)
        return values.joinToString(",")
    }

    private var boundsMinX = Float.POSITIVE_INFINITY
    private var boundsMinY = Float.POSITIVE_INFINITY
    private var boundsMaxX = Float.NEGATIVE_INFINITY
    private var boundsMaxY = Float.NEGATIVE_INFINITY
    private var ocularBoundsCount = 0
    private var singleOcularModel = true
    @JvmStatic
    public fun captureOcularModelCount(count: Int) {
        singleOcularModel = singleOcularModel && count == 1
    }
    @JvmStatic
    public fun captureOcularBounds(x0: Float, y0: Float, x1: Float, y1: Float) {
        ocularBoundsCount++
        if (!x0.isFinite() || !y0.isFinite() || !x1.isFinite() || !y1.isFinite() || x1 <= x0 || y1 <= y0) return
        boundsMinX = minOf(boundsMinX, x0); boundsMinY = minOf(boundsMinY, y0)
        boundsMaxX = maxOf(boundsMaxX, x1); boundsMaxY = maxOf(boundsMaxY, y1)
    }

    private var reportedShaderActiveOnce = false

    /** A05b 诊断：门禁链各段一次性结果（排查双目镜 pass 未跑）。 */


    private fun renderLensPass(config: ScopeLensConfig) {
        val mc = Minecraft.getMinecraft()
        val width = mc.displayWidth
        val height = mc.displayHeight
        if (width <= 0 || height <= 0) return
        // Production safety gates: current frame, dimensions, READ/DRAW targets and viewport.
        run {
            if (!ScopeApertureMask.matches(width, height) || !GLContext.getCapabilities().OpenGL30) return
            val target = mc.framebuffer
            if (target.framebufferObject <= 0 || target.framebufferWidth != width || target.framebufferHeight != height) return
            if (GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING) != target.framebufferObject ||
                GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) != target.framebufferObject ||
                GL11.glGetInteger(GL11.GL_READ_BUFFER) != GL30.GL_COLOR_ATTACHMENT0 ||
                GL11.glGetInteger(GL20.GL_DRAW_BUFFER0) != GL30.GL_COLOR_ATTACHMENT0 ||
                GL30.glCheckFramebufferStatus(GL30.GL_READ_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) return
            val viewport = org.lwjgl.BufferUtils.createIntBuffer(16)
            GL11.glGetInteger(GL11.GL_VIEWPORT, viewport)
            if (viewport[0] != 0 || viewport[1] != 0 || viewport[2] != width || viewport[3] != height) return
        }
        if (GL11.glGetError() != GL11.GL_NO_ERROR || (program == 0 && !compileProgram())) return

        run {
            // A union is not a valid optical contour for multiple oculars: contour stays
            // single-ocular only (ContourReady=0 → shader 椭圆 SDF 兜底 = 上游 ContourReady==0
            // 的兜底路径)。A05b：多目镜时不再 fail-closed 整个 pass，跳过 contour 继续渲染。
            if (!singleOcularModel || ocularBoundsCount != 1 || !ScopeApertureMask.matches(width, height) || !boundsMinX.isFinite()) {
                ScopeApertureDistance.beginFrame()
                return@run
            }
            val x = (kotlin.math.floor(boundsMinX * width / 854.0).toInt() - 2).coerceIn(0, width)
            val y = (kotlin.math.floor((480f - boundsMaxY) * height / 480.0).toInt() - 2).coerceIn(0, height)
            val right = (kotlin.math.ceil(boundsMaxX * width / 854.0).toInt() + 2).coerceIn(0, width)
            val top = (kotlin.math.ceil((480f - boundsMinY) * height / 480.0).toInt() + 2).coerceIn(0, height)
            ScopeApertureDistance.generate(ScopeApertureMask.fullTexture, width, height, x, y, right-x, top-y)
            if (!ScopeApertureDistance.valid) {
                // 单目镜 contour 生成失败也降级 SDF（上游 ContourReady==0 兜底），不弃渲染。
                ScopeApertureDistance.beginFrame()
                return@run
            }
        }
        // A05b：逐目镜渲染（上游 for (Lens lens : LENSES) 语义）。copy 只做一次（同帧同源），
        // 每目镜独立 setupUniforms（自己的 center/radius）+ 全屏 quad——shader 内
        // distanceToEdge/discard 只在该目镜圆内写效果，其他目镜区域 discard 留给各自 pass；
        // 镜筒区（ApertureMask 黑）discard 留给既有 stencil 遮罩。
        val oculars = java.util.ArrayList<CapturedOcular>(capturedOculars)
        val oldProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
        val oldActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        val oldMatrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE)
        val oldDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        val oldDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
        val oldCull = GL11.glIsEnabled(GL11.GL_CULL_FACE)
        val oldBlend = GL11.glIsEnabled(GL11.GL_BLEND)
        // DRAW_BUFFERi is one scalar query per slot, NOT an array returned by DRAW_BUFFER0.
        val caps = GLContext.getCapabilities()
        val hasFbo = caps.OpenGL30 || caps.GL_EXT_framebuffer_object || caps.GL_ARB_framebuffer_object
        val framebuffer = if (hasFbo) GL11.glGetInteger(0x8CA6) else 0
        val oldDraw = if (framebuffer == 0) intArrayOf(GL11.glGetInteger(GL11.GL_DRAW_BUFFER))
            else IntArray(GL11.glGetInteger(GL20.GL_MAX_DRAW_BUFFERS).coerceIn(1, 16)) {
                GL11.glGetInteger(GL20.GL_DRAW_BUFFER0 + it)
            }
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0)
        GL13.glActiveTexture(GL13.GL_TEXTURE0)
        val oldTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        val oldTextureEnabled = GL11.glIsEnabled(GL11.GL_TEXTURE_2D)
        GL13.glActiveTexture(GL13.GL_TEXTURE1)
        val oldMaskTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, if (ScopeApertureMask.valid) ScopeApertureMask.texture else 0)
        GL13.glActiveTexture(GL13.GL_TEXTURE2)
        val oldDistanceTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, if (ScopeApertureDistance.valid) ScopeApertureDistance.texture else 0)
        GL13.glActiveTexture(GL13.GL_TEXTURE3)
        val oldThermalTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
        val thermalReady = config.visionMode.isThermal && ScopeThermalMask.matches(width, height)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, if (thermalReady) ScopeThermalMask.texture else 0)
        GL13.glActiveTexture(GL13.GL_TEXTURE0)
        var projectionPushed = false
        var modelViewPushed = false
        try {
            GlStateManager.disableDepth()
            GlStateManager.depthMask(false)
            GlStateManager.disableCull()
            GlStateManager.disableBlend()
            GlStateManager.enableTexture2D()
            // Keep fragment output 0 mapped to its original attachment; do not choose an arbitrary MRT.
            if (oldDraw[0] == GL11.GL_NONE) return
            GL11.glDrawBuffer(oldDraw[0])
            if (snapshotTexture == 0) snapshotTexture = GL11.glGenTextures()
            GlStateManager.bindTexture(snapshotTexture)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, snapshotTexture)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE)
            if (snapshotWidth != width || snapshotHeight != height) {
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as java.nio.ByteBuffer?)
                if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                    snapshotWidth = 0; snapshotHeight = 0
                    return
                }
                snapshotWidth = width
                snapshotHeight = height
            }
            // Shader-pack gate remains until the post-composite read source is dynamically verified.
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height)
            // No draw on a failed copy: texture storage may still contain the previous frame.
            if (GL11.glGetError() != GL11.GL_NO_ERROR) return
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.pushMatrix()
            projectionPushed = true
            GlStateManager.loadIdentity()
            GlStateManager.ortho(0.0, width.toDouble(), height.toDouble(), 0.0, 1000.0, 3000.0)
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.pushMatrix()
            modelViewPushed = true
            GlStateManager.loadIdentity()
            GlStateManager.translate(0f, 0f, -2000f)
            GL20.glUseProgram(program)
            for (ocular in oculars) {
                val screenCx = ocular.canvasX * width / 854f
                val screenCy = ocular.canvasY * height / 480f
                val radiusPx = ocular.canvasRadius * height / 480f
                setupUniforms(config, width, height, screenCx, screenCy, radiusPx, thermalReady)
                drawLensFan(width, height)
            }
        } finally {
            GL20.glUseProgram(oldProgram)
            if (framebuffer == 0) GL11.glDrawBuffer(oldDraw[0]) else {
                val restore = org.lwjgl.BufferUtils.createIntBuffer(oldDraw.size)
                restore.put(oldDraw).flip()
                GL20.glDrawBuffers(restore)
            }
            if (modelViewPushed) {
                GlStateManager.matrixMode(GL11.GL_MODELVIEW)
                GlStateManager.popMatrix()
            }
            if (projectionPushed) {
                GlStateManager.matrixMode(GL11.GL_PROJECTION)
                GlStateManager.popMatrix()
            }
            GlStateManager.matrixMode(oldMatrixMode)
            GL13.glActiveTexture(GL13.GL_TEXTURE3)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, oldThermalTexture)
            GL13.glActiveTexture(GL13.GL_TEXTURE2)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, oldDistanceTexture)
            GL13.glActiveTexture(GL13.GL_TEXTURE1)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, oldMaskTexture)
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            GlStateManager.bindTexture(oldTexture)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, oldTexture)
            if (oldTextureEnabled) GlStateManager.enableTexture2D() else GlStateManager.disableTexture2D()
            GlStateManager.setActiveTexture(oldActive)
            GL13.glActiveTexture(oldActive)
            if (oldDepth) GlStateManager.enableDepth() else GlStateManager.disableDepth()
            GlStateManager.depthMask(oldDepthMask)
            if (oldCull) GlStateManager.enableCull() else GlStateManager.disableCull()
            if (oldBlend) GlStateManager.enableBlend() else GlStateManager.disableBlend()
        }
    }
    private fun setupUniforms(config: ScopeLensConfig, width: Int, height: Int, cx: Float, cy: Float, radiusPx: Float, thermalReady: Boolean) {
        val u = { name: String -> GL20.glGetUniformLocation(program, name) }
        GL20.glUniform2f(u("ScreenSize"), width.toFloat(), height.toFloat())
        // v19：显式绑定 Screen sampler 到单元 0（GLSL 默认值 0 但部分驱动未定义）——
        // copy 成功（diag 读到内容）但镜内全黑的直接嫌疑：sampler 未指向单元 0。
        GL20.glUniform1i(u("Screen"), 0)
        GL20.glUniform1i(u("ApertureMask"), 1)
        GL20.glUniform1i(u("ContourMap"), 2)
        // A05a：热源遮罩（单元 3；ThermalReady=0 时 shader 走场景亮度伪彩兜底）。
        GL20.glUniform1i(u("ThermalMask"), 3)
        GL20.glUniform1i(u("ThermalReady"), if (thermalReady) 1 else 0)
        GL20.glUniform1i(u("ContourReady"), if (ScopeApertureDistance.valid) 1 else 0)
        if (ScopeApertureDistance.valid) {
            GL20.glUniform4f(u("ContourRect"), ScopeApertureDistance.rectX.toFloat(), ScopeApertureDistance.rectY.toFloat(), ScopeApertureDistance.rectWidth.toFloat(), ScopeApertureDistance.rectHeight.toFloat())
            GL20.glUniform2f(u("ContourSize"), ScopeApertureDistance.mapWidth.toFloat(), ScopeApertureDistance.mapHeight.toFloat())
        }
        GL20.glUniform1i(u("HasApertureMask"), if (ScopeApertureMask.valid) 1 else 0)
        // OPT-Y：统一 bottom-up 坐标契约——shader 消费端 gl_FragCoord.y 原点在左下（bottom-up），
        // 而传入的 cy 是 top-down 屏幕像素（0=顶部）；此前直接 cy/height 传入导致 LensCenter
        // 纵向镜像错位（偏离屏幕中心时误差=2*偏移量），distanceToEdge/edge 在镜内区域被误判为镜外，
        // color*(1-edge) 逐像素乘暗甚至乘零（镜外黑斑根因之一）。转换后传入，shader 不动。
        GL20.glUniform2f(u("LensCenter"), cx / width, (height - cy) / height)
        // 椭圆半径归一：x 按宽、y 按高（圆在像素上对称；uv 空间随宽高比呈椭圆）
        GL20.glUniform2f(u("LensRadius"), radiusPx / width, radiusPx / height)
        if (ScopeApertureDistance.valid) {
            GL20.glUniform2f(u("LensCenter"), (boundsMinX + boundsMaxX) / 1708f, 1f - (boundsMinY + boundsMaxY) / 960f)
            GL20.glUniform2f(u("LensRadius"), (boundsMaxX - boundsMinX) / 1708f, (boundsMaxY - boundsMinY) / 960f)
        }
        GL20.glUniform1f(u("Distortion"), config.distortion)
        GL20.glUniform1f(u("Aberration"), config.aberration)
        GL20.glUniform1f(u("EdgeWidth"), config.edgeWidth)
        GL20.glUniform1f(u("VignetteStrength"), config.vignetteStrength)
        GL20.glUniform1f(u("VignetteWidth"), config.vignetteWidth)
        // OPT05：白色→tint 按 tint_strength 插值（strength=0 原色、1 完整 tint）。
        val tint = com.tacz.legacy.util.ColorHex.lensTint(config.tint, config.tintStrength)
        GL20.glUniform3f(u("LensTint"), tint[0], tint[1], tint[2])
        // 热模式在 ScopeThermalEnable 关闭时降级为 NORMAL（上游同语义）
        val mode = config.visionMode
        val effective = if (mode.isThermal && !LegacyConfigManager.client.scopeThermalEnable) ScopeVisionMode.NORMAL else mode
        GL20.glUniform1i(u("VisionMode"), effective.ordinal)
        GL20.glUniform1f(u("VisionGain"), config.visionGain)
        GL20.glUniform1f(u("VisionNoise"), config.visionNoise)
        GL20.glUniform1f(u("SensorTime"), (System.currentTimeMillis() % 60000) / 1000f)
    }

    private fun drawLensFan(width: Int, height: Int) {
        val tessellator = Tessellator.getInstance()
        val buffer = tessellator.buffer
        // v18：全屏 quad——shader 内部用 LensCenter/LensRadius 判断镜内/镜外
        // （镜内=copy+distortion/aberration/tint，镜外=vignette 暗化）。
        // 旧 fan 圆盘依赖精确 radius 覆盖，radius 偏小→镜外区域不被 vignette 处理（天蓝残留）。
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX)
        buffer.pos(0.0, 0.0, 0.0).tex(0.0, 1.0).endVertex()
        buffer.pos(width.toDouble(), 0.0, 0.0).tex(1.0, 1.0).endVertex()
        buffer.pos(width.toDouble(), height.toDouble(), 0.0).tex(1.0, 0.0).endVertex()
        buffer.pos(0.0, height.toDouble(), 0.0).tex(0.0, 0.0).endVertex()
        tessellator.draw()
    }

    // ---------------------------------------------------------------------
    // shader
    // ---------------------------------------------------------------------

    private fun compileProgram(): Boolean {
        val vs = compileShader(GL20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GL20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        if (vs == 0 || fs == 0) {
            shaderFailed = true
            return false
        }
        val p = GL20.glCreateProgram()
        GL20.glAttachShader(p, vs)
        GL20.glAttachShader(p, fs)
        GL20.glLinkProgram(p)
        if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) {
            val log = GL20.glGetProgramInfoLog(p, 1200)
            org.apache.logging.log4j.LogManager.getLogger("tacz").error("[ScopeLens] program link FAILED: {}", log)
            shaderFailed = true
            GL20.glDeleteProgram(p)
            return false
        }
        program = p
        return true
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GL20.glCreateShader(type)
        if (shader == 0) {
            return 0
        }
        GL20.glShaderSource(shader, source)
        GL20.glCompileShader(shader)
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            // B5 排障（诊断后保留为正式失败日志）：编译失败必须可定位，否则 shaderFailed
            // 静默锁存=pass 永久隐身。转储 infoLog（前 1200 字符足够定位语法/版本错误）。
            val log = GL20.glGetShaderInfoLog(shader, 1200)
            org.apache.logging.log4j.LogManager.getLogger("tacz").error(
                "[ScopeLens] shader compile FAILED (type={}): {}", if (type == GL20.GL_VERTEX_SHADER) "vertex" else "fragment", log)
            shaderFailed = true
            GL20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    /** 上游 scope_lens.fsh 的 GLSL 120 降级（恒椭圆 SDF；热源 target 用场景亮度近似）。 */
    private const val VERTEX_SHADER: String = """
        #version 120
        void main() {
            gl_Position = ftransform();
            gl_TexCoord[0] = gl_MultiTexCoord0;
        }
    """

    private const val FRAGMENT_SHADER: String = """
        #version 120
        uniform sampler2D Screen;
        uniform sampler2D ApertureMask;
        uniform sampler2D ContourMap;
        uniform int ContourReady;
        uniform vec4 ContourRect;
        uniform vec2 ContourSize;
        uniform int HasApertureMask;
        uniform vec2 ScreenSize;
        uniform vec2 LensCenter;
        uniform vec2 LensRadius;
        uniform float Distortion;
        uniform float Aberration;
        uniform float EdgeWidth;
        uniform float VignetteStrength;
        uniform float VignetteWidth;
        uniform sampler2D ThermalMask;
        uniform int ThermalReady;
        uniform vec3 LensTint;
        uniform int VisionMode;
        uniform float VisionGain;
        uniform float VisionNoise;
        uniform float SensorTime;

        vec2 clampUv(vec2 uv) {
            vec2 halfTexel = 0.5 / ScreenSize;
            return clamp(uv, halfTexel, 1.0 - halfTexel);
        }

        float luminance(vec3 color) {
            return dot(color, vec3(0.2126, 0.7152, 0.0722));
        }

        float grain() {
            vec2 pixel = floor(gl_FragCoord.xy);
            float frame = floor(SensorTime * 30.0);
            return fract(sin(dot(pixel, vec2(12.9898, 78.233)) + frame * 37.719) * 43758.5453) - 0.5;
        }

        vec3 ironbow(float heat) {
            vec3 cold = vec3(0.015, 0.01, 0.06);
            vec3 purple = vec3(0.30, 0.025, 0.48);
            vec3 red = vec3(0.90, 0.10, 0.035);
            vec3 yellow = vec3(1.0, 0.82, 0.12);
            if (heat < 0.35) return mix(cold, purple, heat / 0.35);
            if (heat < 0.65) return mix(purple, red, (heat - 0.35) / 0.30);
            if (heat < 0.85) return mix(red, yellow, (heat - 0.65) / 0.20);
            return mix(yellow, vec3(1.0), (heat - 0.85) / 0.15);
        }

        float distanceToEdge(vec2 uv) {
            if (ContourReady != 0) {
                vec2 cellSize = ContourRect.zw / ContourSize;
                vec2 cell = clamp(floor((gl_FragCoord.xy - ContourRect.xy) / cellSize), vec2(0.0), ContourSize - 1.0);
                vec4 bytes = floor(texture2D(ContourMap, (cell + 0.5) / 512.0) * 255.0 + 0.5);
                vec2 seed = vec2(bytes.r * 256.0 + bytes.g, bytes.b * 256.0 + bytes.a) - 1.0;
                if (seed.x < 0.0) return 1e6;
                vec2 exterior = ContourRect.xy + (seed + 0.5) * cellSize;
                float pixels = max(length(gl_FragCoord.xy - exterior) - 0.5 * min(cellSize.x, cellSize.y), 0.0);
                return pixels / max(min(LensRadius.x * ScreenSize.x, LensRadius.y * ScreenSize.y), 1.0);
            }
            return 1.0 - clamp(length((uv - LensCenter) / max(LensRadius, vec2(0.00001))), 0.0, 1.0);
        }

        void main() {
            vec2 uv = gl_FragCoord.xy / ScreenSize;
            vec2 relative = uv - LensCenter;
            if (HasApertureMask != 0 && texture2D(ApertureMask, uv).r < 0.5) discard;

            // Lens effects never own pixels outside the aperture. Existing ocular/stencil geometry
            // owns legitimate tube occlusion; a full-screen black fallback creates ADS transition spots.
            float lensDistance = distanceToEdge(uv);
            if (ContourReady == 0 && lensDistance <= 0.0) {
                discard;
            }

            float ramp = 0.0;
            if (EdgeWidth > 0.0) {
                float width = 0.155 * EdgeWidth;
                ramp = 1.0 - smoothstep(0.0, min(width * 3.0, 1.0), lensDistance);
            }

            vec2 sampleUv = uv - relative * Distortion * ramp;
            bool digital = VisionMode == 1 || VisionMode == 2 || VisionMode >= 3;
            vec2 split = digital ? vec2(0.0) : relative * Aberration * ramp;
            vec3 scene = vec3(
                texture2D(Screen, clampUv(sampleUv - split)).r,
                texture2D(Screen, clampUv(sampleUv)).g,
                texture2D(Screen, clampUv(sampleUv + split)).b
            );
            vec3 color = scene * LensTint;
            if (VisionMode == 1 || VisionMode == 2) {
                float signal = 1.0 - exp(-pow(max(luminance(scene), 0.0), 0.65) * VisionGain);
                signal = clamp(signal + grain() * VisionNoise, 0.0, 1.0);
                vec3 phosphor = VisionMode == 1 ? vec3(0.18, 1.0, 0.28) : vec3(0.82, 0.94, 1.0);
                color = phosphor * signal;
            } else if (VisionMode >= 3) {
                // A05a heat-source mask (upstream ScopeThermalRenderer equivalent). With
                // ThermalReady, mask>0.5 pixels are hot entities (AABB silhouette) pushed to the
                // high heat band; the rest keep the luminance pseudo-color (upstream
                // ThermalReady==0 fallback semantics).
                bool hot = ThermalReady != 0 && texture2D(ThermalMask, clampUv(sampleUv)).r > 0.5;
                float detail = clamp(luminance(scene), 0.0, 1.0);
                float target = clamp(luminance(scene), 0.0, 1.0);
                float heat = hot
                    ? clamp(0.88 + detail * 0.12 + grain() * VisionNoise, 0.0, 1.0)
                    : mix(0.06 + detail * 0.24, 0.78 + detail * 0.20, target);
                heat = clamp(heat + grain() * VisionNoise, 0.0, 1.0);
                if (VisionMode == 3) color = vec3(heat);
                else if (VisionMode == 4) color = vec3(1.0 - heat);
                else color = ironbow(heat);
            }
            float edge = 0.0;
            // OPT-vignette (upstream scope_lens.fsh L76-84 parity): vignette consumes
            // distanceToEdge from BOTH paths (JFA contour or the SDF ellipse fallback);
            // upstream applies it with ContourReady==0 too, so no ContourReady gate here.
            if (VignetteStrength > 0.0 && VignetteWidth > 0.0) {
                float falloff = lensDistance / (0.155 * VignetteWidth);
                edge = exp(-falloff * falloff) * VignetteStrength;
            }
            gl_FragColor = vec4(color * (1.0 - edge), 1.0);
        }
    """
}
