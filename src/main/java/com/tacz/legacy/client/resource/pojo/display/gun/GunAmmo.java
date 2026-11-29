package com.tacz.legacy.client.resource.pojo.display.gun;

import com.google.gson.annotations.SerializedName;
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoParticle;
import com.tacz.legacy.client.resource.pojo.display.ammo.HitSurfaceParticle;

import javax.annotation.Nullable;
import java.util.List;

public class GunAmmo {
    @Nullable
    @SerializedName("tracer_color")
    private String tracerColor = null;

    /**
     * 弹药粒子配置。上游用于子弹飞行/命中粒子；1.12.2 的 EnumParticleTypes
     * 与上游粒子注册名不一致，且当前移植层没有对应消费路径，字段仅解析保留。
     */
    @Nullable
    @SerializedName("particle")
    private AmmoParticle particle = null;

    /**
     * 命中表面特效粒子（上游 1.2.0，S4.5）：覆盖语义——非 null 时优先于
     * ammo display 的 hit_surface_particles。
     */
    @Nullable
    @SerializedName("hit_surface_particles")
    private List<HitSurfaceParticle> hitSurfaceParticles = null;

    /**
     * 是否生成弹孔（上游 1.2.0，S4.5）：覆盖语义——非 null 时优先于
     * ammo display 的 enable_bullet_hole；null = 未配置。
     */
    @Nullable
    @SerializedName("enable_bullet_hole")
    private Boolean bulletHoleEnabled = null;

    @Nullable
    public String getTracerColor() {
        return tracerColor;
    }

    @Nullable
    public AmmoParticle getParticle() {
        return particle;
    }

    @Nullable
    public List<HitSurfaceParticle> getHitSurfaceParticles() {
        return hitSurfaceParticles;
    }

    @Nullable
    public Boolean getBulletHoleEnabled() {
        return bulletHoleEnabled;
    }
}