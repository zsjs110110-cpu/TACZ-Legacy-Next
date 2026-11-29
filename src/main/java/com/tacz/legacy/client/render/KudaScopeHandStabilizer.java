package com.tacz.legacy.client.render;

import com.tacz.legacy.api.item.IAttachment;
import com.tacz.legacy.client.event.FirstPersonRenderGunEvent;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/** Matches KUDA's hand geometry to the unshaken aperture during the scoped gun pass. */
public final class KudaScopeHandStabilizer implements AutoCloseable {
    private static final ResourceLocation ACOG = new ResourceLocation("tacz", "scope_acog_ta31");
    private static final String KUDA = "KUDA-Shaders v6.5.56";
    // In KUDA's hand vertex program, sin(2t) and cos(3t) are both zero at t = pi/2.
    private static final float NEUTRAL_TIME = (float) (Math.PI / 2.0);
    // With animateUsingWorldTime, t = 0.0416 * worldTime. This integer tick is within 0.00006 of a neutral phase.
    private static final int NEUTRAL_WORLD_TICK = 12876;
    private static final KudaScopeHandStabilizer INACTIVE = new KudaScopeHandStabilizer(0, null);
    private static final FloatBuffer FLOAT_UNIFORM = BufferUtils.createFloatBuffer(16);
    private static final IntBuffer INT_UNIFORM = BufferUtils.createIntBuffer(16);
    private static final OptiFineHand OPTIFINE = OptiFineHand.resolve();

    private final int program;
    @Nullable
    private final Runnable restoreUniform;

    private KudaScopeHandStabilizer(int program, @Nullable Runnable restoreUniform) {
        this.program = program;
        this.restoreUniform = restoreUniform;
    }

    public static KudaScopeHandStabilizer begin(boolean noStencil, ItemStack scope) {
        if (!noStencil || OPTIFINE == null) return INACTIVE;
        Float progress = FirstPersonRenderGunEvent.getPreparedAimingProgress();
        if (progress == null || progress < 0.99f) return INACTIVE;
        IAttachment attachment = IAttachment.getIAttachmentOrNull(scope);
        if (attachment == null || !ACOG.equals(attachment.getAttachmentId(scope))) return INACTIVE;

        int program = OPTIFINE.currentKudaHandProgram();
        if (program == 0) return INACTIVE;

        int time = GL20.glGetUniformLocation(program, "frameTimeCounter");
        if (time >= 0) {
            FLOAT_UNIFORM.clear();
            GL20.glGetUniform(program, time, FLOAT_UNIFORM);
            float originalTime = FLOAT_UNIFORM.get(0);
            GL20.glUniform1f(time, NEUTRAL_TIME);
            return new KudaScopeHandStabilizer(program, () -> GL20.glUniform1f(time, originalTime));
        }

        // This uniform is absent when KUDA compiles the hand program without shaking.
        int tick = GL20.glGetUniformLocation(program, "worldTime");
        if (tick < 0) return INACTIVE;
        INT_UNIFORM.clear();
        GL20.glGetUniform(program, tick, INT_UNIFORM);
        int originalTick = INT_UNIFORM.get(0);
        GL20.glUniform1i(tick, NEUTRAL_WORLD_TICK);
        return new KudaScopeHandStabilizer(program, () -> GL20.glUniform1i(tick, originalTick));
    }

    @Override
    public void close() {
        if (restoreUniform == null) return;
        int currentProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        if (currentProgram != program) GL20.glUseProgram(program);
        try {
            restoreUniform.run();
        } finally {
            if (currentProgram != program) GL20.glUseProgram(currentProgram);
        }
    }

    private static final class OptiFineHand {
        private final Method packName;
        private final Field activeProgram;
        private final Field handProgram;
        private final Field activeProgramId;

        private OptiFineHand(Class<?> shaders) throws ReflectiveOperationException {
            packName = shaders.getMethod("getShaderPackName");
            activeProgram = shaders.getField("activeProgram");
            handProgram = shaders.getField("ProgramHand");
            activeProgramId = shaders.getField("activeProgramID");
        }

        @Nullable
        private static OptiFineHand resolve() {
            try {
                return new OptiFineHand(Class.forName("net.optifine.shaders.Shaders", false,
                        KudaScopeHandStabilizer.class.getClassLoader()));
            } catch (ReflectiveOperationException | LinkageError absent) {
                return null;
            }
        }

        private int currentKudaHandProgram() {
            try {
                String name = (String) packName.invoke(null);
                if (!KUDA.equalsIgnoreCase(name) && !(KUDA + ".zip").equalsIgnoreCase(name)) return 0;
                if (activeProgram.get(null) != handProgram.get(null)) return 0;
                int program = activeProgramId.getInt(null);
                return GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == program ? program : 0;
            } catch (ReflectiveOperationException unavailable) {
                return 0;
            }
        }
    }
}
