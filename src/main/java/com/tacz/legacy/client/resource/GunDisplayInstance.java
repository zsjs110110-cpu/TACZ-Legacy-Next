package com.tacz.legacy.client.resource;

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.tacz.legacy.TACZLegacy;
import com.tacz.legacy.api.client.animation.AnimationController;
import com.tacz.legacy.api.client.animation.Animations;
import com.tacz.legacy.api.client.animation.ObjectAnimation;
import com.tacz.legacy.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.legacy.api.client.animation.statemachine.LuaStateMachineFactory;
import com.tacz.legacy.client.animation.statemachine.GunAnimationStateContext;
import com.tacz.legacy.client.model.BedrockAnimatedModel;
import com.tacz.legacy.client.model.BedrockGunModel;
import com.tacz.legacy.client.resource.gltf.GltfAnimationData;
import com.tacz.legacy.client.resource.pojo.animation.bedrock.BedrockAnimationFile;
import com.tacz.legacy.client.resource.pojo.display.gun.DefaultAnimationType;
import com.tacz.legacy.client.resource.pojo.display.gun.AmmoCountStyle;
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay;
import com.tacz.legacy.client.resource.pojo.display.gun.GunLod;
import com.tacz.legacy.client.resource.pojo.display.LaserConfig;
import com.tacz.legacy.client.resource.pojo.display.SoundData;
import com.tacz.legacy.client.resource.pojo.display.gun.ShellEjection;
import com.tacz.legacy.client.resource.pojo.display.gun.GunTransform;
import com.tacz.legacy.client.resource.pojo.display.gun.TextShow;
import com.tacz.legacy.client.resource.pojo.model.BedrockVersion;
import com.tacz.legacy.sound.SoundManager;
import com.tacz.legacy.util.ColorHex;
import net.minecraft.util.ResourceLocation;
import org.apache.commons.lang3.StringUtils;
import org.luaj.vm2.LuaTable;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import com.tacz.legacy.common.resource.LuaSafeCoerce;

/**
 * 经过处理和校验的枪械显示运行时数据。
 * Port of upstream TACZ GunDisplayInstance for 1.12.2.
 */
public class GunDisplayInstance {
    private static final ResourceLocation DEFAULT_RIFLE_ANIMATION = new ResourceLocation("tacz", "rifle_default");
    private static final ResourceLocation DEFAULT_PISTOL_ANIMATION = new ResourceLocation("tacz", "pistol_default");

    private BedrockGunModel gunModel;
    private @Nullable LodModel lodModel;
    private @Nullable LuaAnimationStateMachine<GunAnimationStateContext> animationStateMachine;
    private @Nullable LuaTable stateMachineParam;
    private Map<String, SoundData> sounds = Maps.newHashMap();
    private @Nullable GunTransform transform;
    private @Nullable ShellEjection shellEjection;
    private ResourceLocation modelTexture;
    // 2026-10 B10：ironZoom 曾在这里再存一份，但没有任何消费者（瞄准倍率统一走
    // TACZGunPackPresentation.resolveGunIronZoom），已删除以免与 resolver 双源不一致。
    private float zoomModelFov = 70f;
    /**
     * CL02：常驻（腰射）状态枪模型 FOV（上游 model_fov；上游直读，本侧对齐 zoomModelFov 的
     * min(70) 钳制保持一致——FOV>70 会把枪模拉远，与既有 B10 语义冲突）。
     */
    private float modelFov = 70f;
    /** CL02：开镜定位分轴曲线（上游 ads_path）；可空=线性插值回退。 */
    private @Nullable com.tacz.legacy.client.resource.pojo.display.gun.AdsPath adsPath;
    /** CL02：世界/模型 FOV 开镜过渡曲线（上游 ads_fov）；可空=线性回退。 */
    private @Nullable com.tacz.legacy.client.resource.pojo.display.gun.AdsFov adsFov;
    private boolean showCrosshair = false;
    private AmmoCountStyle ammoCountStyle = AmmoCountStyle.NORMAL;
    /**
     * 枪模型是否使用半透明混合（display 的 {@code enable_transparency}）。
     * 渲染端据此关闭 alpha test，让枪包贴图里的半透明像素真正混合而不是被裁掉。
     */
    private boolean enableTransparency = false;
    /**
     * 第三人称姿势名（{@code display} 的 {@code third_person_animation}）。
     *
     * <p>缺省写 {@code "empty"} 是上游的语义：它不命中任何具名实现，
     * {@link com.tacz.legacy.api.client.other.ThirdPersonManager#getAnimation} 会回落到 {@code default}。
     */
    private String thirdPersonAnimation = "empty";
    /**
     * display 的 {@code player_animator_3rd}：playerAnimator 动画数据 id。
     * 1.12.2 上只有安装了 playeranimator 兼容库时才会被消费。
     */
    private @Nullable ResourceLocation playerAnimator3rd;
    private boolean playerAnimator3rdFixedHand = false;
    private @Nullable LaserConfig laserConfig;

