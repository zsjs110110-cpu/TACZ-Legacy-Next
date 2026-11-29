package com.tacz.legacy.client.model.functional;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import javax.annotation.Nullable;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/** Keeps a no-stencil aperture in the hand-pass depth buffer until the gun has been drawn. */
public final class ScopeGunDepthMask implements AutoCloseable {
    private static final int SEGMENTS = 64;
    private static final ThreadLocal<ScopeGunDepthMask> CURRENT = new ThreadLocal<>();
    private static final IntBuffer VIEWPORT = BufferUtils.createIntBuffer(16);
    private static int depthTexture;
    private static int textureWidth;
    private static int textureHeight;
    private static boolean depthInUse;
    private static int restoreProgram;
    private static int restoreBounds;
    private static boolean restoreUnavailable;

    @Nullable
    private final ScopeGunDepthMask previous;
    private final boolean enabled;
    private final List<Runnable> resets = new ArrayList<>();

    public ScopeGunDepthMask(boolean enabled) {
        previous = CURRENT.get();
        this.enabled = enabled;
        CURRENT.set(this);
    }

    /** The caller must reset locally when it is not rendering a gun. */
    public static boolean retain(Runnable reset) {
        ScopeGunDepthMask current = CURRENT.get();
        if (current == null || !current.enabled) return false;
        current.resets.add(reset);
        return true;
    }

    public static boolean isRetaining() {
        ScopeGunDepthMask current = CURRENT.get();
        return current != null && current.enabled;
    }

    @Override
    public void close() {
        try {
            for (int index = resets.size() - 1; index >= 0; index--) {
                resets.get(index).run();
            }
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    /** Build circular coverage in framebuffer pixels, even when the viewport is not 16:9. */
    @Nullable
    public static Aperture create(float centerX, float centerY, float nominalRadius,
                                  int viewportWidth, int viewportHeight) {
        if (!(nominalRadius > 0.01f) || !Float.isFinite(nominalRadius)
                || !Float.isFinite(centerX) || !Float.isFinite(centerY)
                || viewportWidth <= 0 || viewportHeight <= 0) return null;
        float radiusY = nominalRadius / 240.0f;
        float radiusX = radiusY * viewportHeight / viewportWidth;
        if (Math.abs(centerX) > 1.0f + radiusX || Math.abs(centerY) > 1.0f + radiusY) return null;
        return new Aperture(centerX, centerY, radiusX, radiusY);
    }

    public static final class Aperture {
        public final float centerX;
        public final float centerY;
        public final float radiusX;
        public final float radiusY;

        private Aperture(float centerX, float centerY, float radiusX, float radiusY) {
            this.centerX = centerX;
            this.centerY = centerY;
            this.radiusX = radiusX;
            this.radiusY = radiusY;
        }

        /** Save the depth first so shader packs see the original world geometry after the gun pass. */
        @Nullable
        public Runnable stamp() {
            if (depthInUse || !GLContext.getCapabilities().OpenGL30) return null;
            int framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            if (GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING) != framebuffer
                    || GL11.glGetInteger(GL11.GL_DEPTH_BITS) == 0
                    || GL11.glGetInteger(GL13.GL_SAMPLE_BUFFERS) != 0
                    || !prepareRestoreProgram()) return null;

            VIEWPORT.clear();
            GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT);
            int viewportX = VIEWPORT.get(0);
            int viewportY = VIEWPORT.get(1);
            int width = VIEWPORT.get(2);
            int height = VIEWPORT.get(3);
            int x = Math.max(0, (int) Math.floor((centerX - radiusX + 1.0f) * width / 2.0f));
            int y = Math.max(0, (int) Math.floor((centerY - radiusY + 1.0f) * height / 2.0f));
            int right = Math.min(width, (int) Math.ceil((centerX + radiusX + 1.0f) * width / 2.0f));
            int top = Math.min(height, (int) Math.ceil((centerY + radiusY + 1.0f) * height / 2.0f));
            if (right <= x || top <= y) return null;
            DepthBackup backup = new DepthBackup(viewportX + x, viewportY + y, width, height);
            if (!backup.capture(right - x, top - y)) return null;

            depthInUse = true;
            try {
                drawFan(null);
            } catch (RuntimeException | Error failure) {
                depthInUse = false;
                throw failure;
            }
            return () -> {
                try {
                    if (GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING) == framebuffer) drawFan(backup);
                } finally {
                    depthInUse = false;
                }
            };
        }

