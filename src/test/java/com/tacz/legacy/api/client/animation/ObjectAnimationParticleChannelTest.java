package com.tacz.legacy.api.client.animation;

import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * CL06：particle_effects 通道关键帧收集（左开右闭 + 循环回绕）纯逻辑回归。
 * 语义对齐上游 ObjectAnimationParticleChannel.collectParticles。
 */
public class ObjectAnimationParticleChannelTest {

    private ObjectAnimationParticleChannel channel(double[] times, String[] effects, String[] locators) {
        AnimationParticleChannelContent content = new AnimationParticleChannelContent();
        content.keyframeTimeS = times;
        content.keyframeEffect = effects;
        content.keyframeLocator = locators;
        return new ObjectAnimationParticleChannel(content);
    }

    @Test
    public void collectsCrossedKeyframesLeftOpenRightClosed() {
        ObjectAnimationParticleChannel ch = channel(
            new double[]{0.1, 0.3},
            new String[]{"tacz:reload_smoke", "tacz:reload_flash"},
            new String[]{"muzzle_flash", "body"});
        List<ParticleEffectData> sink = new ArrayList<>();
        // (0, 0.3]：0.1 与 0.3 两帧都跨过（播放从 0 开始推进到 0.3）
        ch.collectParticles(0.0, 0.3, sink);
        Assert.assertEquals(2, sink.size());
        Assert.assertEquals("tacz:reload_smoke", sink.get(0).getEffect());
        Assert.assertEquals("tacz:reload_flash", sink.get(1).getEffect());
        Assert.assertEquals("muzzle_flash", sink.get(0).getLocator());
        Assert.assertEquals("body", sink.get(1).getLocator());
    }

    @Test
    public void wraparoundCollectsTailThenHead() {
        ObjectAnimationParticleChannel ch = channel(
            new double[]{0.1, 0.3},
            new String[]{"tacz:tail", "tacz:head"},
            new String[]{"muzzle_flash", "body"});
        List<ParticleEffectData> sink = new ArrayList<>();
        // from=0.3 > to=0.1（循环回绕）：先 [0, 0.1] 命中尾部 0.1 帧，
        // 再 (0.3, end]——from=0.3 落在关键帧上，闭区间右端再次命中头部 0.3 帧（上游同语义）
        ch.collectParticles(0.3, 0.1, sink);
        Assert.assertEquals(2, sink.size());
        Assert.assertEquals("tacz:tail", sink.get(0).getEffect());
        Assert.assertEquals("tacz:head", sink.get(1).getEffect());
    }

    @Test
    public void sameIntervalCollectsNothing() {
        ObjectAnimationParticleChannel ch = channel(
            new double[]{0.1, 0.3},
            new String[]{"a", "b"},
            new String[]{null, null});
        List<ParticleEffectData> sink = new ArrayList<>();
        ch.collectParticles(0.15, 0.15, sink);
        Assert.assertTrue(sink.isEmpty());
    }

    @Test
    public void multipleKeyframesInOneIntervalAllCollected() {
        ObjectAnimationParticleChannel ch = channel(
            new double[]{0.1, 0.2, 0.3},
            new String[]{"a", "b", "c"},
            new String[]{"x", "y", "z"});
        List<ParticleEffectData> sink = new ArrayList<>();
        ch.collectParticles(0.05, 0.35, sink);
        Assert.assertEquals(3, sink.size());
        Assert.assertEquals("a", sink.get(0).getEffect());
        Assert.assertEquals("b", sink.get(1).getEffect());
        Assert.assertEquals("c", sink.get(2).getEffect());
        Assert.assertEquals("y", sink.get(1).getLocator());
    }

    @Test
    public void intervalBeyondEndCollectsNothing() {
        ObjectAnimationParticleChannel ch = channel(
            new double[]{0.1, 0.3},
            new String[]{"a", "b"},
            new String[]{null, null});
        List<ParticleEffectData> sink = new ArrayList<>();
        ch.collectParticles(0.5, 0.9, sink);
        Assert.assertTrue(sink.isEmpty());
    }

    @Test
    public void nullLocatorIsPreservedAsNull() {
        ObjectAnimationParticleChannel ch = channel(
            new double[]{0.1},
            new String[]{"tacz:effect"},
            new String[]{null});
        List<ParticleEffectData> sink = new ArrayList<>();
        ch.collectParticles(0.0, 0.3, sink);
        Assert.assertEquals(1, sink.size());
        Assert.assertNull(sink.get(0).getLocator());
    }
}
