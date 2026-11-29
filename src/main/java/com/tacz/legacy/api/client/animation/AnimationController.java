package com.tacz.legacy.api.client.animation;

import com.google.common.collect.Maps;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.function.Supplier;

public class AnimationController {
    protected final ArrayList<ObjectAnimationRunner> currentRunners = new ArrayList<>();

    // CL06：所有 runner 本帧累积的粒子请求
    private final java.util.ArrayList<ParticleEffectData> pendingParticles = new java.util.ArrayList<>();
    protected final ArrayList<Boolean> blending = new ArrayList<>();
    private final AnimationListenerSupplier listenerSupplier;
    private final ArrayList<Queue<AnimationPlan>> animationQueue = new ArrayList<>();
    protected Map<String, ObjectAnimation> prototypes = Maps.newHashMap();
    @Nullable
    protected Iterable<Integer> updatingTrackArray = null;

    public AnimationController(List<ObjectAnimation> animationPrototypes, AnimationListenerSupplier model) {
        for (ObjectAnimation prototype : animationPrototypes) {
            if (prototype == null) {
                continue;
            }
            prototypes.put(prototype.name, prototype);
        }
        this.listenerSupplier = model;
    }

    public void providePrototypeIfAbsent(String name, Supplier<ObjectAnimation> supplier) {
        if (!prototypes.containsKey(name)) {
            prototypes.put(name, supplier.get());
        }
    }

    public boolean containPrototype(String name) {
        return prototypes.containsKey(name);
    }

    @Nullable
    public ObjectAnimationRunner getAnimation(int track) {
        if (track >= currentRunners.size()) {
            return null;
        }
        return currentRunners.get(track);
    }

    public void removeAnimation(int track) {
        if (track < currentRunners.size()) {
            currentRunners.set(track, null);
        }
        if (track < animationQueue.size()) {
            animationQueue.set(track, null);
        }
    }

    public void queueAnimation(int track, Queue<AnimationPlan> queue) {
        for (int i = animationQueue.size(); i <= track; i++) {
            animationQueue.add(null);
        }
        animationQueue.set(track, queue);
        if (queue != null) {
            AnimationPlan plan = null;
            while (plan == null && !queue.isEmpty()) {
                plan = queue.poll();
            }
            if (plan != null) {
                run(track, plan.animationName, plan.playType, plan.transitionTimeS);
            }
        }
    }

    public void runAnimation(int track, String animationName, ObjectAnimation.PlayType playType, float transitionTimeS) {
        if (track < animationQueue.size()) {
            animationQueue.set(track, null);
        }
        run(track, animationName, playType, transitionTimeS);
    }

    synchronized private void run(int track, String animationName, ObjectAnimation.PlayType playType, float transitionTimeS) {
        ObjectAnimation prototype = prototypes.get(animationName);
        if (prototype == null) {
            return;
        }
        for (int i = currentRunners.size(); i <= track; i++) {
            currentRunners.add(null);
        }

        ObjectAnimation animation = new ObjectAnimation(prototype);
        animation.applyAnimationListeners(listenerSupplier);
        animation.playType = playType;
        ObjectAnimationRunner runner = new ObjectAnimationRunner(animation);
        runner.setProgressNs(0);
        runner.run();

        ObjectAnimationRunner oldRunner = currentRunners.get(track);
        if (transitionTimeS > 0) {
            if (oldRunner != null) {
                oldRunner.transition(runner, (long) (transitionTimeS * 1e9));
            } else {
                currentRunners.set(track, runner);
            }
        } else {
            currentRunners.set(track, runner);
        }
    }

    public void setBlending(int track, boolean blend) {
        for (int i = blending.size(); i <= track; i++) {
            blending.add(false);
        }
        blending.set(track, blend);
    }

    @Nullable
    public Iterable<Integer> getUpdatingTrackArray() {
        return updatingTrackArray;
    }

    public void setUpdatingTrackArray(@Nullable Iterable<Integer> updatingTrackArray) {
        this.updatingTrackArray = updatingTrackArray;
    }

    /** CL06：取出本帧动画 particle_effects 通道累积的粒子请求并清空。 */
    public java.util.List<ParticleEffectData> consumePendingParticles() {
        if (pendingParticles.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        java.util.List<ParticleEffectData> result = new java.util.ArrayList<>(pendingParticles);
        pendingParticles.clear();
        return result;
    }

    /**
     * CL06：收集所有动画原型里 particle_effects 引用的 locator 骨骼名。
     * 渲染端据此预缓存骨骼矩阵，避免首次触发时退回枪口位置。
     */
    public java.util.List<String> collectParticleLocators() {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        for (ObjectAnimation animation : prototypes.values()) {
            if (animation == null) {
                continue;
            }
            ObjectAnimationParticleChannel channel = animation.getParticleChannel();
            if (channel == null || channel.content == null || channel.content.keyframeLocator == null) {
                continue;
            }
            for (String locator : channel.content.keyframeLocator) {
                if (locator != null && !locator.isEmpty()) {
                    names.add(locator);
                }
            }
        }
        return new ArrayList<>(names);
    }

    synchronized public void update() {
        if (updatingTrackArray != null) {
            for (Integer track : updatingTrackArray) {
                this.updateByTrack(track, false);
            }
        } else {
            for (int i = 0; i < currentRunners.size(); i++) {
                updateByTrack(i, false);
            }
        }
    }

    synchronized public void updateSoundOnly() {
        for (int i = 0; i < currentRunners.size(); i++) {
            updateByTrack(i, true);
        }
    }

    private void updateByTrack(int track, boolean isSoundOnly) {
        if (track >= currentRunners.size()) {
            return;
        }
        boolean blend = track < blending.size() ? blending.get(track) : false;
        ObjectAnimationRunner runner = currentRunners.get(track);
        if (runner == null) {
            return;
        }
        if (runner.isRunning() || runner.isHolding() || runner.isPausing() || runner.isTransitioning()) {
            if (isSoundOnly) {
                runner.updateSoundOnly();
            } else {
                runner.update(blend);
            }
        }
        // CL06：汇入 runner 本帧跨过关键帧的粒子请求（渲染端 consumePendingParticles 排空）
        if (runner.isRunning() || runner.isHolding() || runner.isPausing() || runner.isTransitioning()) {
            pendingParticles.addAll(runner.consumeParticleEvents());
            if (runner.getTransitionTo() != null) {
                pendingParticles.addAll(runner.getTransitionTo().consumeParticleEvents());
            }
        }
        if (runner.getTransitionTo() != null) {
            if (isSoundOnly) {
                runner.getTransitionTo().updateSoundOnly();
            } else {
                runner.getTransitionTo().update(blend);
            }
            if (!runner.isTransitioning()) {
                currentRunners.set(track, runner.getTransitionTo());
                runner = runner.getTransitionTo();
            }
        }
        if ((runner.isHolding() || runner.isStopped()) && !runner.isTransitioning()) {
            if (track < animationQueue.size()) {
                Queue<AnimationPlan> queue = animationQueue.get(track);
                if (queue != null) {
                    AnimationPlan plan = null;
                    while (plan == null && !queue.isEmpty()) {
                        plan = queue.poll();
                    }
                    if (plan != null) {
                        run(track, plan.animationName, plan.playType, plan.transitionTimeS);
                    }
                }
            }
        }
    }
}
