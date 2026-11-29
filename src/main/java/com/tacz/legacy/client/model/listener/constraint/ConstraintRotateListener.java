package com.tacz.legacy.client.model.listener.constraint;

import com.tacz.legacy.api.client.animation.AnimationListener;
import com.tacz.legacy.api.client.animation.ObjectAnimationChannel;
import com.tacz.legacy.util.math.MathUtil;

public class ConstraintRotateListener implements AnimationListener {
    private final ConstraintObject constraint;

    public ConstraintRotateListener(ConstraintObject constraint) {
        this.constraint = constraint;
    }

    @Override
    public void update(float[] values, boolean blend) {
        if (values.length == 4) {
            values = MathUtil.toEulerAngles(values);
        }
        // 先取绝对值（对齐上游 1.2.0 / Blockbench 5 约束语义）：
        // 约束值只关心偏离量的大小，负角度与正角度等价；
        // 原实现用 toDegreePositive（归一化到 [0,360)），-0.5rad 会被算成 331° 而非 28.65°。
        float x = (float) Math.abs(Math.toDegrees(values[0]));
        float y = (float) Math.abs(Math.toDegrees(values[1]));
        float z = (float) Math.abs(Math.toDegrees(values[2]));
        if (blend) {
            constraint.rotationConstraint.set(
                    Math.max(constraint.rotationConstraint.x(), x),
                    Math.max(constraint.rotationConstraint.y(), y),
                    Math.max(constraint.rotationConstraint.z(), z)
            );
        } else {
            constraint.rotationConstraint.set(x, y, z);
        }
    }

    @Override
    public float[] initialValue() {
        return MathUtil.toQuaternion(constraint.node.xRot, constraint.node.yRot, constraint.node.zRot);
    }

    @Override
    public ObjectAnimationChannel.ChannelType getType() {
        return ObjectAnimationChannel.ChannelType.ROTATION;
    }
}
