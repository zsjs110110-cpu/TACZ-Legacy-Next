package com.tacz.legacy.client.renderer.scope

import net.minecraft.client.Minecraft
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.item.EntityArmorStand
import net.minecraft.util.math.AxisAlignedBB
import net.minecraftforge.client.event.RenderWorldLastEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL13
import org.lwjgl.opengl.GL20
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GLContext
import java.nio.ByteBuffer

/**
 * Rasterize heat-source bounding boxes against the completed world depth.
 * Vanilla clears that depth before the hand pass, so capture here and let the HUD composite
 * sample the resulting color texture. Entity model silhouettes are unavailable on this path.
 */
@SideOnly(Side.CLIENT)
public object ScopeThermalMask {
    private val viewport = BufferUtils.createIntBuffer(16)
    private val projection = BufferUtils.createFloatBuffer(16)

    private var maskTexture = 0
    private var maskWidth = 0
    private var maskHeight = 0
    private var generated = false
    private var lastHeatCount = 0
    private var reportedFailure = false

    private val faces = arrayOf(
        intArrayOf(0, 3, 2, 1),
        intArrayOf(4, 5, 6, 7),
        intArrayOf(0, 4, 7, 3),
        intArrayOf(1, 2, 6, 5),
        intArrayOf(0, 1, 5, 4),
        intArrayOf(3, 7, 6, 2),
    )

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public fun onRenderWorldLast(event: RenderWorldLastEvent) {
        beginFrame()
        val mc = Minecraft.getMinecraft()
        val player = mc.player ?: return
        val world = mc.world ?: return
        if (mc.renderViewEntity !== player || mc.gameSettings.thirdPersonView != 0 ||
            mc.gameSettings.anaglyph || !GLContext.getCapabilities().OpenGL30 ||
            !LegacyScopeLensRenderer.shouldCaptureThermal(player)) return

        val main = mc.framebuffer
        val width = main.framebufferWidth
        val height = main.framebufferHeight
        if (width <= 0 || height <= 0 || main.framebufferObject <= 0 ||
            GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) != main.framebufferObject ||
            GL11.glGetInteger(GL13.GL_SAMPLE_BUFFERS) != 0 ||
            GL11.glGetInteger(GL11.GL_DEPTH_BITS) == 0) return

