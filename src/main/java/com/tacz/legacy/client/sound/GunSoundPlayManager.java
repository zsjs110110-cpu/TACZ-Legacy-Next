package com.tacz.legacy.client.sound;

import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.client.audio.TACZAudioRequestOrigin;
import com.tacz.legacy.client.audio.TACZAudioRuntime;
import com.tacz.legacy.client.resource.pojo.display.SoundData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.MarkerManager;

import javax.annotation.Nullable;

/**
 * Client-side sound playback for gun animation sounds.
 * Port of upstream TACZ SoundPlayManager, adapted for 1.12.2.
 */
@SideOnly(Side.CLIENT)
public class GunSoundPlayManager {
    private static final Marker MARKER = MarkerManager.getMarker("GunSound");
    private static final SoundPlaybackBackend MINECRAFT_BACKEND = GunSoundPlayManager::playWithMinecraft;
    @Nullable
    private static volatile SoundPlaybackBackend testingPlaybackBackend;

    @Nullable
    public static TACZClientSoundHandle playClientSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance) {
        return playClientSound(entity, soundName, volume, pitch, distance, TACZAudioRequestOrigin.GENERIC);
    }

    /**
     * S3.4（对齐上游 SoundPlayManager#playClientSound(Entity, SoundData, float, float, int)）：
     * SoundData 未配置 volume/pitch 时用传入 fallback（保持原有行为），配置了则覆盖；
     * 有 random_range 时在 ±range 内随机。随机源对齐上游 entity.level().random → entity.world.rand。
     */
    @Nullable
    public static TACZClientSoundHandle playClientSound(@Nullable Entity entity, @Nullable SoundData sound, float volume, float pitch, int distance) {
        if (sound == null) {
            return null;
        }
        java.util.Random random = entity != null && entity.world != null ? entity.world.rand : new java.util.Random();
        float resolvedVolume = sound.resolveVolume(random, volume);
        float resolvedPitch = sound.resolvePitch(random, pitch);
        // TACZ_PROBE=sounddebug：打印播放侧 resolve 结果（S3.4 活环境验收探针，沿 FirstPersonFovHooks 先例）
        String probe = System.getenv("TACZ_PROBE");
        if (probe != null && probe.contains("sounddebug")) {
            System.out.println("[S3SoundProbe] " + sound + " -> volume=" + resolvedVolume + " pitch=" + resolvedPitch
                    + " (fallback volume=" + volume + " pitch=" + pitch + ")");
        }
        return playClientSound(entity, sound.getSound(), resolvedVolume, resolvedPitch, distance);
    }

    @Nullable
    public static TACZClientSoundHandle playAnimationSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance) {
        return playClientSound(entity, soundName, volume, pitch, distance, TACZAudioRequestOrigin.ANIMATION);
    }

    @Nullable
    public static TACZClientSoundHandle playNetworkSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance) {
        return playClientSound(entity, soundName, volume, pitch, distance, TACZAudioRequestOrigin.SERVER_MESSAGE);
    }

    /**
     * S3.4（对齐上游 SoundPlayManager#playMessageSound）：网络消息携带的音效条目在播放侧 resolve，
     * 服务器下发的 volume/pitch 作为 fallback；保留 SERVER_MESSAGE 请求来源标记。
     */
    @Nullable
    public static TACZClientSoundHandle playNetworkSound(@Nullable Entity entity, @Nullable SoundData sound, float volume, float pitch, int distance) {
        if (sound == null) {
            return null;
        }
        java.util.Random random = entity != null && entity.world != null ? entity.world.rand : new java.util.Random();
        return playNetworkSound(entity, sound.getSound(), sound.resolveVolume(random, volume), sound.resolvePitch(random, pitch), distance);
    }

    @Nullable
    private static TACZClientSoundHandle playClientSound(@Nullable Entity entity, @Nullable ResourceLocation soundName, float volume, float pitch, int distance, TACZAudioRequestOrigin origin) {
        if (soundName == null) {
            return null;
        }
        SoundPlaybackBackend backend = testingPlaybackBackend;
        if (backend != null) {
            return backend.play(entity, soundName, volume, pitch, distance, origin);
        }
        return TACZAudioRuntime.play(entity, soundName, volume, pitch, distance, origin, MINECRAFT_BACKEND);
    }

    /**
     * Public test seam for interval/sound-channel tests.
     */
    public static void setPlaybackBackendForTesting(SoundPlaybackBackend backend) {
        testingPlaybackBackend = backend;
    }

    public static void resetPlaybackBackendForTesting() {
        testingPlaybackBackend = null;
    }

    public static float applyClientDistanceMix(@Nullable Entity entity, float volume, int distance) {
        if (entity == null || distance <= 0) {
            return volume;
        }
        try {
            Minecraft minecraft = Minecraft.getMinecraft();
            EntityPlayerSP player = minecraft == null ? null : minecraft.player;
            if (player == null) {
                return volume;
            }
            float mixVolume = volume * (1.0F - Math.min(1.0F, (float) Math.sqrt(player.getDistanceSq(entity.posX, entity.posY, entity.posZ)) / distance));
            return mixVolume * mixVolume;
        } catch (NoClassDefFoundError ignored) {
            return volume;
        }
    }

    @Nullable
    private static TACZClientSoundHandle playWithMinecraft(@Nullable Entity entity, ResourceLocation soundName, float volume, float pitch, int distance, TACZAudioRequestOrigin origin) {
        if (entity == null) {
            return null;
        }
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft == null || minecraft.getSoundHandler() == null) {
            return null;
        }
        GunSoundInstance instance = new GunSoundInstance(entity, distance, soundName, volume, pitch);
        TACZLegacy.logger.debug(MARKER, "Playing gun pack sound {} via {} (vol={}, pitch={}, dist={})", soundName, origin, volume, pitch, distance);
        minecraft.getSoundHandler().playSound(instance);
        return instance;
    }

    @FunctionalInterface
    public interface SoundPlaybackBackend {
        @Nullable
        TACZClientSoundHandle play(@Nullable Entity entity, ResourceLocation soundName, float volume, float pitch, int distance, TACZAudioRequestOrigin origin);
    }
}