    private GunDisplayInstance() {}

    @Nullable
    public static GunDisplayInstance create(GunDisplay display, TACZClientAssetManager assets) {
        GunDisplayInstance instance = new GunDisplayInstance();
        try {
            instance.checkTextureAndModel(display, assets);
            instance.checkLod(display, assets);
            instance.checkAnimation(display, assets);
            instance.checkSounds(display);
            instance.checkTransform(display);
            instance.checkShellEjection(display);
            instance.checkTextShow(display);
            instance.checkLaserConfig(display);
            instance.zoomModelFov = Math.min(display.getZoomModelFov(), 70f);
            instance.modelFov = Math.min(display.getModelFov(), 70f);
            instance.adsPath = display.getAdsPath() != null && display.getAdsPath().isValid() ? display.getAdsPath() : null;
            instance.adsFov = display.getAdsFov();
            instance.showCrosshair = display.isShowCrosshair();
            instance.ammoCountStyle = display.getAmmoCountStyle();
            instance.enableTransparency = display.enablesTransparency();
            instance.thirdPersonAnimation = StringUtils.defaultIfBlank(display.getThirdPersonAnimation(), "empty");
            instance.playerAnimator3rd = display.getPlayerAnimator3rd();
            instance.playerAnimator3rdFixedHand = display.is3rdFixedHand();
            return instance;
        } catch (Exception e) {
            TACZLegacy.logger.warn("Failed to create GunDisplayInstance: {}", e.getMessage());
            return null;
        }
    }

    private void checkTextureAndModel(GunDisplay display, TACZClientAssetManager assets) {
        ResourceLocation modelLocation = display.getModelLocation();
        if (modelLocation == null) throw new IllegalArgumentException("display missing model");
        TACZClientAssetManager.ModelData modelData = assets.getModel(modelLocation);
        if (modelData == null) throw new IllegalArgumentException("model not found: " + modelLocation);

        ResourceLocation textureLocation = display.getModelTexture();
        if (textureLocation == null) throw new IllegalArgumentException("display missing texture");
        modelTexture = textureLocation;

        gunModel = new BedrockGunModel(modelData.getPojo(), modelData.getVersion());
    }

    private void checkLod(GunDisplay display, TACZClientAssetManager assets) {
        GunLod gunLod = display.getGunLod();
        if (gunLod == null || gunLod.getModelLocation() == null || gunLod.getModelTexture() == null) {
            return;
        }
        TACZClientAssetManager.ModelData modelData = assets.getModel(gunLod.getModelLocation());
        if (modelData == null) {
            return;
        }
        BedrockGunModel model = new BedrockGunModel(modelData.getPojo(), modelData.getVersion());
        lodModel = new LodModel(model, gunLod.getModelTexture());
    }

