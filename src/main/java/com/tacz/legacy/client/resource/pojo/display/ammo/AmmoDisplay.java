package com.tacz.legacy.client.resource.pojo.display.ammo;

import com.google.gson.annotations.SerializedName;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Ammo display POJO — deserialized from gun pack ammo display JSON.
 * Port of upstream TACZ AmmoDisplay.
 */
public class AmmoDisplay {
    @SerializedName("model")
    private ResourceLocation modelLocation;

    @SerializedName("texture")
    private ResourceLocation modelTexture;

    @Nullable
    @SerializedName("slot")
    private ResourceLocation slotTextureLocation;

    @Nullable
    @SerializedName("entity")
    private AmmoEntityDisplay ammoEntity;

    @Nullable
    @SerializedName("shell")
    private ShellDisplay shellDisplay;

    /**
     * 弹药飞行/命中粒子配置（上游 AmmoDisplay.particle）。
     * 与 {@code GunAmmo.particle} 同构；1.12.2 粒子注册名与上游不同，
     * 当前移植层没有对应消费路径，字段仅解析保留。
     */
    @Nullable
    @SerializedName("particle")
    private AmmoParticle particle;

    /**
     * 命中表面特效粒子配置（上游 1.2.0 AmmoDisplay.hit_surface_particles，S4.5）。
     * 枪 display 的 gun_ammo 段配置优先覆盖本列表；两者都缺省时无额外粒子。
     */
    @Nullable
    @SerializedName("hit_surface_particles")
    private List<HitSurfaceParticle> hitSurfaceParticles;

    /**
     * 命中方块碎屑粒子数量（S4.5）；null = 默认 3、clamp ≤32，语义与上游一致。
     */
    @Nullable
    @SerializedName("hit_block_particle_count")
    private Integer hitBlockParticleCount;

    /**
     * 是否生成弹孔（S4.5）；null = 默认 true；枪 display 的 gun_ammo 段可覆盖。
     */
    @Nullable
    @SerializedName("enable_bullet_hole")
    private Boolean bulletHoleEnabled;

    @Nullable
    @SerializedName("transform")
    private AmmoTransform transform;

    @SerializedName("tracer_color")
    private String tracerColor = "0xFFFFFF";

    public ResourceLocation getModelLocation() {
        return modelLocation;
    }

    public ResourceLocation getModelTexture() {
        return modelTexture;
    }

    @Nullable
    public ResourceLocation getSlotTextureLocation() {
        return slotTextureLocation;
    }

    @Nullable
    public AmmoEntityDisplay getAmmoEntity() {
        return ammoEntity;
    }

    @Nullable
    public ShellDisplay getShellDisplay() {
        return shellDisplay;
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
    public Integer getHitBlockParticleCount() {
        return hitBlockParticleCount;
    }

    @Nullable
    public Boolean getBulletHoleEnabled() {
        return bulletHoleEnabled;
    }

    @Nullable
    public AmmoTransform getTransform() {
        return transform;
    }

    public String getTracerColor() {
        return tracerColor;
    }

    /**
     * Post-deserialization texture path conversion.
     * Converts short texture names to full resource paths.
     */
    public void init() {
        if (modelTexture != null) {
            modelTexture = expandTexturePath(modelTexture);
        }
        if (slotTextureLocation != null) {
            slotTextureLocation = expandTexturePath(slotTextureLocation);
        }
        if (ammoEntity != null && ammoEntity.modelTexture != null) {
            ammoEntity.modelTexture = expandTexturePath(ammoEntity.modelTexture);
        }
        if (shellDisplay != null && shellDisplay.modelTexture != null) {
            shellDisplay.modelTexture = expandTexturePath(shellDisplay.modelTexture);
        }
    }

    private static ResourceLocation expandTexturePath(ResourceLocation shortId) {
        return new ResourceLocation(shortId.getNamespace(), "textures/" + shortId.getPath() + ".png");
    }
}
