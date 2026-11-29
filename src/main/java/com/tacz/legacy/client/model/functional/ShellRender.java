package com.tacz.legacy.client.model.functional;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.api.item.IGun;
import com.tacz.legacy.client.model.BedrockAmmoModel;
import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.model.IFunctionalRenderer;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import com.tacz.legacy.client.resource.pojo.display.gun.ShellEjection;
import com.tacz.legacy.common.foundation.LegacyGunClock;
import com.tacz.legacy.common.resource.GunCombatData;
import com.tacz.legacy.common.resource.GunDataAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.nio.FloatBuffer;
import java.util.concurrent.ConcurrentLinkedDeque;

public class ShellRender implements IFunctionalRenderer {
    private static final int MAX_SHELL_COUNT = 128;
    private static final String FOCUSED_SMOKE_PROPERTY = "tacz.focusedSmoke";

    public static boolean isSelf = false;

    private final ConcurrentLinkedDeque<Data> shellQueue = new ConcurrentLinkedDeque<>();
    private final BedrockGunModel bedrockGunModel;
    private final int slotIndex;

    public ShellRender(BedrockGunModel bedrockGunModel, int slotIndex) {
        this.bedrockGunModel = bedrockGunModel;
        this.slotIndex = slotIndex;
    }

    public void addShell(Vector3f randomVelocity) {
        if (shellQueue.size() > MAX_SHELL_COUNT) {
            shellQueue.pollFirst();
        }
        double xRandom = Math.random() * randomVelocity.x();
        double yRandom = Math.random() * randomVelocity.y();
        double zRandom = Math.random() * randomVelocity.z();
        Vector3f randomOffset = new Vector3f((float) xRandom, (float) yRandom, (float) zRandom);
        // CL09：弹壳用暂停感知的 GunClock（wall clock 在单机暂停时继续推进，恢复后弹壳
        // 已飞行/过期——与上游 GunTime 语义对齐）；epoch 用于跨世界/重连残留失效。
        shellQueue.offerLast(new Data(LegacyGunClock.clientNowMillis(), LegacyGunClock.currentEpoch(), randomOffset));
    }

    public int getActiveShellCount() {
        return shellQueue.size();
    }

    @Override
    public void render(int light) {
        if (!isSelf) {
            return;
        }
        // COMP-09：光影阴影 pass 中不绘制抛壳（实测 KUDA 下本方法会在 2048x2048 阴影 FBO 被回调）
        if (com.tacz.legacy.client.render.ShadowPassGuard.isShadowPass()) {
            return;
        }
        ItemStack currentGunItem = bedrockGunModel.getCurrentGunItem();
        IGun iGun = IGun.getIGunOrNull(currentGunItem);
        if (iGun == null) {
            return;
        }
        ResourceLocation gunId = iGun.getGunId(currentGunItem);
        GunCombatData gunData = GunDataAccessor.getGunData(gunId);
        if (gunData == null || gunData.getAmmoId() == null) {
            return;
        }
        ShellEjection shellEjection = bedrockGunModel.getShellEjection();
        if (shellEjection == null) {
            shellQueue.clear();
            return;
        }
        // CL11/API-07：枪级抛壳模型优先（上游 ShellRender L57-66），缺省回退弹药级壳模型。
        // 传入当前物品栈，使物品级 GunDisplayId 覆盖同时作用于抛壳模型/贴图。
        TACZClientAssetManager.ShellRenderAsset shellAsset =
                TACZClientAssetManager.INSTANCE.getGunShellRenderAssetForGun(gunId, currentGunItem);
        if (shellAsset == null) {
            shellAsset = TACZClientAssetManager.INSTANCE.getAmmoShellRenderAsset(gunData.getAmmoId());
        }
        if (shellAsset == null) {
            return;
        }
        long lifeTime = Math.max((long) (shellEjection.getLivingTime() * 1000.0f), 0L);
        pruneExpired(lifeTime);
        if (shellQueue.isEmpty()) {
            return;
        }

        Matrix4f currentModelView = captureCurrentModelView();
        for (Data data : shellQueue) {
            if (data.modelView == null) {
                data.modelView = new Matrix4f(currentModelView);
            }
        }

        Minecraft.getMinecraft().getTextureManager().bindTexture(shellAsset.getTextureLocation());
        try {
            for (Data data : shellQueue) {
                renderSingleShell(gunId, shellAsset, shellEjection, data, lifeTime);
            }
        } finally {
            ResourceLocation activeGunTexture = bedrockGunModel.getActiveGunTexture();
            if (activeGunTexture != null) {
                Minecraft.getMinecraft().getTextureManager().bindTexture(activeGunTexture);
            }
        }
    }