        viewport.clear()
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport)
        if (viewport[0] != 0 || viewport[1] != 0 || viewport[2] != width || viewport[3] != height) return
        projection.clear()
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection)
        if (kotlin.math.abs(projection[11] + 1.0f) > 0.01f) return

        val partial = event.partialTicks.toDouble()
        val originX = player.lastTickPosX + (player.posX - player.lastTickPosX) * partial
        val originY = player.lastTickPosY + (player.posY - player.lastTickPosY) * partial
        val originZ = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partial
        val boxes = world.loadedEntityList.asSequence()
            .filterIsInstance<EntityLivingBase>()
            .filter { it !== player && it !is EntityArmorStand && it.isEntityAlive && !it.isInvisible }
            .filter { player.getDistanceSq(it.posX, it.posY, it.posZ) <= 128.0 * 128.0 }
            .map {
                // RenderManager submits interpolated positions relative to this same camera origin.
                it.entityBoundingBox.offset(
                    (it.lastTickPosX - it.posX) * (1.0 - partial) - originX,
                    (it.lastTickPosY - it.posY) * (1.0 - partial) - originY,
                    (it.lastTickPosZ - it.posZ) * (1.0 - partial) - originZ,
                )
            }.toList()
        try {
            if (drawMask(width, height, boxes)) {
                generated = true
                lastHeatCount = boxes.size
            }
        } catch (failure: RuntimeException) {
            if (!reportedFailure) {
                reportedFailure = true
                org.apache.logging.log4j.LogManager.getLogger("tacz").warn("Failed to render thermal scope mask", failure)
            }
        }
    }

    private fun drawMask(width: Int, height: Int, boxes: List<AxisAlignedBB>): Boolean {
        val source = GL30.GL_DRAW_FRAMEBUFFER
        if (GL30.glCheckFramebufferStatus(source) != GL30.GL_FRAMEBUFFER_COMPLETE) return false
        val depth = GL30.GL_DEPTH_ATTACHMENT
        val type = GL30.glGetFramebufferAttachmentParameteri(source, depth, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE)
        if (type != GL30.GL_RENDERBUFFER && type != GL11.GL_TEXTURE) return false
        val name = GL30.glGetFramebufferAttachmentParameteri(source, depth, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME)
        if (name <= 0) return false
        val level = if (type == GL11.GL_TEXTURE) {
            if (GL30.glGetFramebufferAttachmentParameteri(source, depth, GL30.GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_CUBE_MAP_FACE) != 0) return false
            GL30.glGetFramebufferAttachmentParameteri(source, depth, GL30.GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_LEVEL)
        } else 0

        val readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING)
        val drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
        val program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
        val activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        val fbo = GL30.glGenFramebuffers()
        if (fbo == 0) return false
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS)
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            if (maskTexture == 0) maskTexture = GL11.glGenTextures()
            if (maskTexture == 0) return false
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, maskTexture)
            if (maskWidth != width || maskHeight != height) {
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as ByteBuffer?)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
                if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                    maskWidth = 0
                    maskHeight = 0
                    return false
                }
                maskWidth = width
                maskHeight = height
            }

            val target = GL30.GL_FRAMEBUFFER
            GL30.glBindFramebuffer(target, fbo)
            GL30.glFramebufferTexture2D(target, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, maskTexture, 0)
            if (type == GL30.GL_RENDERBUFFER) {
                GL30.glFramebufferRenderbuffer(target, depth, GL30.GL_RENDERBUFFER, name)
            } else {
                GL30.glFramebufferTexture2D(target, depth, GL11.GL_TEXTURE_2D, name, level)
            }
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0)
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0)
            if (GL11.glGetError() != GL11.GL_NO_ERROR ||
                GL30.glCheckFramebufferStatus(target) != GL30.GL_FRAMEBUFFER_COMPLETE) return false

            GL20.glUseProgram(0)
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GL11.glDisable(GL11.GL_BLEND)
            GL11.glDisable(GL11.GL_ALPHA_TEST)
            GL11.glDisable(GL11.GL_CULL_FACE)
            GL11.glDisable(GL11.GL_LIGHTING)
            GL11.glDisable(GL11.GL_FOG)
            GL11.glDisable(GL11.GL_STENCIL_TEST)
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL)
            for (unit in 0 until GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS)) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit)
                GL11.glDisable(GL11.GL_TEXTURE_2D)
            }
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL)
            GL11.glEnable(GL11.GL_DEPTH_TEST)
            GL11.glDepthFunc(GL11.GL_LEQUAL)
            GL11.glDepthMask(false)
            GL11.glColorMask(true, true, true, true)
            GL11.glClearColor(0f, 0f, 0f, 0f)
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT)
            GL11.glColor4f(1f, 1f, 1f, 1f)
            GL11.glBegin(GL11.GL_QUADS)
            try {
                for (box in boxes) drawBox(box)
            } finally {
                GL11.glEnd()
            }
            return GL11.glGetError() == GL11.GL_NO_ERROR
        } finally {
            // The shared depth image is never cleared or written, and remains owned by Minecraft.
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo)
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo)
            GL20.glUseProgram(program)
            GL11.glPopAttrib()
            GL13.glActiveTexture(activeTexture)
            GL30.glDeleteFramebuffers(fbo)
        }
    }

    private fun drawBox(box: AxisAlignedBB) {
        for (face in faces) for (corner in face) {
            val x = if (corner % 4 == 1 || corner % 4 == 2) box.maxX else box.minX
            val y = if (corner % 4 >= 2) box.maxY else box.minY
            val z = if (corner >= 4) box.maxZ else box.minZ
            GL11.glVertex3d(x, y, z)
        }
    }

    @JvmStatic
    public fun beginFrame() {
        generated = false
        lastHeatCount = 0
    }

    internal fun matches(width: Int, height: Int): Boolean = generated && maskWidth == width && maskHeight == height

    @JvmStatic
    public val valid: Boolean get() = generated

    @JvmStatic
    public val texture: Int get() = maskTexture

    @JvmStatic
    public val heatCount: Int get() = lastHeatCount
}

