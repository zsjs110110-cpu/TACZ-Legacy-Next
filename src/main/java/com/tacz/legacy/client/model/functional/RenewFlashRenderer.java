package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.client.particle.LegacyMuzzleParticles;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.pojo.display.gun.MuzzleFlash;
import com.tacz.legacy.common.foundation.LegacyGunClock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import java.nio.FloatBuffer;
import java.util.HashSet;
import java.util.Set;

/** Built-in tacz:muzzle_flash only. Not a Snowstorm/Molang interpreter.
 * Called inside the CURRENT muzzle bone transform. Camera-facing quad inherits
 * its translated origin, not the bone's rotation. Smoke stays a separate path.
 */
public final class RenewFlashRenderer {
    private static final ResourceLocation DEFINITION = RenewFlashAssets.DEFINITION;
    private static final ResourceLocation TEXTURE = RenewFlashAssets.TEXTURE;
    private static final Set<ResourceLocation> WARNED = new HashSet<>();
    private static final FloatBuffer MATRIX = BufferUtils.createFloatBuffer(16);
    private static Matrix4f basePoseInverse;

    /** Scoped hand-pass base; caller restores the returned value in finally. */
    public static Matrix4f setBasePoseInverse(Matrix4f value) {
        Matrix4f previous = basePoseInverse;
        basePoseInverse = value;
        return previous;
    }
    static void render(MuzzleFlash flash, ItemStack current, ItemStack shotStack, boolean third,
                       RenewFlashTiming timing, int tile, float angle) {
        if (current != shotStack) {  return; }
        ResourceLocation definition = third ? flash.getThirdPersonFlashId() : flash.getFirstPersonFlashId();
        if (definition == null) {  return; }
        if (!DEFINITION.equals(definition)) {
            
            if (WARNED.add(definition)) com.tacz.legacy.TACZLegacy.logger.warn(
                "RENEW custom flash {} unsupported by built-in renderer; no vanilla flame substituted", definition);
            return;
        }
        float[] attachment = LegacyMuzzleParticles.renewFlashSettings(current);
        float scale = flash.getScale() * attachment[0];
        if (!Float.isFinite(scale) || scale <= 0 || !Float.isFinite(attachment[1])) {  return; }
        ResourceLocation texture = TACZClientAssetManager.INSTANCE.getTextureLocation(TEXTURE);
        if (texture == null) {  return; }
        Minecraft mc = Minecraft.getMinecraft();
        // Client ticks stop while paused, but timer partial ticks do not.
        // Explicit pause handling freezes age and reanchors on the first resumed frame.
        double now = LegacyGunClock.clientNowMillis() + Math.max(0, Math.min(1, mc.getRenderPartialTicks())) * 50.0;
        float alpha = timing.alpha(now, mc.isGamePaused());
        if (alpha <= 0) {  return; }
        MATRIX.clear(); GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX);
        float x = MATRIX.get(12) - MATRIX.get(8) * attachment[1];
        float y = MATRIX.get(13) - MATRIX.get(9) * attachment[1];
        float z = MATRIX.get(14) - MATRIX.get(10) * attachment[1];
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {  return; }
        // SBM FP spawnScale is the locator's first-column length, not an average.
        // The camera-facing identity quad must retain this size after dropping the
        // bone rotation. TP WorldEmitterManager uses an identity emitterTransform,
        // so its size remains unscaled even though its anchor carries model scale.
        float locatorScale = 1.0f;
        if (!third) {
            if (basePoseInverse == null) { return; }
            Matrix4f emitterTransform = new Matrix4f(basePoseInverse).mul(new Matrix4f().set(MATRIX));
            locatorScale = (float) Math.sqrt(emitterTransform.m00() * emitterTransform.m00()
                    + emitterTransform.m01() * emitterTransform.m01()
                    + emitterTransform.m02() * emitterTransform.m02());
        }
        float renderedScale = scale * locatorScale;
        if (!Float.isFinite(renderedScale) || renderedScale <= 0) { return; }
        draw(texture, x, y, z, renderedScale, alpha, tile, angle);
    }
    private static void draw(ResourceLocation texture, float x, float y, float z, float scale,
                             float alpha, int tile, float angle) {
        try (com.tacz.legacy.client.render.RenewParticleShaderScope shader =
                     com.tacz.legacy.client.render.RenewParticleShaderScope.begin()) {
            if (!shader.canDraw()) return;
        Minecraft mc = Minecraft.getMinecraft();
        int mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        float lx = OpenGlHelper.lastBrightnessX, ly = OpenGlHelper.lastBrightnessY;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            mc.getTextureManager().bindTexture(texture);
            GL11.glEnable(GL11.GL_TEXTURE_2D); GL11.glEnable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_LIGHTING); GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDepthMask(false);
            // 1.12 additive approximation of energy_swirl, not identical pipeline semantics.
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL11.glColor4f(1, 1, 1, alpha);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPushMatrix();
            try {
                GL11.glLoadIdentity(); GL11.glTranslatef(x, y, z); GL11.glRotatef(angle, 0, 0, 1);
                float half = scale * 0.45f;
                float u0 = tile / 18f, u1 = (tile + 1) / 18f;
                GL11.glBegin(GL11.GL_QUADS);
                try {
                    GL11.glNormal3f(0, 0, 1);
                    GL11.glTexCoord2f(u0, 1); GL11.glVertex3f(-half, -half, 0);
                    GL11.glTexCoord2f(u1, 1); GL11.glVertex3f( half, -half, 0);
                    GL11.glTexCoord2f(u1, 0); GL11.glVertex3f( half,  half, 0);
                    GL11.glTexCoord2f(u0, 0); GL11.glVertex3f(-half,  half, 0);
                } finally { GL11.glEnd(); }
            } finally { GL11.glPopMatrix(); }
        } finally {
            try { OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, lx, ly); }
            finally {
                GlStateManager.bindTexture(binding); GL11.glPopAttrib();
                GL11.glMatrixMode(mode); GlStateManager.setActiveTexture(active);
            }
        }
        }
    }
}
