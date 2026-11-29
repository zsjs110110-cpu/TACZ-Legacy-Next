package org.lwjgl;

import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/**
 * 仅供单元测试使用的 BufferUtils 桩（S3.2 BedrockGunModelBulletNodesTest）。
 *
 * <p>1.12.2 客户端的 LWJGL 只在游戏运行期由启动器注入，Gradle 测试 classpath 里没有
 * org.lwjgl；而 {@link com.tacz.legacy.client.model.bedrock.BedrockPart} 的类初始化需要
 * {@code BufferUtils.createFloatBuffer(16)}（矩阵缓冲，仅在真正渲染时使用）。</p>
 *
 * <p>本桩用堆缓冲代替直接缓冲，让测试可以实例化 Bedrock 模型树；
 * 测试从不执行渲染路径，语义不受影响。主产物（jar）不含本类。</p>
 */
public final class BufferUtils {
    private BufferUtils() {
    }

    public static FloatBuffer createFloatBuffer(int size) {
        return FloatBuffer.allocate(size);
    }

    public static IntBuffer createIntBuffer(int size) {
        return IntBuffer.allocate(size);
    }

    public static DoubleBuffer createDoubleBuffer(int size) {
        return DoubleBuffer.allocate(size);
    }
}