        private void drawFan(@Nullable DepthBackup backup) {
            int oldMatrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
            int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            // OpenGL stores the depth range with the viewport attributes.
            GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
                    | GL11.GL_ENABLE_BIT | GL11.GL_POLYGON_BIT | GL11.GL_VIEWPORT_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPushMatrix();
            GL11.glLoadIdentity();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPushMatrix();
            GL11.glLoadIdentity();
            try {
                GL20.glUseProgram(backup == null ? 0 : restoreProgram);
                GL11.glDisable(GL11.GL_ALPHA_TEST);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                GL11.glPolygonMode(GL11.GL_FRONT_AND_BACK, GL11.GL_FILL);
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                GL11.glColorMask(false, false, false, false);
                GL11.glDepthMask(true);
                GL11.glDepthFunc(GL11.GL_ALWAYS);
                if (backup == null) {
                    GL11.glDepthRange(0.0, 0.0);
                    drawVertices();
                } else {
                    backup.draw(this);
                }
            } finally {
                GL11.glPopMatrix();
                GL11.glMatrixMode(GL11.GL_PROJECTION);
                GL11.glPopMatrix();
                GL11.glMatrixMode(oldMatrixMode);
                GL11.glPopAttrib();
                GL20.glUseProgram(program);
            }
        }

        private void drawVertices() {
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            GL11.glVertex2f(centerX, centerY);
            for (int index = 0; index <= SEGMENTS; index++) {
                double angle = index * (Math.PI * 2.0 / SEGMENTS);
                GL11.glVertex2f(centerX + radiusX * (float) Math.cos(angle),
                        centerY + radiusY * (float) Math.sin(angle));
            }
            GL11.glEnd();
        }
    }

    private static boolean prepareRestoreProgram() {
        if (restoreProgram != 0) return true;
        if (restoreUnavailable) return false;
        int vertex = compileShader(GL20.GL_VERTEX_SHADER,
                "#version 120\nvoid main() { gl_Position = gl_Vertex; }");
        int fragment = compileShader(GL20.GL_FRAGMENT_SHADER,
                "#version 120\n"
                        + "uniform sampler2D SavedDepth;\n"
                        + "uniform vec4 Bounds;\n"
                        + "void main() {\n"
                        + "  vec2 uv = (gl_FragCoord.xy - Bounds.xy) * Bounds.zw;\n"
                        + "  gl_FragDepth = texture2D(SavedDepth, uv).r;\n"
                        + "}");
        try {
            if (vertex != 0 && fragment != 0) {
                int program = GL20.glCreateProgram();
                GL20.glAttachShader(program, vertex);
                GL20.glAttachShader(program, fragment);
                GL20.glLinkProgram(program);
                if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != GL11.GL_FALSE) {
                    restoreBounds = GL20.glGetUniformLocation(program, "Bounds");
                    restoreProgram = program;
                    return true;
                }
                GL20.glDeleteProgram(program);
            }
            restoreUnavailable = true;
            return false;
        } finally {
            if (vertex != 0) GL20.glDeleteShader(vertex);
            if (fragment != 0) GL20.glDeleteShader(fragment);
        }
    }

    private static int compileShader(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_FALSE) return shader;
        GL20.glDeleteShader(shader);
        return 0;
    }

    private static final class DepthBackup {
        private final int x;
        private final int y;
        private final int width;
        private final int height;

        private DepthBackup(int x, int y, int width, int height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        private boolean capture(int copyWidth, int copyHeight) {
            if (depthTexture == 0) depthTexture = GL11.glGenTextures();
            if (depthTexture == 0) return false;
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            try {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
                if (width != textureWidth || height != textureHeight) {
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
                    GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT32F, width, height, 0,
                            GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (ByteBuffer) null);
                    if (GL11.glGetError() != GL11.GL_NO_ERROR) return false;
                    textureWidth = width;
                    textureHeight = height;
                }
                GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, x, y, copyWidth, copyHeight);
                return GL11.glGetError() == GL11.GL_NO_ERROR;
            } finally {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
                GL13.glActiveTexture(active);
            }
        }

        private void draw(Aperture aperture) {
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            try {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
                GL20.glUniform4f(restoreBounds, x, y, 1.0f / width, 1.0f / height);
                aperture.drawVertices();
            } finally {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
                GL13.glActiveTexture(active);
            }
        }
    }
}
