package com.tacz.legacy.client.renderer.scope

import org.lwjgl.opengl.*

/** Local ocular contour lookup, matching the upstream RGBA8 exterior-seed JFA+1.
 * Input MUST describe the full ocular, not the visible eye-box intersection.
 * Render-thread only. Output seeds are packed map coordinates, NOT a distance texture.
 * The caller retains the full-resolution visible mask for exact coverage.
 */
internal object ScopeApertureDistance {
    private const val SIZE = ScopeContourLayout.STORAGE_SIZE
    var texture = 0; private set
    var valid = false; private set
    var rectX = 0; private set
    var rectY = 0; private set
    var rectWidth = 0; private set
    var rectHeight = 0; private set
    var mapWidth = 0; private set
    var mapHeight = 0; private set
    private val targets = IntArray(2)
    private val textures = IntArray(2)
    private var allocated = false
    private var seedProgram = 0
    private var floodProgram = 0
    private var warned = false

    fun beginFrame() { valid = false; texture = 0 }

    private fun warn(stage: String, detail: String) {
        if (!warned) {
            warned = true
            org.apache.logging.log4j.LogManager.getLogger("tacz").warn("[ScopeContour] {}: {}", stage, detail)
        }
    }

    private fun checked(stage: String): Boolean {
        val error = GL11.glGetError()
        if (error == GL11.GL_NO_ERROR) return true
        warn(stage, "GL error $error")
        return false
    }

