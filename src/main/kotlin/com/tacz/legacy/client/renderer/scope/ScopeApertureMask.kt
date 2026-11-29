package com.tacz.legacy.client.renderer.scope

import org.lwjgl.opengl.*

/** Same-frame raster aperture, copied after the actual ocular stencil intersection.
 * Raw GL state is restored without touching Minecraft's cached state. GL 3 only;
 * unsupported contexts fail closed rather than substituting a guessed circle.
 */
internal object ScopeApertureMask {
    var texture = 0; private set
    var fullTexture = 0; private set
    var valid = false; private set
    private var fbo = 0
    private var stencil = 0
    private var width = 0
    private var height = 0

    // Explicit diagnostic only; absent in ordinary launches. Remove marker to verify recovery.
    private val faultMarker = System.getProperty("tacz.scopeMaskFaultFile")?.let { java.io.File(it) }
    private var lastInjected = false
    private var reportedError = false
    private fun checkErrors(stage: String): Boolean {
        val error = GL11.glGetError()
        if (error == GL11.GL_NO_ERROR) return true
        if (!reportedError) {
            reportedError = true
            org.apache.logging.log4j.LogManager.getLogger("tacz").warn("[ScopeMask] Disabled invalid capture at {} (GL error {})", stage, error)
        }
        return false
    }

    fun beginFrame() { valid = false }

    fun matches(w: Int, h: Int): Boolean = valid && width == w && height == h

    fun capture(w: Int, h: Int) {
        valid = false
        val fault = if (faultMarker?.isFile == true) faultMarker.readText().trim() else ""
        if (fault == "allocation") { width = 0; height = 0 }
        if (!GLContext.getCapabilities().OpenGL30 || w <= 0 || h <= 0 || GL11.glGetInteger(GL11.GL_STENCIL_BITS) < 8) return
        // Reject unsupported sources rather than resampling a stencil or using stale data.
        val viewport = org.lwjgl.BufferUtils.createIntBuffer(16)
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport)
        if (viewport[0] != 0 || viewport[1] != 0 || viewport[2] != w || viewport[3] != h || GL11.glGetInteger(GL13.GL_SAMPLES) != 0) return
        if (GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) == 0) return
        if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) return
        if (GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_DEPTH_SIZE) != 24 ||
            GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_STENCIL_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_STENCIL_SIZE) != 8) return
        if (!checkErrors("source")) return
        val oldRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING)
        val oldDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
        val oldProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
        val oldMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE)
        val oldRenderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING)
        var projection = false
        var modelview = false
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS)
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            if (fbo == 0) {
                fbo = GL30.glGenFramebuffers()
                texture = GL11.glGenTextures()
                fullTexture = GL11.glGenTextures()
                stencil = GL30.glGenRenderbuffers()
            }
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo)
            if (width != w || height != h) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, if (fault == "allocation") -1 else w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as java.nio.ByteBuffer?)
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, texture, 0)
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, fullTexture)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as java.nio.ByteBuffer?)
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT1, GL11.GL_TEXTURE_2D, fullTexture, 0)
                GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, stencil)
                GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, w, h)
                GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL30.GL_RENDERBUFFER, stencil)
                // Publish allocation dimensions only after GL and framebuffer validation.
                if (!checkErrors("allocate") || GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                    width = 0; height = 0
                    return
                }
                width = w; height = h
            }
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0)
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0)
            if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) return
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GL11.glColorMask(true, true, true, true)
            GL11.glStencilMask(0xFF)
            GL11.glClearStencil(0)
            GL11.glClearColor(0f, 0f, 0f, 0f)
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT or GL11.GL_STENCIL_BUFFER_BIT)
            if (!checkErrors("allocate-clear")) return
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, oldDraw)
            val inject = fault.isNotEmpty() && fault != "allocation" && fault != "state"
            if (inject != lastInjected) {
                lastInjected = inject
                org.apache.logging.log4j.LogManager.getLogger("tacz").info("[ScopeMaskFault] invalid stencil filter={}", inject)
            }
            // GL_LINEAR is forbidden for stencil blits; this exercises a real driver failure.
            GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_STENCIL_BUFFER_BIT, if (inject) GL11.GL_LINEAR else GL11.GL_NEAREST)
            if (!checkErrors("stencil-copy")) return
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo)
            GL11.glViewport(0, 0, w, h)
            GL11.glColorMask(true, true, true, true)
            GL11.glClearColor(0f, 0f, 0f, 0f)
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT)
            GL11.glDisable(GL11.GL_DEPTH_TEST)
            GL11.glDisable(GL11.GL_BLEND)
            GL11.glDisable(GL11.GL_ALPHA_TEST)
            GL11.glDisable(GL11.GL_CULL_FACE)
            GL11.glDisable(GL11.GL_LIGHTING)
            for (unit in 0 until GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS)) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit)
                GL11.glDisable(GL11.GL_TEXTURE_2D)
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            GL11.glDisable(GL11.GL_FOG)
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL)
            GL11.glEnable(GL11.GL_STENCIL_TEST)
            // Ocular ids are 1..N; the visible eye-box intersection inverted these to 254.. .
            GL11.glStencilFunc(GL11.GL_NOTEQUAL, 0, 0x80)
            GL11.glStencilMask(0)
            GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP)
            GL20.glUseProgram(0)
            GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPushMatrix(); projection = true
            GL11.glLoadIdentity(); GL11.glOrtho(-1.0, 1.0, -1.0, 1.0, -1.0, 1.0)
            GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix(); modelview = true
            GL11.glLoadIdentity(); GL11.glColor4f(1f, 1f, 1f, 1f)
            GL11.glBegin(GL11.GL_QUADS)
            GL11.glVertex2f(-1f, -1f); GL11.glVertex2f(1f, -1f)
            GL11.glVertex2f(1f, 1f); GL11.glVertex2f(-1f, 1f)
            GL11.glEnd()
            // Full ocular silhouette: original ID and its eye-box-inverted complement.
            // Zero is exterior; the visible high-bit mask above remains coverage-only.
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT1)
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT)
            GL11.glStencilFunc(GL11.GL_NOTEQUAL, 0, 0xFF)
            GL11.glBegin(GL11.GL_QUADS)
            GL11.glVertex2f(-1f, -1f); GL11.glVertex2f(1f, -1f)
            GL11.glVertex2f(1f, 1f); GL11.glVertex2f(-1f, 1f)
            GL11.glEnd()
            valid = checkErrors("mask-draw")
        } finally {
            if (modelview) { GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix() }
            if (projection) { GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix() }
            GL11.glMatrixMode(oldMode)
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, oldRead)
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, oldDraw)
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, oldRenderbuffer)
            GL20.glUseProgram(oldProgram)
            GL11.glPopAttrib()
        }
    }
}
