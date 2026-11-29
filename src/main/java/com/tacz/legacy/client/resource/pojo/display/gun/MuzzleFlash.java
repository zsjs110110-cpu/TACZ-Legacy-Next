package com.tacz.legacy.client.resource.pojo.display.gun;

import com.google.gson.annotations.SerializedName;

import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;

/**
 * S4.4：对齐上游 1.2.0 {@code MuzzleFlash}——在既有 texture/scale（DEFAULT 四边形火光）之上，
 * 新增 RENEW（粒子式枪口焰/烟）类型与全部驱动字段。
 *
 * <p>1.12.2 无 SnowStorm，RENEW 类型的实际粒子发射走 vanilla 等价
 * （见 {@code LegacyMuzzleParticles}）；本 pojo 只负责解析与 clamp，字段语义与上游逐字段一致。</p>
 */
public class MuzzleFlash {
    /** 枪口焰类型：DEFAULT=旧四边形火光；RENEW=粒子式（上游为 SnowStorm，本侧为 vanilla 等价）。
     * 包内写法为小写（上游默认包 "type": "renew"），用 @SerializedName 对齐。 */
    public enum Type {
        @SerializedName("default") DEFAULT,
        @SerializedName("renew") RENEW
    }

    public static final ResourceLocation DEFAULT_FIRST_PERSON_FLASH = new ResourceLocation("tacz", "muzzle_flash");
    public static final ResourceLocation DEFAULT_FIRST_PERSON_SMOKE = new ResourceLocation("tacz", "muzzle_flash_smoke");
    public static final ResourceLocation DEFAULT_THIRD_PERSON_FLASH = new ResourceLocation("tacz", "muzzle_flash");
    public static final ResourceLocation DEFAULT_THIRD_PERSON_SMOKE = new ResourceLocation("tacz", "muzzle_flash_smoke");

    @SerializedName("type")
    private Type type = Type.DEFAULT;

    @SerializedName("texture")
    protected ResourceLocation texture = null;

    @SerializedName("scale")
    private float scale = 1;

    /** Renew 开火时第一人称枪械的最低方块光，0 表示不额外照明。 */
    @SerializedName("flash_light_level")
    private int flashLightLevel = 15;

    /**
     * 第一人称火光粒子定义 id（上游对应 particle_definitions/ 下的定义）。
     * 缺省为 {@link #DEFAULT_FIRST_PERSON_FLASH}；显式写 {@code null} 表示第一人称不生成火光。
     */
    @SerializedName("first_person_flash")
    private ResourceLocation firstPersonFlash = DEFAULT_FIRST_PERSON_FLASH;

    /** 第一人称烟雾粒子定义 id。缺省为 {@link #DEFAULT_FIRST_PERSON_SMOKE}；显式 null 表示不生成烟雾。 */
    @SerializedName("first_person_smoke")
    private ResourceLocation firstPersonSmoke = DEFAULT_FIRST_PERSON_SMOKE;

    /** 第三人称火光粒子定义 id。缺省为 {@link #DEFAULT_THIRD_PERSON_FLASH}；显式 null 表示不生成火光。 */
    @SerializedName("third_person_flash")
    private ResourceLocation thirdPersonFlash = DEFAULT_THIRD_PERSON_FLASH;

    /** 第三人称烟雾粒子定义 id。缺省为 {@link #DEFAULT_THIRD_PERSON_SMOKE}；显式 null 表示不生成烟雾。 */
    @SerializedName("third_person_smoke")
    private ResourceLocation thirdPersonSmoke = DEFAULT_THIRD_PERSON_SMOKE;

    /** 粒子初速度倍率，缺省 1.0。 */
    @SerializedName("initial_speed_scale")
    private float initialSpeedScale = 1.0f;

    /** 烟雾粒子数量，缺省 0 表示使用粒子定义内置默认值（15）。 */
    @SerializedName("smoke_particle_count")
    private float smokeParticleCount = 0f;

