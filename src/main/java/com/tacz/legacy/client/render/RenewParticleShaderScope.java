package com.tacz.legacy.client.render;

import com.tacz.legacy.TACZLegacy;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** RENEW-only textured quad scope. Never bypass OptiFine's program/draw-buffer cache. */
public final class RenewParticleShaderScope implements AutoCloseable {
    private static final Bridge BRIDGE = resolve();
    private static final RenewParticleShaderScope NOOP = new RenewParticleShaderScope(null, null, true);
    private static boolean warned;
    private final Bridge bridge;
    private final Object previous;
    private final boolean drawable;
    private boolean closed;

    private RenewParticleShaderScope(Bridge bridge, Object previous, boolean drawable) {
        this.bridge = bridge;
        this.previous = previous;
        this.drawable = drawable;
    }

    public static RenewParticleShaderScope begin() {
        Bridge b = BRIDGE;
        if (b == null) return NOOP;
        Object previous = null;
        boolean pushed = false;
        try {
            if (!b.initialized.getBoolean(null) || !b.renderingWorld.getBoolean(null)
                    || b.shadowPass.getBoolean(null)) return NOOP;
            previous = b.activeProgram.get(null);
            b.push.invoke(null);
            pushed = true;
            b.beginLit.invoke(null);
            return new RenewParticleShaderScope(b, previous, true);
        } catch (Throwable error) {
            if (pushed) restore(b, previous);
            warn(error);
            // Do not draw into an unknown entity/MRT program after a failed switch.
            return new RenewParticleShaderScope(null, null, false);
        }
    }

    public boolean canDraw() { return drawable; }

    @Override public void close() {
        if (bridge == null || closed) return;
        closed = true;
        restore(bridge, previous);
    }

    private static void restore(Bridge b, Object previous) {
        try {
            b.pop.invoke(null);
        } catch (Throwable error) {
            // Never pop twice: popProgram may already have removed its stack entry
            // before useProgram failed. Retry only restoring the exact saved program.
            try { b.use.invoke(null, previous); }
            catch (Throwable retry) { error.addSuppressed(retry); }
            warn(error);
        }
    }

    private static void warn(Throwable error) {
        if (!warned) {
            warned = true;
            TACZLegacy.logger.warn("RENEW OptiFine particle program scope failed", error);
        }
    }

    private static Bridge resolve() {
        try {
            Class<?> shaders = Class.forName("net.optifine.shaders.Shaders", false,
                    RenewParticleShaderScope.class.getClassLoader());
            Class<?> program = Class.forName("net.optifine.shaders.Program", false,
                    RenewParticleShaderScope.class.getClassLoader());
            return new Bridge(shaders, program);
        } catch (ClassNotFoundException absent) {
            return null;
        } catch (Throwable error) {
            warn(error);
            return null;
        }
    }

    private static final class Bridge {
        final Field initialized, renderingWorld, shadowPass, activeProgram;
        final Method push, beginLit, pop, use;
        Bridge(Class<?> shaders, Class<?> program) throws ReflectiveOperationException {
            initialized = shaders.getField("isShaderPackInitialized");
            renderingWorld = shaders.getField("isRenderingWorld");
            shadowPass = shaders.getField("isShadowPass");
            activeProgram = shaders.getField("activeProgram");
            push = shaders.getMethod("pushProgram");
            beginLit = shaders.getMethod("beginLitParticles");
            pop = shaders.getMethod("popProgram");
            use = shaders.getMethod("useProgram", program);
        }
    }
}