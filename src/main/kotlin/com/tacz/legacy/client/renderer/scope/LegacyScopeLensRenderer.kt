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
 * - Same-frame stencil IDs clip each lens to its own opening. Its full ocular silhouette
 *   supplies the contour, with an elliptical falloff when contour generation is unavailable.
 * - 主帧颜色用 glCopyTexSubImage2D 保存，再逐镜片从同一张快照采样。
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

    // AttachmentRender clears the live configuration before the overlay draws.
    private var capturedConfig: ScopeLensConfig? = null

    /** Top-down bounds in the legacy 854 x 480 canvas and the matching stencil ID. */
    internal data class CapturedOcular(
        val stencilId: Int, val left: Float, val top: Float, val right: Float, val bottom: Float,
        val exactBounds: Boolean,
    )
    private val capturedOculars = ArrayList<CapturedOcular>()

    private var snapshotTexture: Int = 0
    private var snapshotWidth: Int = 0
    private var snapshotHeight: Int = 0
    private var program: Int = 0
    private var shaderFailed: Boolean = false

    /** 已经注册过 Forge 事件总线（进程一次）。 */
    private var registered: Boolean = false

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

    @JvmStatic
    public fun beginOcularCapture() {
        ScopeApertureMask.beginFrame()
        capturedConfig = null
        capturedOculars.clear()
    }

    @JvmStatic
    public fun captureOcular(stencilId: Int, left: Float, top: Float, right: Float, bottom: Float, exactBounds: Boolean) {
        val config = lensConfig ?: return
        if (stencilId !in 1..127 || !left.isFinite() || !top.isFinite() || !right.isFinite() ||
            !bottom.isFinite() || right <= left || bottom <= top) return
        if (capturedConfig == null) capturedConfig = config
        capturedOculars.add(CapturedOcular(stencilId, left, top, right, bottom, exactBounds))
    }

    /** 测试访问器：本帧目镜捕获列表（快照副本；纯 JVM 安全）。 */
    @JvmStatic
    internal fun debugOculars(): List<CapturedOcular> = java.util.ArrayList(capturedOculars)

    /** 测试访问器：本帧是否有任何捕获。 */
    @JvmStatic
    internal fun debugHasCapture(): Boolean = capturedOculars.isNotEmpty()

    /** 每帧世界渲染前清空上帧捕获。 */
    @JvmStatic
    public fun beginFrame() {
        beginOcularCapture()
        ScopeApertureDistance.beginFrame()
        ScopeThermalMask.beginFrame()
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
            if (config == null || capturedOculars.isEmpty()) {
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
        if (lensPassEnabled() && capturedOculars.isNotEmpty()) {
            val ocularIds = capturedOculars.map { it.stencilId }
            val mc = Minecraft.getMinecraft()
            val faultFile = System.getProperty("tacz.scopeMaskFaultFile")?.let { java.io.File(it) }
            val testState = java.lang.Boolean.getBoolean("tacz.scopeMaskTest") && faultFile?.isFile == true && faultFile.readText().trim() == "state"
            if (!testState) {
                ScopeApertureMask.capture(mc.displayWidth, mc.displayHeight, ocularIds)
            } else {
                GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS)
                try {
                    GL11.glEnable(GL11.GL_SCISSOR_TEST)
                    GL11.glScissor(17, 19, 23, 29)
                    GL11.glColorMask(false, true, false, true)
                    GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_LINE)
                    GL13.glActiveTexture(GL13.GL_TEXTURE2)
                    val before = maskStateSignature()
                    ScopeApertureMask.capture(mc.displayWidth, mc.displayHeight, ocularIds)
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
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, ScopeApertureMask.texture)
        GL13.glActiveTexture(GL13.GL_TEXTURE2)
        val oldDistanceTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D)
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
            for (ocular in capturedOculars) {
                prepareOcularContour(ocular, width, height)
                GL13.glActiveTexture(GL13.GL_TEXTURE2)
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, ScopeApertureDistance.texture)
                GL13.glActiveTexture(GL13.GL_TEXTURE0)
                setupUniforms(config, width, height, ocular, thermalReady)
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
    private fun prepareOcularContour(ocular: CapturedOcular, width: Int, height: Int) {
        if (!ocular.exactBounds) {
            ScopeApertureDistance.beginFrame()
            return
        }
        val left = (kotlin.math.floor(ocular.left * width / 854.0).toInt() - 2).coerceIn(0, width)
        val bottom = (kotlin.math.floor((480f - ocular.bottom) * height / 480.0).toInt() - 2).coerceIn(0, height)
        val right = (kotlin.math.ceil(ocular.right * width / 854.0).toInt() + 2).coerceIn(0, width)
        val top = (kotlin.math.ceil((480f - ocular.top) * height / 480.0).toInt() + 2).coerceIn(0, height)
        ScopeApertureDistance.generate(ScopeApertureMask.texture, ocular.stencilId,
            width, height, left, bottom, right - left, top - bottom)
    }

    private fun setupUniforms(config: ScopeLensConfig, width: Int, height: Int, ocular: CapturedOcular, thermalReady: Boolean) {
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
        GL20.glUniform1f(u("OcularId"), ocular.stencilId.toFloat())
        // Convert the capture's top-down Y to framebuffer UV coordinates.
        GL20.glUniform2f(u("LensCenter"), (ocular.left + ocular.right) / 1708f, 1f - (ocular.top + ocular.bottom) / 960f)
        GL20.glUniform2f(u("LensRadius"), (ocular.right - ocular.left) / 1708f, (ocular.bottom - ocular.top) / 960f)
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
        uniform float OcularId;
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
            float visibleId = floor(texture2D(ApertureMask, uv).r * 255.0 + 0.5);
            if (visibleId != OcularId) discard;

            // Only stencil ownership clips coverage. The ellipse is a falloff fallback.
            float lensDistance = distanceToEdge(uv);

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