    private void checkAnimation(GunDisplay display, TACZClientAssetManager assets) {
        ResourceLocation location = display.getAnimationLocation();
        AnimationController controller;
        if (location == null) {
            controller = new AnimationController(Lists.newArrayList(), gunModel);
        } else {
            BedrockAnimationFile animFile = assets.getAnimationFile(location);
            if (animFile != null) {
                controller = Animations.createControllerFromBedrock(animFile, gunModel);
            } else {
                GltfAnimationData gltfAnimation = assets.getGltfAnimation(location);
                if (gltfAnimation == null) {
                    throw new IllegalArgumentException("animation not found: " + location);
                }
                controller = Animations.createControllerFromGltf(gltfAnimation, gunModel);
            }
        }
        ResourceLocation fallbackLocation = resolveFallbackAnimationLocation(display);
        if (fallbackLocation != null) {
            BedrockAnimationFile fallbackFile = assets.getAnimationFile(fallbackLocation);
            if (fallbackFile == null) throw new IllegalArgumentException("animation not found: " + fallbackLocation);
            provideAnimationPrototypesIfAbsent(controller, fallbackFile);
        }
        if (location == null && fallbackLocation == null && display.getStateMachineLocation() == null) {
            // A display that borrows an animated model also needs that model's resting grip.
            // Keep the borrowed clip local to static_idle so the new gun retains its own action behavior.
            BedrockAnimationFile idleSource = assets.getSharedModelIdleAnimation(display);
            if (idleSource != null) {
                for (ObjectAnimation animation : Animations.createAnimationFromBedrock(idleSource)) {
                    if ("static_idle".equals(animation.name)) {
                        controller.providePrototypeIfAbsent(animation.name, () -> new ObjectAnimation(animation));
                        break;
                    }
                }
            }
        }
        // Initialize state machine
        ResourceLocation smLocation = display.getStateMachineLocation();
        if (smLocation == null) {
            smLocation = new ResourceLocation("tacz", "default_state_machine");
        }
        LuaTable script = assets.getScript(smLocation);
        if (script != null) {
            animationStateMachine = new LuaStateMachineFactory<GunAnimationStateContext>()
                    .setController(controller)
                    .setLuaScripts(script)
                    .build();
        } else {
            TACZLegacy.logger.warn("State machine script not found: {}, gun will have no animation", smLocation);
        }
        // Load state machine params
        Map<String, Object> params = display.getStateMachineParam();
        if (params != null) {
            stateMachineParam = new LuaTable();
            for (Map.Entry<String, Object> entry : params.entrySet()) {
                stateMachineParam.set(entry.getKey(), LuaSafeCoerce.coerce(entry.getValue()));
            }
        }
    }

    @Nullable
    static ResourceLocation resolveFallbackAnimationLocation(GunDisplay display) {
        ResourceLocation explicit = display.getDefaultAnimation();
        if (explicit != null) {
            return explicit;
        }
        return resolveBuiltInDefaultAnimation(display.getDefaultAnimationType());
    }

    @Nullable
    static ResourceLocation resolveBuiltInDefaultAnimation(@Nullable DefaultAnimationType type) {
        if (type == null) {
            return null;
        }
        switch (type) {
            case RIFLE:
                return DEFAULT_RIFLE_ANIMATION;
            case PISTOL:
                return DEFAULT_PISTOL_ANIMATION;
            default:
                return null;
        }
    }

    static void provideAnimationPrototypesIfAbsent(AnimationController controller, BedrockAnimationFile animationFile) {
        List<ObjectAnimation> animationList = Animations.createAnimationFromBedrock(animationFile);
        for (ObjectAnimation animation : animationList) {
            controller.providePrototypeIfAbsent(animation.name, () -> new ObjectAnimation(animation));
        }
    }

    private void checkSounds(GunDisplay display) {
        Map<String, SoundData> soundMaps = display.getSounds();
        if (soundMaps != null && !soundMaps.isEmpty()) {
            soundMaps.putIfAbsent(SoundManager.HEAD_HIT_SOUND, SoundData.of(new ResourceLocation(TACZLegacy.MOD_ID, SoundManager.HEAD_HIT_SOUND)));
            soundMaps.putIfAbsent(SoundManager.FLESH_HIT_SOUND, SoundData.of(new ResourceLocation(TACZLegacy.MOD_ID, SoundManager.FLESH_HIT_SOUND)));
            soundMaps.putIfAbsent(SoundManager.KILL_SOUND, SoundData.of(new ResourceLocation(TACZLegacy.MOD_ID, SoundManager.KILL_SOUND)));
            sounds.putAll(soundMaps);
        }
    }

    private void checkTransform(GunDisplay display) {
        GunTransform t = display.getTransform();
        if (t == null || t.getScale() == null) {
            transform = GunTransform.getDefault();
        } else {
            transform = t;
        }
    }

