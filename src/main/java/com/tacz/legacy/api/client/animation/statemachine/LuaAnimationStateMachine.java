package com.tacz.legacy.api.client.animation.statemachine;

import com.tacz.legacy.api.client.animation.AnimationController;
import com.tacz.legacy.api.client.animation.ObjectAnimationParticleChannel;
import com.tacz.legacy.api.client.animation.ParticleEffectData;
import javax.annotation.Nonnull;

import java.util.function.Consumer;

public class LuaAnimationStateMachine<T extends AnimationStateContext> extends AnimationStateMachine<T> {
    Consumer<T> initializeFunc;
    Consumer<T> exitFunc;

    private ObjectAnimationParticleChannel particleChannel;

    /** CL06：动画 particle_effects 通道（与 soundChannel 同模式）。 */
    protected void setParticleChannel(@Nonnull ObjectAnimationParticleChannel channel) {
        this.particleChannel = channel;
    }

    /** CL06：取出本帧跨过关键帧的粒子请求并清空。 */
    public java.util.List<ParticleEffectData> consumePendingParticles() {
        java.util.List<ParticleEffectData> fromController = getAnimationController().consumePendingParticles();
        java.util.List<ParticleEffectData> fromChannel = particleChannel == null
                ? java.util.Collections.emptyList()
                : java.util.Collections.emptyList(); // channel 级请求已由 runner 汇入 controller
        if (fromChannel.isEmpty()) {
            return fromController;
        }
        java.util.List<ParticleEffectData> merged = new java.util.ArrayList<>(fromController);
        merged.addAll(fromChannel);
        return merged;
    }

    LuaAnimationStateMachine(AnimationController animationController) {
        super(animationController);
    }

    @Override
    public void initialize() {
        if (this.initializeFunc != null) {
            this.initializeFunc.accept(this.context);
        }
        super.initialize();
    }

    @Override
    public void exit() {
        if (this.exitFunc != null) {
            this.exitFunc.accept(this.context);
        }
        super.exit();
    }
}
