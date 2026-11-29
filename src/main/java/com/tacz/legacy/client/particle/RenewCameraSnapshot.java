package com.tacz.legacy.client.particle;

import com.tacz.legacy.common.foundation.LegacyGunClock;
import com.tacz.legacy.client.render.ShadowPassGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import java.nio.FloatBuffer;

/** Snapshot after orientCamera has applied the FINAL camera rotations and eye offset.
 * Includes 1.12's 0.05 forward translation and preceding view/hurt bob transforms.
 * This is a RENEW-only path; old tracer caches remain unchanged.
 */
@Mod.EventBusSubscriber(modid="tacz", value=Side.CLIENT)
public final class RenewCameraSnapshot {
    private static final FloatBuffer BUFFER = BufferUtils.createFloatBuffer(16);
    private static Matrix4f view;
    private static World world;
    private static Entity camera;
    private static long frame, capturedFrame = -1, epoch;
    private static double originX, originY, originZ;
    private static float capturedPartial;
    private RenewCameraSnapshot() {}

    @SubscribeEvent public static void renderTick(TickEvent.RenderTickEvent event) {
        view = null; capturedFrame = -1; world = null; camera = null;
        if (event.phase == TickEvent.Phase.START) frame++;
    }

    /** Called ONLY by EntityRenderer.orientCamera RETURN, not from a hand/shadow pose. */
    public static void capture(float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        Entity entity = mc.getRenderViewEntity();
        if (ShadowPassGuard.isShadowPass() || mc.world == null || entity != mc.player
                || mc.player == null || mc.gameSettings.thirdPersonView != 0
                || mc.gameSettings.debugCamEnable || mc.player.isPlayerSleeping()
                || !Float.isFinite(partialTicks) || mc.isGamePaused()
                || !LegacyMuzzleParticles.hasPendingFirstPersonSmoke(mc.player)) return;
        BUFFER.clear(); GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, BUFFER);
        Matrix4f captured = new Matrix4f().set(BUFFER);
        if (!RenewMuzzleTransform.usable(captured)) return;
        view = captured; world = mc.world; camera = entity;
        capturedFrame = frame; epoch = LegacyGunClock.currentEpoch(); capturedPartial = partialTicks;
        // Match ParticleManager's subtraction exactly, not getPositionEyes(1).
        originX = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks;
        originY = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks;
        originZ = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks;
    }

    public static Matrix4f toWorld(Matrix4f muzzleView, float partialTicks, float handToWorldTanRatio) {
        Minecraft mc = Minecraft.getMinecraft();
        if (view == null || capturedFrame != frame || world != mc.world || camera != mc.player
                || camera != mc.getRenderViewEntity() || epoch != LegacyGunClock.currentEpoch()
                || mc.gameSettings.thirdPersonView != 0 || mc.gameSettings.debugCamEnable
                || ShadowPassGuard.isShadowPass() || mc.isGamePaused()
                || !Float.isFinite(partialTicks) || Math.abs(partialTicks - capturedPartial) > 1.0e-4f) return null;
        return RenewMuzzleTransform.toWorld(view, muzzleView, originX, originY, originZ, handToWorldTanRatio);
    }
}