    private void checkShellEjection(GunDisplay display) {
        shellEjection = display.getShellEjection();
        gunModel.setShellEjection(shellEjection);
        if (lodModel != null) {
            lodModel.getModel().setShellEjection(shellEjection);
        }
    }

    private void checkTextShow(GunDisplay display) {
        Map<String, TextShow> textShowMap = collectTextShowMap(display.getTextShows());
        gunModel.setTextShowList(textShowMap);
    }

    private void checkLaserConfig(GunDisplay display) {
        laserConfig = display.getLaserConfig();
    }

    private static Map<String, TextShow> collectTextShowMap(Map<String, TextShow> configuredTextShows) {
        Map<String, TextShow> textShowMap = Maps.newHashMap();
        configuredTextShows.forEach((key, value) -> {
            if (StringUtils.isNoneBlank(key)) {
                value.setColorInt(ColorHex.colorTextToRgbInt(value.getColorText()));
                textShowMap.put(key, value);
            }
        });
        return textShowMap;
    }

    // --- Getters ---

    public BedrockGunModel getGunModel() {
        return gunModel;
    }

    @Nullable
    public LodModel getLodModel() {
        return lodModel;
    }

    /**
     * Set the active gun texture for hand renderers so they can restore it
     * after binding the player skin texture.
     */
    public void setActiveGunTexture(@Nullable ResourceLocation texture) {
        if (gunModel != null) {
            gunModel.setActiveGunTexture(texture);
        }
    }

    @Nullable
    public LuaAnimationStateMachine<GunAnimationStateContext> getAnimationStateMachine() {
        return animationStateMachine;
    }

    @Nullable
    public LuaTable getStateMachineParam() {
        return stateMachineParam;
    }

    /**
     * 按音效键取音效条目（S3.4 对齐上游 GunDisplayInstance#getSounds(String)）：
     * 返回 null 表示该键未配置。
     */
    @Nullable
    public SoundData getSound(String name) {
        return sounds.get(name);
    }

    public Map<String, SoundData> getSounds() {
        return sounds;
    }

    @Nullable
    public GunTransform getTransform() {
        return transform;
    }

    @Nullable
    public ShellEjection getShellEjection() {
        return shellEjection;
    }

    public ResourceLocation getModelTexture() {
        return modelTexture;
    }

    public float getZoomModelFov() {
        return zoomModelFov;
    }

    /** CL02：常驻（腰射）状态枪模型 FOV。 */
    public float getModelFov() {
        return modelFov;
    }

    /** CL02：开镜定位分轴曲线；null=回退线性插值。 */
    @Nullable
    public com.tacz.legacy.client.resource.pojo.display.gun.AdsPath getAdsPath() {
        return adsPath;
    }

    /** CL02：世界/模型 FOV 开镜过渡曲线；null=回退线性。 */
    @Nullable
    public com.tacz.legacy.client.resource.pojo.display.gun.AdsFov getAdsFov() {
        return adsFov;
    }

    public boolean isShowCrosshair() {
        return showCrosshair;
    }

    public AmmoCountStyle getAmmoCountStyle() {
        return ammoCountStyle;
    }

    public boolean isEnableTransparency() {
        return enableTransparency;
    }

    @Nullable
    public LaserConfig getLaserConfig() {
        return laserConfig;
    }

    /**
     * 第三人称姿势名，交给 {@link com.tacz.legacy.api.client.other.ThirdPersonManager} 解析。
     * 永远不会返回 null。
     */
    public String getThirdPersonAnimation() {
        return thirdPersonAnimation;
    }

    /**
     * display 的 {@code player_animator_3rd}，未声明时为 {@code null}。
     */
    @Nullable
    public ResourceLocation getPlayerAnimator3rd() {
        return playerAnimator3rd;
    }

    /**
     * display 的 {@code 3rd_fixed_hand}：为 true 时玩家Animator动画不叠加手部俯仰。
     */
    public boolean is3rdFixedHand() {
        return playerAnimator3rdFixedHand;
    }

    public static final class LodModel {
        private final BedrockGunModel model;
        private final ResourceLocation texture;

        private LodModel(BedrockGunModel model, ResourceLocation texture) {
            this.model = model;
            this.texture = texture;
        }

        public BedrockGunModel getModel() {
            return model;
        }

        public ResourceLocation getTexture() {
            return texture;
        }
    }
}
