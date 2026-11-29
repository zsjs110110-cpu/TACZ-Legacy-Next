package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.model.IFunctionalRenderer;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.pojo.display.gun.MuzzleFlash;
import com.tacz.legacy.common.foundation.LegacyGunClock;
import com.tacz.legacy.common.resource.TACZGunSoundRouting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.WeakHashMap;

/** DEFAULT textured muzzle flash. RENEW remains owned by the particle path. */
public class MuzzleFlashRender implements IFunctionalRenderer {
    public static boolean isSelf;
    private static final Map<EntityLivingBase, Shot> SHOTS = new WeakHashMap<>();
    @Nullable private static EntityLivingBase thirdPersonEntity;
    private final BedrockGunModel bedrockGunModel;
    @Nullable private MuzzleFlash activeMuzzleFlash;
    private static final class Shot {
        final long timestamp, epoch;
        final float angle;
        boolean logged;
        final ItemStack stack;
        final ResourceLocation gunId;
        final RenewFlashTiming renew = new RenewFlashTiming();
        final int tile = 4 + (int)(Math.random() * 14);
        final float renewAngle = (float)(Math.random() * 120 - 60);
        Shot(EntityLivingBase shooter) {
            stack = shooter.getHeldItemMainhand();
            gunId = stack.getItem() instanceof com.tacz.legacy.api.item.IGun
                ? ((com.tacz.legacy.api.item.IGun) stack.getItem()).getGunId(stack) : null;
            LegacyGunClock.ClientSnapshot s = LegacyGunClock.clientSnapshot();
            timestamp = s.getTimestamp(); epoch = s.getEpoch(); angle = (float)(Math.random() * 360);
        }
        boolean valid(EntityLivingBase entity) {
            LegacyGunClock.ClientSnapshot s = LegacyGunClock.clientSnapshot();
            boolean valid = s.getEpoch() == epoch && s.getTimestamp() >= timestamp && s.getTimestamp() - timestamp <= 200
                && entity.getHeldItemMainhand() == stack && gunId != null
                && stack.getItem() instanceof com.tacz.legacy.api.item.IGun
                && gunId.equals(((com.tacz.legacy.api.item.IGun)stack.getItem()).getGunId(stack));
            return valid;
        }
        long age() {
            LegacyGunClock.ClientSnapshot s = LegacyGunClock.clientSnapshot();
            return MuzzleFlashTiming.age(timestamp, epoch, s.getTimestamp(), s.getEpoch());
        }
    }
    public MuzzleFlashRender(BedrockGunModel model) { bedrockGunModel = model; }
    public static void onEntityShoot(EntityLivingBase shooter) { if (shooter != null) SHOTS.put(shooter, new Shot(shooter)); }
    public static void onShoot() { onEntityShoot(Minecraft.getMinecraft().player); }
    public static void setThirdPersonEntity(@Nullable EntityLivingBase entity) { thirdPersonEntity = entity; }
    @Nullable public static EntityLivingBase getThirdPersonEntity() { return thirdPersonEntity; }
    public static boolean hasRecentThirdPersonShot(EntityLivingBase entity) { return recent(entity) != null; }
    public static boolean hasRecentShot(EntityLivingBase entity) { return recent(entity) != null; }
    @Nullable private static Shot recent(EntityLivingBase entity) {
        if (entity == null) return null;
        Shot shot = SHOTS.get(entity);
        if (shot != null && !shot.valid(entity)) { SHOTS.remove(entity); return null; }
        return shot;
    }
    @Nullable public static EntityLivingBase findRecentShotEntity(ItemStack stack) {
        if (stack.isEmpty()) return null;
        java.util.Iterator<Map.Entry<EntityLivingBase, Shot>> it = SHOTS.entrySet().iterator();
        EntityLivingBase match = null;
        while (it.hasNext()) {
            Map.Entry<EntityLivingBase, Shot> e = it.next();
            EntityLivingBase entity = e.getKey();
            if (entity == null || entity.isDead || !e.getValue().valid(entity)) { it.remove(); continue; }
            if (entity.getHeldItemMainhand() == stack) match = entity;
        }
        return match;
    }
    public void setActiveMuzzleFlash(@Nullable MuzzleFlash flash) { activeMuzzleFlash = flash; }
    @Override public void render(int light) {
        if (!isSelf || com.tacz.legacy.client.render.ShadowPassGuard.isShadowPass()) return;
        Shot shot = recent(thirdPersonEntity != null ? thirdPersonEntity : Minecraft.getMinecraft().player);
        MuzzleFlash flash = activeMuzzleFlash;
        if (shot == null || flash == null) return;
        if (flash.isRenew()) {
            if (thirdPersonEntity != null && shot.age() > 150) return;
            RenewFlashRenderer.render(flash, bedrockGunModel.getCurrentGunItem(), shot.stack,
                thirdPersonEntity != null, shot.renew, shot.tile, shot.renewAngle);
            return;
        }
        if (flash.getTexture() == null) return;
        if (TACZGunSoundRouting.shouldHideDefaultMuzzleFlash(bedrockGunModel.getCurrentGunItem())) return;
        float scale = MuzzleFlashTiming.scale(shot.age(), flash.getScale());
        if (scale <= 0) return;
        ResourceLocation texture = TACZClientAssetManager.INSTANCE.getTextureLocation(flash.getTexture());
        if (texture == null) return;
        int oldMatrixMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        int oldActive = GL11.glGetInteger(org.lwjgl.opengl.GL13.GL_ACTIVE_TEXTURE);
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        int oldTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        float oldLightX = OpenGlHelper.lastBrightnessX, oldLightY = OpenGlHelper.lastBrightnessY;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        try {
            Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDepthMask(false);
            GL11.glColor4f(1, 1, 1, 1);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240, 240);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            layer(scale, shot.angle, 0f);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            layer(scale / 2f, shot.angle, 0.1f);
            if (Boolean.getBoolean("tacz.focusedSmoke") && !shot.logged) {
                shot.logged = true;
                com.tacz.legacy.TACZLegacy.logger.info(
                    "[FocusedSmoke] MUZZLE_FLASH_VISIBLE texture={} registered={} ageMs={} scale={} epoch={} view={} (draw submitted, not visual proof)",
                    flash.getTexture(), texture, shot.age(), flash.getScale(), shot.epoch,
                    thirdPersonEntity == null ? "first" : "third");
            }
        } finally {
            try { OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, oldLightX, oldLightY); }
            finally {
                // Pair the only cached texture mutation with cached restoration; other state is raw-only.
                GlStateManager.bindTexture(oldTexture);
                GL11.glPopAttrib();
                GL11.glMatrixMode(oldMatrixMode);
                GlStateManager.setActiveTexture(oldActive);
            }
        }
    }
    private static void layer(float scale, float angle, float yOffset) {
        GL11.glPushMatrix();
        try {
            GL11.glScalef(scale, scale, scale);
            GL11.glRotatef(angle, 0, 0, 1);
            GL11.glTranslatef(0, yOffset, 0);
            // Exactly the upstream south quad after SlotModel pivot and muzzle y=-1.
            // One face with culling disabled: never draw two coplanar blended faces.
            GL11.glBegin(GL11.GL_QUADS);
            try {
                GL11.glNormal3f(0, 0, 1);
                GL11.glTexCoord2f(1, 0); GL11.glVertex3f(-0.5f, -0.5f, -0.03125f);
                GL11.glTexCoord2f(0, 0); GL11.glVertex3f(0.5f, -0.5f, -0.03125f);
                GL11.glTexCoord2f(0, 1); GL11.glVertex3f(0.5f, 0.5f, -0.03125f);
                GL11.glTexCoord2f(1, 1); GL11.glVertex3f(-0.5f, 0.5f, -0.03125f);
            } finally { GL11.glEnd(); }
        } finally { GL11.glPopMatrix(); }
    }
}
