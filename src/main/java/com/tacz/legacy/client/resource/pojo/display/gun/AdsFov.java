package com.tacz.legacy.client.resource.pojo.display.gun;

import javax.annotation.Nullable;

/**
 * 模型和世界 FOV 的开镜过渡可分别配置（CL02，上游 AdsFov 等价移植）——
 * 缺省或无效通道保留原行为（线性+独立平滑器）。
 */
public class AdsFov {
    private @Nullable Channel model;
    private @Nullable Channel world;

    public @Nullable Channel getModel() {
        return model != null && model.isValid() ? model : null;
    }

    public @Nullable Channel getWorld() {
        return world != null && world.isValid() ? world : null;
    }

    public static class Channel extends AdsCurve {
        // smooth 开关继承自 AdsCurve（缺省 true：保留原有 FOV 平滑器，可按通道关闭）。
    }
}
