package com.tacz.legacy.client.resource.pojo.display.gun;

import com.tacz.legacy.api.entity.IGunOperator;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.common.foundation.LegacyGunClock;
import com.tacz.legacy.common.resource.BulletCombatData;
import com.tacz.legacy.common.resource.GunCombatData;
import com.tacz.legacy.common.resource.GunDataAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.util.List;

/**
 * Client-side rangefinder runtime and `%rangefinder%` placeholder source.
 * Port of upstream TACZ 1.2.0 RangefinderManager with 1.12.2 APIs.
 *
 * The text is refreshed at most once per `refresh_tick`; the impact prediction
 * state is only reported while the player is aiming (ADS progress >= 0.9) and
 * looking at a pickable entity.
 */
@SideOnly(Side.CLIENT)
public final class RangefinderManager {
    private static final double ENTITY_XZ_EXPAND = 0.25;
    private static final double ENTITY_Y_EXPAND = 8.0;
    private static final long MILLIS_PER_TICK = 50L;
    private static final FloatBuffer PROJECTION_BUFFER = BufferUtils.createFloatBuffer(16);

    private static Rangefinder currentConfig;
    private static long lastUpdateTimestamp;
    private static int lastRefreshTick = 2;
    private static String text = RangefinderMath.MISS_TEXT;
    private static boolean hitEntity;
    private static double hitDistance;
    private static float impactProjectionY;
    private static int impactPredictionColor = 0xFFFFFFFF;
    private static float impactPredictionScale = 1.0f;
    private static boolean showImpactPrediction;

    private RangefinderManager() {
    }

    public static void resetTimestamps() {
        currentConfig = null;
        lastUpdateTimestamp = 0L;
        lastRefreshTick = 2;
        clearResult();
    }

    public static void setCurrentConfig(@Nullable Rangefinder config) {
        currentConfig = config;
    }

    public static void clearCurrentConfig() {
        currentConfig = null;
    }

    public static String getText(ItemStack stack) {
        if (currentConfig == null) {
            return "";
        }
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.player;
        if (player == null || stack == null || stack.isEmpty()) {
            lastUpdateTimestamp = 0L;
            clearResult();
            return RangefinderMath.MISS_TEXT;
        }
        int refreshTick = currentConfig.getRefreshTick();
        long now = LegacyGunClock.clientNowMillis();
        long window = refreshTick * MILLIS_PER_TICK;
        if (lastUpdateTimestamp != 0L && now >= lastUpdateTimestamp && now - lastUpdateTimestamp <= window
                && refreshTick == lastRefreshTick) {
            return text;
        }
        lastUpdateTimestamp = now;
        lastRefreshTick = refreshTick;
        updateResult(player, stack, currentConfig);
        return text;
    }

    public static boolean shouldRenderImpactPrediction() {
        if (!showImpactPrediction) {
            return false;
        }
        EntityPlayerSP player = Minecraft.getMinecraft().player;
        long now = LegacyGunClock.clientNowMillis();
        long window = (lastRefreshTick + 1L) * MILLIS_PER_TICK;
        if (player == null || lastUpdateTimestamp == 0L || now < lastUpdateTimestamp || now - lastUpdateTimestamp > window) {
            showImpactPrediction = false;
            return false;
        }
        if (IGunOperator.fromLivingEntity(player).getSynAimingProgress() < 0.9f) {
            showImpactPrediction = false;
            return false;
        }
        return true;
    }

    public static float getImpactProjectionY() {
        return impactProjectionY;
    }

    public static int getImpactPredictionColor() {
        return impactPredictionColor;
    }

    public static float getImpactPredictionScale() {
        return impactPredictionScale;
    }

    private static void updateResult(EntityPlayerSP player, ItemStack stack, Rangefinder config) {
        impactPredictionColor = config.getImpactPredictionColor();
        impactPredictionScale = config.getImpactPredictionScale();
        if (!(stack.getItem() instanceof IGun)) {
            clearResult();
            return;
        }
        IGun iGun = (IGun) stack.getItem();
        if (IGunOperator.fromLivingEntity(player).getSynAimingProgress() < 0.9f) {
            clearResult();
            return;
        }

        Minecraft mc = Minecraft.getMinecraft();
        float partialTicks = mc.getRenderPartialTicks();
        float maxDistance = config.getMaxDistance();
        Vec3d start = player.getPositionEyes(partialTicks);
        Vec3d look = player.getLook(partialTicks);
        Vec3d end = start.add(look.scale(maxDistance));

        RayTraceResult blockResult = player.world.rayTraceBlocks(start, end, false, true, false);
        boolean blockHit = blockResult != null && blockResult.typeOfHit == RayTraceResult.Type.BLOCK;
        double blockDistance = blockHit ? start.distanceTo(blockResult.hitVec) : Double.MAX_VALUE;
        EntityHit entityHit = findEntityHit(player, start, end, blockDistance);

        if (entityHit != null) {
            double distance = start.distanceTo(entityHit.hitPos);
            setDistanceText(distance, true, maxDistance);
            updateImpactPrediction(player, stack, iGun, config, distance);
        } else if (blockHit) {
            setDistanceText(blockDistance, false, maxDistance);
            showImpactPrediction = false;
        } else {
            clearResult();
        }
    }

