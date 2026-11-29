package com.tacz.legacy.api.client.animation;

import java.util.Arrays;
import java.util.List;

/**
 * CL06（Port of upstream ObjectAnimationParticleChannel）：动画 {@code particle_effects}
 * 通道。在动画播放区间内收集跨过关键帧的粒子请求（左开右闭，支持循环回绕）。
 */
public class ObjectAnimationParticleChannel {
    public AnimationParticleChannelContent content;

    public ObjectAnimationParticleChannel() {
    }

    public ObjectAnimationParticleChannel(AnimationParticleChannelContent content) {
        this.content = content;
    }

    /** 收集 (fromTimeS, toTimeS] 区间内跨过的关键帧粒子请求。 */
    public void collectParticles(double fromTimeS, double toTimeS, List<ParticleEffectData> sink) {
        if (content == null || content.keyframeTimeS.length == 0 || fromTimeS == toTimeS) {
            return;
        }
        double to = toTimeS;
        if (fromTimeS > toTimeS && fromTimeS <= getEndTimeS()) {
            // 循环回绕：先播放 [0, to]，再播放 [from, end]
            collect(0, toTimeS, sink);
            to = getEndTimeS();
        }
        collect(fromTimeS, to, sink);
    }

    private void collect(double fromTimeS, double toTimeS, List<ParticleEffectData> sink) {
        int from = computeIndex(fromTimeS, true);
        int to = computeIndex(toTimeS, false);
        for (int i = from + 1; i <= to; i++) {
            sink.add(new ParticleEffectData(content.keyframeEffect[i], content.keyframeLocator[i]));
        }
    }

    public double getEndTimeS() {
        return content.keyframeTimeS[content.keyframeTimeS.length - 1];
    }

    private int computeIndex(double timeS, boolean open) {
        int index = Arrays.binarySearch(content.keyframeTimeS, timeS);
        if (index >= 0) {
            return open ? index - 1 : index;
        }
        return -index - 2;
    }
}