    /** 枪烟尺寸倍率，与 {@code scale} 完全解耦；缺省 0 表示使用粒子定义内置默认大小（等价于 1.0）。 */
    @SerializedName("smoke_scale")
    private float smokeScale = 0f;

    /**
     * 枪烟的默认发射方向（裸枪状态）。单方向 {@code [x, y, z]} 或多方向 {@code [[x, y, z], ...]}，
     * {@code [0, 0, -1]} 为枪口正前方。不填、格式非法或零向量时视为不干预，保持均匀四散。
     */
    @SerializedName("smoke_direction")
    @Nullable
    private com.google.gson.JsonElement smokeDirection = null;

    /** 角度方向：平面角 0=右、90=上；外倾角为正时朝枪口前方。最多四路。 */
    @SerializedName("smoke_directions")
    @Nullable
    private com.google.gson.JsonElement smokeDirections = null;

    /** 每路烟雾的圆锥半角，单位为度。仅与角度方向配合使用。 */
    @SerializedName("smoke_spread_angle")
    @Nullable
    private Float smokeSpreadAngle = null;

    /** 枪烟方向的随机散布量，仅在配置了 {@code smoke_direction} 时生效；不填则用默认值。 */
    @SerializedName("smoke_spread")
    @Nullable
    private Float smokeSpread = null;

    public Type getType() {
        return type == null ? Type.DEFAULT : type;
    }

    public boolean isRenew() {
        return getType() == Type.RENEW;
    }

    public ResourceLocation getTexture() {
        return texture;
    }

    public float getScale() {
        return scale;
    }

    public int getFlashLightLevel() {
        return Math.max(0, Math.min(15, flashLightLevel));
    }

    /**
     * @return 第一人称火光粒子 id；{@code null} 表示显式配置为不生成
     */
    @Nullable
    public ResourceLocation getFirstPersonFlashId() {
        return firstPersonFlash;
    }

    /**
     * @return 第一人称烟雾粒子 id；{@code null} 表示显式配置为不生成
     */
    @Nullable
    public ResourceLocation getFirstPersonSmokeId() {
        return firstPersonSmoke;
    }

    /**
     * @return 第三人称火光粒子 id；{@code null} 表示显式配置为不生成
     */
    @Nullable
    public ResourceLocation getThirdPersonFlashId() {
        return thirdPersonFlash;
    }

    /**
     * @return 第三人称烟雾粒子 id；{@code null} 表示显式配置为不生成
     */
    @Nullable
    public ResourceLocation getThirdPersonSmokeId() {
        return thirdPersonSmoke;
    }

    public float getInitialSpeedScale() {
        return Float.isFinite(initialSpeedScale) ? initialSpeedScale : 1.0f;
    }

    /**
     * @return 烟雾粒子数量；0 表示使用粒子定义内置默认值
     */
    public float getSmokeParticleCount() {
        return Float.isFinite(smokeParticleCount) ? smokeParticleCount : 0f;
    }

    /**
     * @return 枪烟尺寸倍率；0 表示使用粒子定义内置默认大小
     */
    public float getSmokeScale() {
        return Float.isFinite(smokeScale) && smokeScale > 0f ? smokeScale : 0f;
    }

    /**
     * @return 归一化后的枪烟发射方向列表；未配置或配置非法时为 {@code null}（不干预，均匀四散）
     */
    @Nullable
    public float[][] getSmokeDirections() {
        return SmokeDirectionData.parseDirections(smokeDirection);
    }

    /**
     * @return 枪烟发射方向的随机散布量；未配置或非法时用默认值
     */
    public float getSmokeSpread() {
        return SmokeDirectionData.parseSpread(smokeSpread);
    }

    @Nullable
    public SmokeDirectionData.Config getSmokeDirectionConfig() {
        return SmokeDirectionData.parse(smokeDirections, smokeSpreadAngle, smokeDirection, smokeSpread);
    }
}
