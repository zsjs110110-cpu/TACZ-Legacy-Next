package com.tacz.legacy.client.resource.pojo.display.gun;

import com.google.gson.annotations.SerializedName;
import net.minecraft.util.math.MathHelper;

/**
 * 开镜进度中的一个运动窗口和缓动曲线（CL02，上游 AdsCurve 等价移植）。
 *
 * 上游 1.20 依赖 Mth/clamp，这里用 1.12.2 的 MathHelper；ease 全集 24 种与上游一致
 * （snake_case 优先，camelCase alternate 兼容）。
 */
public class AdsCurve {
    private float start = 0;
    private float end = 1;
    private Ease ease = Ease.LINEAR;
    private boolean clamp = true;

    /** FOV 通道平滑开关（ads_fov 用；定位曲线不用）。 */
    @SerializedName("smooth")
    private boolean smooth = true;

    public boolean isValid() {
        return Float.isFinite(start) && Float.isFinite(end)
                && start >= 0 && end <= 1 && start < end && ease != null;
    }

    public float evaluate(float progress) {
        float t = (progress - start) / (end - start);
        if (clamp) {
            t = MathHelper.clamp(t, 0, 1);
        }
        return ease.eval(t);
    }

    public boolean isSmooth() {
        return smooth;
    }

    private enum Ease {
        @SerializedName("linear") LINEAR {
            float eval(float t) { return t; }
        },
        @SerializedName(value = "ease_in_sine", alternate = "easeInSine") EASE_IN_SINE {
            float eval(float t) { return (float) (1 - Math.cos(t * Math.PI / 2)); }
        },
        @SerializedName(value = "ease_out_sine", alternate = "easeOutSine") EASE_OUT_SINE {
            float eval(float t) { return (float) Math.sin(t * Math.PI / 2); }
        },
        @SerializedName(value = "ease_in_out_sine", alternate = "easeInOutSine") EASE_IN_OUT_SINE {
            float eval(float t) { return (float) ((1 - Math.cos(t * Math.PI)) / 2); }
        },
        @SerializedName(value = "ease_in_quad", alternate = "easeInQuad") EASE_IN_QUAD {
            float eval(float t) { return t * t; }
        },
        @SerializedName(value = "ease_out_quad", alternate = "easeOutQuad") EASE_OUT_QUAD {
            float eval(float t) { return 1 - (1 - t) * (1 - t); }
        },
        @SerializedName(value = "ease_in_out_quad", alternate = "easeInOutQuad") EASE_IN_OUT_QUAD {
            float eval(float t) { return t < 0.5f ? 2 * t * t : 1 - (float) Math.pow(-2 * t + 2, 2) / 2; }
        },
        @SerializedName(value = "ease_in_cubic", alternate = "easeInCubic") EASE_IN_CUBIC {
            float eval(float t) { return t * t * t; }
        },
        @SerializedName(value = "ease_out_cubic", alternate = "easeOutCubic") EASE_OUT_CUBIC {
            float eval(float t) { return 1 - (1 - t) * (1 - t) * (1 - t); }
        },
        @SerializedName(value = "ease_in_out_cubic", alternate = "easeInOutCubic") EASE_IN_OUT_CUBIC {
            float eval(float t) { return t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2; }
        },
        @SerializedName(value = "ease_in_quart", alternate = "easeInQuart") EASE_IN_QUART {
            float eval(float t) { return (float) Math.pow(t, 4); }
        },
        @SerializedName(value = "ease_out_quart", alternate = "easeOutQuart") EASE_OUT_QUART {
            float eval(float t) { return 1 - (float) Math.pow(1 - t, 4); }
        },
        @SerializedName(value = "ease_in_out_quart", alternate = "easeInOutQuart") EASE_IN_OUT_QUART {
            float eval(float t) { return t < 0.5f ? 8 * (float) Math.pow(t, 4) : 1 - (float) Math.pow(-2 * t + 2, 4) / 2; }
        },
        @SerializedName(value = "ease_in_quint", alternate = "easeInQuint") EASE_IN_QUINT {
            float eval(float t) { return (float) Math.pow(t, 5); }
        },
        @SerializedName(value = "ease_out_quint", alternate = "easeOutQuint") EASE_OUT_QUINT {
            float eval(float t) { return 1 - (float) Math.pow(1 - t, 5); }
        },
        @SerializedName(value = "ease_in_out_quint", alternate = "easeInOutQuint") EASE_IN_OUT_QUINT {
            float eval(float t) { return t < 0.5f ? 16 * (float) Math.pow(t, 5) : 1 - (float) Math.pow(-2 * t + 2, 5) / 2; }
        },
        @SerializedName(value = "ease_in_expo", alternate = "easeInExpo") EASE_IN_EXPO {
            float eval(float t) { return t <= 0 ? 0 : t >= 1 ? 1 : (float) Math.pow(2, 10 * t - 10); }
        },
        @SerializedName(value = "ease_out_expo", alternate = "easeOutExpo") EASE_OUT_EXPO {
            float eval(float t) { return t <= 0 ? 0 : t >= 1 ? 1 : (float) (1 - Math.pow(2, -10.0 * t)); }
        },
        @SerializedName(value = "ease_in_out_expo", alternate = "easeInOutExpo") EASE_IN_OUT_EXPO {
            float eval(float t) {
                if (t <= 0) return 0;
                if (t >= 1) return 1;
                return t < 0.5f
                        ? (float) Math.pow(2, 20.0 * t - 10) / 2
                        : (float) (2 - Math.pow(2, -20.0 * t + 10)) / 2;
            }
        },
        @SerializedName(value = "ease_in_circ", alternate = "easeInCirc") EASE_IN_CIRC {
            // 圆弧曲线在单位区间外没有实数定义，始终限制其输入。
            float eval(float t) { return 1 - (float) Math.sqrt(1 - Math.pow(MathHelper.clamp(t, 0, 1), 2)); }
        },
        @SerializedName(value = "ease_out_circ", alternate = "easeOutCirc") EASE_OUT_CIRC {
            float eval(float t) { return (float) Math.sqrt(1 - Math.pow(MathHelper.clamp(t, 0, 1) - 1, 2)); }
        },
        @SerializedName(value = "ease_in_out_circ", alternate = "easeInOutCirc") EASE_IN_OUT_CIRC {
            float eval(float t) {
                float u = MathHelper.clamp(t, 0, 1);
                return u < 0.5f
                        ? (1 - (float) Math.sqrt(1 - Math.pow(2 * u, 2))) / 2
                        : ((float) Math.sqrt(1 - Math.pow(-2 * u + 2, 2)) + 1) / 2;
            }
        },
        @SerializedName(value = "ease_in_back", alternate = "easeInBack") EASE_IN_BACK {
            float eval(float t) { return (float) (2.70158 * t * t * t - 1.70158 * t * t); }
        },
        @SerializedName(value = "ease_out_back", alternate = "easeOutBack") EASE_OUT_BACK {
            float eval(float t) { return (float) (1 + 2.70158 * Math.pow(t - 1, 3) + 1.70158 * Math.pow(t - 1, 2)); }
        },
        @SerializedName(value = "ease_in_out_back", alternate = "easeInOutBack") EASE_IN_OUT_BACK {
            float eval(float t) {
                return t < 0.5f
                        ? (float) (Math.pow(2 * t, 2) * ((1.70158 * 1.525 + 1) * 2 * t - 1.70158 * 1.525) / 2)
                        : (float) (Math.pow(2 * t - 2, 2) * ((1.70158 * 1.525 + 1) * (2 * t - 2) + 1.70158 * 1.525) / 2 + 1);
            }
        },
        @SerializedName("smoothstep") SMOOTHSTEP {
            float eval(float t) { return t * t * (3 - 2 * t); }
        };

        abstract float eval(float t);
    }
}