    @Nullable
    private static EntityHit findEntityHit(EntityPlayerSP player, Vec3d start, Vec3d end, double maxDistance) {
        double minX = Math.min(start.x, end.x) - ENTITY_XZ_EXPAND;
        double minY = Math.min(start.y, end.y) - ENTITY_Y_EXPAND;
        double minZ = Math.min(start.z, end.z) - ENTITY_XZ_EXPAND;
        double maxX = Math.max(start.x, end.x) + ENTITY_XZ_EXPAND;
        double maxY = Math.max(start.y, end.y) + ENTITY_Y_EXPAND;
        double maxZ = Math.max(start.z, end.z) + ENTITY_XZ_EXPAND;
        AxisAlignedBB scanBox = new AxisAlignedBB(minX, minY, minZ, maxX, maxY, maxZ);
        List<Entity> entities = player.world.getEntitiesWithinAABBExcludingEntity(player, scanBox);

        EntityHit best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Entity entity : entities) {
            if (entity == null || entity == player || !entity.isEntityAlive() || isSpectator(entity)) {
                continue;
            }
            AxisAlignedBB box = entity.getEntityBoundingBox().grow(ENTITY_XZ_EXPAND, ENTITY_Y_EXPAND, ENTITY_XZ_EXPAND);
            RayTraceResult intercept = box.calculateIntercept(start, end);
            if (intercept == null || intercept.hitVec == null) {
                continue;
            }
            double distance = start.distanceTo(intercept.hitVec);
            if (distance <= maxDistance && distance < bestDistance) {
                bestDistance = distance;
                best = new EntityHit(intercept.hitVec);
            }
        }
        return best;
    }

    private static boolean isSpectator(Entity entity) {
        return entity instanceof net.minecraft.entity.player.EntityPlayer
                && ((net.minecraft.entity.player.EntityPlayer) entity).isSpectator();
    }

    private static void setDistanceText(double distance, boolean entityHit, float maxDistance) {
        hitDistance = distance;
        hitEntity = entityHit;
        text = RangefinderMath.formatDistance(distance, maxDistance);
    }

    private static void clearResult() {
        text = RangefinderMath.MISS_TEXT;
        hitEntity = false;
        hitDistance = 0.0;
        impactProjectionY = 0.0f;
        showImpactPrediction = false;
    }

    private static void updateImpactPrediction(EntityPlayerSP player, ItemStack stack, IGun iGun,
                                               Rangefinder config, double distance) {
        showImpactPrediction = false;
        if (!hitEntity || !config.isShowImpactPrediction() || RangefinderMath.MISS_TEXT.equals(text) || distance <= 0.0) {
            return;
        }
        GunCombatData gunData = GunDataAccessor.getGunData(iGun.getGunId(stack));
        if (gunData == null) {
            return;
        }
        BulletCombatData bulletData = gunData.getBulletData();
        if (bulletData == null) {
            return;
        }
        float speedPerSecond = GunDataAccessor.getEffectiveAmmoSpeedPerSecond(stack, iGun, gunData);
        if (speedPerSecond <= 0.0f) {
            return;
        }
        Vec3d look = player.getLook(Minecraft.getMinecraft().getRenderPartialTicks());
        float speedPerTick = speedPerSecond / 20.0f;
        double drop = RangefinderMath.calculateDrop(
                distance,
                look.y,
                speedPerTick,
                bulletData.getGravity(),
                bulletData.getFriction()
        );
        float projection = RangefinderMath.projectionY(drop, distance, currentTanHalfFov());
        if (Float.isNaN(projection)) {
            return;
        }
        impactProjectionY = projection;
        showImpactPrediction = true;
    }

    /**
     * Derive tan(fov/2) from the live projection matrix so the prediction box uses
     * the same camera (including ADS fov animation) as the rendered frame. Falls
     * back to the configured world fov when no perspective projection is bound.
     */
    private static float currentTanHalfFov() {
        try {
            PROJECTION_BUFFER.clear();
            GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, PROJECTION_BUFFER);
            PROJECTION_BUFFER.rewind();
            float p11 = PROJECTION_BUFFER.get(5);
            if (Float.isFinite(p11) && p11 > 1.0E-4f) {
                return 1.0f / p11;
            }
        } catch (RuntimeException ignored) {
            // fall through to the configured fov
        }
        float fov = Minecraft.getMinecraft().gameSettings.fovSetting;
        return (float) Math.tan(Math.toRadians(fov) / 2.0);
    }

    private static final class EntityHit {
        private final Vec3d hitPos;

        private EntityHit(Vec3d hitPos) {
            this.hitPos = hitPos;
        }
    }
}
