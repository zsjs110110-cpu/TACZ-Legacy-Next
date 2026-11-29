package com.tacz.legacy.api.client.animation;

/** CL06：动画 particle_effects 通道内容（时间递增数组；与 sound channel 同构）。 */
public class AnimationParticleChannelContent {
    public double[] keyframeTimeS;
    public String[] keyframeEffect;
    public String[] keyframeLocator;
}
