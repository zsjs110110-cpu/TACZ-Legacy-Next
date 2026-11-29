package com.tacz.legacy.client.resource.pojo.animation.bedrock;

import com.tacz.legacy.api.client.animation.ParticleEffectData;
import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;

/**
 * 基岩版动画 {@code particle_effects} 通道关键帧。
 * 键为时间（秒），值为 effect id + 可选定位骨骼名（对齐上游同构类）。
 */
public class ParticleEffectKeyframes {
    private final Double2ObjectRBTreeMap<ParticleEffectData> keyframes;

    public ParticleEffectKeyframes(Double2ObjectRBTreeMap<ParticleEffectData> keyframes) {
        this.keyframes = keyframes;
    }

    public Double2ObjectRBTreeMap<ParticleEffectData> getKeyframes() {
        return keyframes;
    }
}