    fun generate(mask: Int, ocularId: Int, screenW: Int, screenH: Int, x: Int, y: Int, w: Int, h: Int) {
        beginFrame()
        val layout = ScopeContourLayout.create(screenW, screenH, x, y, w, h) ?: return
        if (!GLContext.getCapabilities().OpenGL30 || mask <= 0) return
        if (!checked("entry") || !GL11.glIsTexture(mask)) return
        val oldRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING)
        val oldDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
        val oldProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
        val oldActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE)
        val oldDiscard = GL11.glIsEnabled(GL30.GL_RASTERIZER_DISCARD)
        val oldSrgb = GL11.glIsEnabled(GL30.GL_FRAMEBUFFER_SRGB)
        val oldUnpack = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING)
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS)
        if (!checked("push-state")) return
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0)
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0)
            // No Minecraft state-cache calls: restore every raw state on exit.
            GL11.glDisable(GL11.GL_DEPTH_TEST)
            GL11.glDepthMask(false)
            GL11.glDisable(GL11.GL_STENCIL_TEST)
            GL11.glDisable(GL11.GL_ALPHA_TEST)
            GL11.glDisable(GL11.GL_BLEND)
            GL11.glDisable(GL11.GL_CULL_FACE)
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GL11.glDisable(GL11.GL_DITHER)
            GL11.glDisable(GL11.GL_COLOR_LOGIC_OP)
            GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB)
            GL11.glDisable(GL30.GL_RASTERIZER_DISCARD)
            GL11.glDisable(GL13.GL_MULTISAMPLE)
            GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL)
            GL11.glColorMask(true, true, true, true)
            for (i in 0 until GL11.glGetInteger(GL11.GL_MAX_CLIP_PLANES)) GL11.glDisable(GL11.GL_CLIP_PLANE0 + i)
            if (!checked("state")) return
            if (seedProgram == 0) seedProgram = compile(SEED)
            if (floodProgram == 0) floodProgram = compile(FLOOD)
            if (seedProgram == 0 || floodProgram == 0) return
            // Explicit diagnostic-only double gate. A failed allocation stays invalid and retries.
            val allocationFault = java.lang.Boolean.getBoolean("tacz.scopeMaskTest") &&
                java.lang.Boolean.getBoolean("tacz.scopeContourTest") &&
                java.lang.Boolean.getBoolean("tacz.scopeContourAllocationFault")
            if (allocationFault) allocated = false
            if (!allocated && !allocate(allocationFault)) return

            val mw = layout.mapWidth
            val mh = layout.mapHeight
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, targets[0])
            GL11.glViewport(0, 0, mw, mh)
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, mask)
            GL20.glUseProgram(seedProgram)
            GL20.glUniform1i(GL20.glGetUniformLocation(seedProgram, "Source"), 0)
            GL20.glUniform1f(GL20.glGetUniformLocation(seedProgram, "OcularId"), ocularId.toFloat())
            GL20.glUniform2f(GL20.glGetUniformLocation(seedProgram, "SourceSize"), screenW.toFloat(), screenH.toFloat())
            GL20.glUniform2f(GL20.glGetUniformLocation(seedProgram, "MapSize"), mw.toFloat(), mh.toFloat())
            GL20.glUniform4f(GL20.glGetUniformLocation(seedProgram, "MaskRect"), x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat())
            quad()
            if (!checked("seed")) return

            GL20.glUseProgram(floodProgram)
            GL20.glUniform1i(GL20.glGetUniformLocation(floodProgram, "Source"), 0)
            GL20.glUniform2f(GL20.glGetUniformLocation(floodProgram, "MapSize"), mw.toFloat(), mh.toFloat())
            GL20.glUniform2f(GL20.glGetUniformLocation(floodProgram, "PixelScale"), layout.pixelScaleX, layout.pixelScaleY)
            var source = 0
            // Pure, independently tested schedule includes the final JFA+1 refinement.
            for (jump in layout.jumps) {
                flood(source, 1 - source, jump)
                if (!checked("jump-$jump")) return
                source = 1 - source
            }
            rectX = x; rectY = y; rectWidth = w; rectHeight = h
            mapWidth = mw; mapHeight = mh
            texture = textures[source]
            valid = true
        } catch (failure: Throwable) {
            beginFrame()
            warn("generate", failure.toString())
        } finally {
            GL20.glUseProgram(oldProgram)
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, oldRead)
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, oldDraw)
            GL11.glPopAttrib()
            GL13.glActiveTexture(oldActive)
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, oldUnpack)
            if (oldDiscard) GL11.glEnable(GL30.GL_RASTERIZER_DISCARD) else GL11.glDisable(GL30.GL_RASTERIZER_DISCARD)
            if (oldSrgb) GL11.glEnable(GL30.GL_FRAMEBUFFER_SRGB) else GL11.glDisable(GL30.GL_FRAMEBUFFER_SRGB)
            if (!checked("restore")) beginFrame()
        }
    }

    private fun allocate(allocationFault: Boolean): Boolean {
        allocated = false
        for (i in 0..1) {
            if (targets[i] == 0) targets[i] = GL30.glGenFramebuffers()
            if (textures[i] == 0) textures[i] = GL11.glGenTextures()
            if (targets[i] == 0 || textures[i] == 0) return false
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, targets[i])
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, textures[i])
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, if (allocationFault) -1 else SIZE, SIZE, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, null as java.nio.ByteBuffer?)
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, textures[i], 0)
            GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0)
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0)
            if (!checked("allocate") || GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) return false
        }
        allocated = true
        return true
    }

    private fun flood(source: Int, destination: Int, step: Int) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, targets[destination])
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textures[source])
        GL20.glUniform1f(GL20.glGetUniformLocation(floodProgram, "JumpStep"), step.toFloat())
        quad()
    }

    private fun quad() {
        GL11.glBegin(GL11.GL_QUADS)
        GL11.glVertex2f(-1f, -1f); GL11.glVertex2f(1f, -1f)
        GL11.glVertex2f(1f, 1f); GL11.glVertex2f(-1f, 1f)
        GL11.glEnd()
    }

    private fun compile(fragment: String): Int {
        var vertex = 0
        var pixel = 0
        var result = 0
        try {
            vertex = shader(GL20.GL_VERTEX_SHADER, VERTEX)
            pixel = shader(GL20.GL_FRAGMENT_SHADER, fragment)
            if (vertex == 0 || pixel == 0) return 0
            result = GL20.glCreateProgram()
            GL20.glAttachShader(result, vertex); GL20.glAttachShader(result, pixel)
            GL20.glLinkProgram(result)
            if (GL20.glGetProgrami(result, GL20.GL_LINK_STATUS) == 0 || !checked("link")) {
                warn("link", GL20.glGetProgramInfoLog(result, 4096))
                GL20.glDeleteProgram(result)
                return 0
            }
            return result
        } catch (failure: Throwable) {
            if (result != 0) GL20.glDeleteProgram(result)
            result = 0
            throw failure
        } finally {
            if (vertex != 0) { if (result != 0 && GL20.glIsProgram(result)) GL20.glDetachShader(result, vertex); GL20.glDeleteShader(vertex) }
            if (pixel != 0) { if (result != 0 && GL20.glIsProgram(result)) GL20.glDetachShader(result, pixel); GL20.glDeleteShader(pixel) }
        }
    }

    private fun shader(type: Int, source: String): Int {
        val shader = GL20.glCreateShader(type)
        if (shader == 0) return 0
        GL20.glShaderSource(shader, source); GL20.glCompileShader(shader)
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
            warn("compile", GL20.glGetShaderInfoLog(shader, 4096))
            GL20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    /** Call on render thread with these resources unbound, e.g. resource shutdown/reload. */
    fun close() {
        beginFrame()
        for (i in 0..1) {
            if (targets[i] != 0) GL30.glDeleteFramebuffers(targets[i])
            if (textures[i] != 0) GL11.glDeleteTextures(textures[i])
            targets[i] = 0; textures[i] = 0
        }
        if (seedProgram != 0) GL20.glDeleteProgram(seedProgram)
        if (floodProgram != 0) GL20.glDeleteProgram(floodProgram)
        seedProgram = 0; floodProgram = 0; allocated = false; warned = false
    }

    private const val VERTEX = """
        #version 120
        void main() { gl_Position = gl_Vertex; }
    """
    private const val SEED = """
        #version 120
        uniform sampler2D Source;
        uniform float OcularId;
        uniform vec2 SourceSize;
        uniform vec2 MapSize;
        uniform vec4 MaskRect;
        void main() {
            vec2 pixel = floor(gl_FragCoord.xy);
            vec2 source = MaskRect.xy + (pixel + 0.5) / MapSize * MaskRect.zw;
            vec2 texel = floor(clamp(source, vec2(0.0), SourceSize - 1.0));
            float id = floor(texture2D(Source, (texel + 0.5) / SourceSize).g * 255.0 + 0.5);
            vec2 coordinate = pixel + 1.0;
            vec2 high = floor(coordinate / 256.0);
            vec2 low = mod(coordinate, 256.0);
            gl_FragColor = id != OcularId ? vec4(high.x, low.x, high.y, low.y) / 255.0 : vec4(0.0);
        }
    """
    private const val FLOOD = """
        #version 120
        uniform sampler2D Source;
        uniform vec2 MapSize;
        uniform vec2 PixelScale;
        uniform float JumpStep;
        void main() {
            vec2 pixel = floor(gl_FragCoord.xy);
            vec4 best = vec4(0.0);
            float bestDistance = 1e30;
            for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                    vec2 neighbour = pixel + vec2(float(x), float(y)) * JumpStep;
                    if (neighbour.x < 0.0 || neighbour.y < 0.0 || neighbour.x >= MapSize.x || neighbour.y >= MapSize.y) continue;
                    // Storage is always 512 square, NOT MapSize. Never interpolate packed bytes.
                    vec4 encoded = texture2D(Source, (neighbour + 0.5) / 512.0);
                    vec4 bytes = floor(encoded * 255.0 + 0.5);
                    vec2 seed = vec2(bytes.r * 256.0 + bytes.g, bytes.b * 256.0 + bytes.a) - 1.0;
                    if (seed.x < 0.0) continue;
                    vec2 delta = (seed - pixel) * PixelScale;
                    float distanceSquared = dot(delta, delta);
                    if (distanceSquared < bestDistance) { bestDistance = distanceSquared; best = encoded; }
                }
            }
            gl_FragColor = best;
        }
    """
}

