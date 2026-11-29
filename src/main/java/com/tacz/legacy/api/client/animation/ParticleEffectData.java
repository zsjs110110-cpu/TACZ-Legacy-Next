package com.tacz.legacy.api.client.animation;

import javax.annotation.Nullable;

/**
 * CL06：动画 {@code particle_effects} 关键帧数据（effect id + 可选定位骨骼名）。
 * 本地适配：上游用 SBM 库的同名类型（snowstorm 发射器），本地无该库，
 * 消费端按 effect id 启发式映射为原版世界粒子（登记差异）。
 */
public class ParticleEffectData {
    private final String effect;

    @Nullable
    private final String locator;

    public ParticleEffectData(String effect, @Nullable String locator) {
        this.effect = effect;
        this.locator = locator;
    }

    public String getEffect() {
        return effect;
    }

    @Nullable
    public String getLocator() {
        return locator;
    }
}
