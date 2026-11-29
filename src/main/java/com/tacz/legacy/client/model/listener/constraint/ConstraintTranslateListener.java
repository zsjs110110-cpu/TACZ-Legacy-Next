package com.tacz.legacy.client.model.listener.constraint;

import com.tacz.legacy.api.client.animation.AnimationListener;
import com.tacz.legacy.api.client.animation.ObjectAnimationChannel;

public class ConstraintTranslateListener implements AnimationListener {
    private final ConstraintObject constraint;

    public ConstraintTranslateListener(ConstraintObject constraint) {
        this.constraint = constraint;
    }

    @Override
    public void update(float[] values, boolean blend) {
        // 先取绝对值（对齐上游 1.2.0 / Blockbench 5 约束语义）：位移约束只关心偏移量的大小。
        float x = Math.abs(values[0] * 16);
        float y = Math.abs(values[1] * 16);
        float z = Math.abs(values[2] * 16);
        if (blend) {
            constraint.translationConstraint.set(
                    Math.max(constraint.translationConstraint.x(), x),
                    Math.max(constraint.translationConstraint.y(), y),
                    Math.max(constraint.translationConstraint.z(), z)
            );
        } else {
            constraint.translationConstraint.set(x, y, z);
        }
    }

    @Override
    public float[] initialValue() {
        float[] recover = new float[3];
        if (constraint.bonesItem != null) {
            recover[0] = constraint.bonesItem.getPivot().get(0) / 16f;
            recover[1] = -constraint.bonesItem.getPivot().get(1) / 16f;
            recover[2] = constraint.bonesItem.getPivot().get(2) / 16f;
        } else {
            recover[0] = constraint.node.x / 16f;
            recover[1] = constraint.node.y / 16f;
            recover[2] = constraint.node.z / 16f;
        }
        return recover;
    }

    @Override
    public ObjectAnimationChannel.ChannelType getType() {
        return ObjectAnimationChannel.ChannelType.TRANSLATION;
    }
}