    private void renderSingleShell(ResourceLocation gunId, TACZClientAssetManager.ShellRenderAsset shellAsset,
                                   ShellEjection shellEjection, Data data, long lifeTime) {
        if (data.modelView == null) {
            return;
        }

        // CL09：同上，elapsed 用 GunClock（暂停时弹壳悬停，恢复后衔接）
        double elapsedSeconds = (LegacyGunClock.clientNowMillis() - data.timeStamp) / 1000.0;
        Vector3f initialVelocity = shellEjection.getInitialVelocity();
        Vector3f acceleration = shellEjection.getAcceleration();
        Vector3f angularVelocity = shellEjection.getAngularVelocity();
        Vector3f randomOffset = data.randomOffset;

        double x = (initialVelocity.x() + randomOffset.x()) * elapsedSeconds + 0.5 * acceleration.x() * elapsedSeconds * elapsedSeconds;
        double y = (initialVelocity.y() + randomOffset.y()) * elapsedSeconds + 0.5 * acceleration.y() * elapsedSeconds * elapsedSeconds;
        double z = (initialVelocity.z() + randomOffset.z()) * elapsedSeconds + 0.5 * acceleration.z() * elapsedSeconds * elapsedSeconds;

        double xw = elapsedSeconds * angularVelocity.x();
        double yw = elapsedSeconds * angularVelocity.y();
        double zw = elapsedSeconds * angularVelocity.z();

        GlStateManager.pushMatrix();
        try {
            loadModelView(data.modelView);
            GlStateManager.translate(-x, -y, z);
            GlStateManager.rotate((float) -xw, 1.0f, 0.0f, 0.0f);
            GlStateManager.rotate((float) -yw, 0.0f, 1.0f, 0.0f);
            GlStateManager.rotate((float) zw, 0.0f, 0.0f, 1.0f);
            GlStateManager.translate(0.0f, -1.5f, 0.0f);
            shellAsset.getModel().render();
            logFocusedSmokeVisible(gunId, data, shellEjection, lifeTime, shellAsset);
        } finally {
            GlStateManager.popMatrix();
        }
    }

    private void pruneExpired(long lifeTime) {
        if (lifeTime <= 0L) {
            shellQueue.clear();
            return;
        }
        // CL09：epoch 失效——旧世界/重连前入队的弹壳整体清理（时间戳属于旧时基，恢复后
        // elapsed 为负会让弹壳倒飞回枪膛）。
        long currentEpoch = LegacyGunClock.currentEpoch();
        while (!shellQueue.isEmpty()) {
            Data data = shellQueue.peekFirst();
            if (data == null) {
                return;
            }
            if (data.epoch != currentEpoch) {
                shellQueue.pollFirst();
                continue;
            }
            if ((LegacyGunClock.clientNowMillis() - data.timeStamp) <= lifeTime) {
                return;
            }
            shellQueue.pollFirst();
        }
    }

    private Matrix4f captureCurrentModelView() {
        FloatBuffer buffer = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, buffer);
        buffer.rewind();
        return new Matrix4f().set(buffer);
    }

    private void loadModelView(Matrix4f modelView) {
        FloatBuffer buffer = BufferUtils.createFloatBuffer(16);
        modelView.get(buffer);
        buffer.rewind();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glLoadMatrix(buffer);
    }

    private void logFocusedSmokeVisible(ResourceLocation gunId, Data data, ShellEjection shellEjection, long lifeTime,
                                        TACZClientAssetManager.ShellRenderAsset shellAsset) {
        if (!isFocusedSmokeEnabled() || data.focusedSmokeVisibleLogged) {
            return;
        }
        data.focusedSmokeVisibleLogged = true;
        TACZLegacy.logger.info(
                "[FocusedSmoke] SHELL_VISIBLE gun={} slot={} active={} ageMs={} lifetimeMs={} shellTexture={} source={} initialVelocity={} randomVelocity={} acceleration={} angularVelocity={}",
                gunId,
                slotIndex,
                shellQueue.size(),
                Math.max(LegacyGunClock.clientNowMillis() - data.timeStamp, 0L),
                lifeTime,
                shellAsset.getTextureLocation(),
                gunShellAssetSource(gunId),
                formatVector(shellEjection.getInitialVelocity()),
                formatVector(shellEjection.getRandomVelocity()),
                formatVector(shellEjection.getAcceleration()),
                formatVector(shellEjection.getAngularVelocity())
        );
    }

    /** CL11：记录壳资产来自枪级 display 还是弹药级回退，便于 A/B 证据。 */
    private String gunShellAssetSource(ResourceLocation gunId) {
        return TACZClientAssetManager.INSTANCE.getGunShellRenderAssetForGun(gunId, null) != null ? "gun-display" : "ammo-fallback";
    }

    private static String formatVector(Vector3f vector) {
        return String.format("[%.3f,%.3f,%.3f]", vector.x(), vector.y(), vector.z());
    }

    private static boolean isFocusedSmokeEnabled() {
        return Boolean.parseBoolean(System.getProperty(FOCUSED_SMOKE_PROPERTY, "false"));
    }

    private static final class Data {
        private final long timeStamp;
        private final long epoch;
        private final Vector3f randomOffset;
        private @Nullable Matrix4f modelView;
        private boolean focusedSmokeVisibleLogged = false;

        private Data(long timeStamp, long epoch, Vector3f randomOffset) {
            this.timeStamp = timeStamp;
            this.epoch = epoch;
            this.randomOffset = randomOffset;
        }
    }
}