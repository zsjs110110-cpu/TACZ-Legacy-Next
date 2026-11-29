package com.tacz.legacy.client.renderer.vbo

import com.tacz.legacy.client.model.bedrock.BedrockPart
import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.apache.logging.log4j.LogManager
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import java.nio.FloatBuffer
import java.util.Collections
import java.util.IdentityHashMap

/**
 * S4.2 VBO 缓存：第三人称枪械的 BedrockPart 静态顶点烘焙（上游 ExternalGunItemVboRenderer 等价）。
 *
 * 上游用 SBM v2 StaticMeshRenderer（几何按 appearance+context 缓存、300s 空闲回收）；
 * 1.12 没有该基建，等价手段为：
 * - 每 BedrockPart 一次性把 cubes 顶点烘焙成 GL15 VBO（POSITION_TEX_NORMAL：pos 3f+uv 2f+normal 3f），
 *   顶点序列与 BedrockPart.render 的 Tessellator 即时路径逐位一致（BedrockCube.bake 与 compile 平行实现，
 *   单测锁顶点一致）；
 * - 渲染矩阵链完全复用现状（BedrockPart.translateAndRotateAndScale 照常执行），动画只改矩阵不改顶点，
 *   所以 VBO 与即时模式可同帧混用；
 * - 缓存 key = BedrockPart 实例身份；/tacz reload 资产重建时 invalidate() 统一释放；
 * - 烘焙或 GL 调用失败（glGetError 非 NO_ERROR）时该 part 永久回退即时模式，不反复重试。
 *
 * 上游只有 THIRD_PERSON/GROUND/FIXED（非屏幕）上下文走 VBO，第一人称动画枪永不 VBO；
 * 本侧只有第三人称有 3D 物品渲染（掉落/展示是平面贴图），因此仅
 * TACZGunItemRenderer 第三人称分支 begin()/end() 包裹。
 */
@SideOnly(Side.CLIENT)
public object LegacyGunVboCache {
    private val LOGGER = LogManager.getLogger("TACZLegacy")

    /** POSITION_TEX_NORMAL 每顶点 8 个 float，stride 32 字节。 */
    private const val FLOATS_PER_VERTEX = 8
    private val BYTE_STRIDE = FLOATS_PER_VERTEX * 4

    private class PartVbo(val id: Int, val vertexCount: Int)

    /** CL22：生产环境的 client array 操作；单测用假实现注入部分 enable/disable 失败。 */
    private object GlClientArrayOps : ClientArrayOps {
        override fun enable(state: Int) = GL11.glEnableClientState(state)
        override fun disable(state: Int) = GL11.glDisableClientState(state)
    }

    private val cache = IdentityHashMap<BedrockPart, PartVbo>()

    /** 烘焙失败的 part：本次资产周期内不再重试（上游“明确不支持时回退”语义）。 */
    private val failed: MutableSet<BedrockPart> = Collections.newSetFromMap(IdentityHashMap())

    private var active = false

    /** 渲染器进入可 VBO 的上下文时调用（内部再校验配置开关）。 */
    @JvmStatic
    public fun begin() {
        active = LegacyConfigManager.client.staticItemGunVbo
    }

    /** 渲染器离开可 VBO 上下文（finally）时调用。 */
    @JvmStatic
    public fun end() {
        active = false
    }

    @JvmStatic
    public fun isActive(): Boolean = active

    /**
     * 画一个 part 的静态顶点。返回 true=VBO 已画；false=调用方回退 Tessellator 即时路径
     * （未激活/无 cubes/烘焙失败）。
     */
    @JvmStatic
    public fun drawPart(part: BedrockPart): Boolean {
        if (!active) {
            return false
        }
        if (part.cubes.isEmpty()) {
            return false
        }
        val baked = cache[part] ?: return bakePart(part)?.let { draw(part, it) } ?: false
        return draw(part, baked)
    }

    /**
     * 绘制契约：必须在客户端线程、存在当前 GL 上下文时调用。
     * 返回（无论成功/GL 错误/Java 异常）时恢复**调用入口**的 GL_ARRAY_BUFFER 绑定与
     * client vertex array 状态（enable 位 + 各数组指针），而不是把绑定归零；
     * 入口绑定为 0 时结果自然也是 0，但实现不以 0 为恢复目标。
     */
    private fun draw(part: BedrockPart, vbo: PartVbo): Boolean {
        // CL22：Java 异常与 GL 错误都必须走同一条失败清理路径；绑定与 client array
        // 在 finally 恢复为**调用前状态**（不是无条件归零/禁用）：
        // - glPushClientAttrib 保存/恢复 enable 位与各数组指针，覆盖部分 enable 失败；
        // - GL_ARRAY_BUFFER_BINDING 单独保存后恢复（不属于 client attrib）。
        var failedNow = false
        val previousBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)
        GL11.glPushClientAttrib(GL11.GL_CLIENT_VERTEX_ARRAY_BIT)
        try {
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo.id)
            GL11.glVertexPointer(3, GL11.GL_FLOAT, BYTE_STRIDE, 0L)
            GL11.glTexCoordPointer(2, GL11.GL_FLOAT, BYTE_STRIDE, 12L)
            GL11.glNormalPointer(GL11.GL_FLOAT, BYTE_STRIDE, 20L)
            val states = intArrayOf(
                GL11.GL_VERTEX_ARRAY,
                GL11.GL_TEXTURE_COORD_ARRAY,
                GL11.GL_NORMAL_ARRAY,
            )
            for (index in states.indices) {
                GL11.glEnableClientState(states[index])
            }
            GL11.glDrawArrays(GL11.GL_QUADS, 0, vbo.vertexCount)
            // 审计 §20：GL 错误不是异常——不查的话坏 buffer 会静默丢枪模。
            // 查错即回退即时模式并标记失败（与 bake 同语义）。
            val glError = GL11.glGetError()
            if (glError != GL11.GL_NO_ERROR) {
                LOGGER.warn("Gun VBO draw hit GL error {}, falling back to immediate mode for this part", glError)
                failedNow = true
                return false
            }
            return true
        } catch (t: Throwable) {
            LOGGER.warn("Gun VBO draw failed, falling back to immediate mode for this part: {}", t.toString())
            failedNow = true
            return false
        } finally {
            try {
                GL11.glPopClientAttrib()
            } catch (ignored: Throwable) {
            }
            try {
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previousBuffer)
            } catch (ignored: Throwable) {
            }
            if (failedNow) {
                cache.remove(part)
                failed.add(part)
                try {
                    GL15.glDeleteBuffers(vbo.id)
                } catch (ignored: Throwable) {
                }
            }
        }
    }

    private fun bakePart(part: BedrockPart): PartVbo? {
        if (part in failed) {
            return null
        }
        // CL22：bake 中途抛异常时同样要解绑并删除已生成的 buffer，否则会泄漏且 bind 状态残留。
        // 绑定同样恢复为入口值（不是固定 0）：bake 可能发生在任意非零绑定上下文中。
        var bufferId = 0
        var success = false
        val previousBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)
        try {
            var vertexCount = 0
            for (cube in part.cubes) {
                for (polygon in cube.polygons) {
                    vertexCount += polygon.vertices.size
                }
            }
            if (vertexCount <= 0) {
                return null
            }
            val buffer: FloatBuffer = BufferUtils.createFloatBuffer(vertexCount * FLOATS_PER_VERTEX)
            for (cube in part.cubes) {
                cube.bake(buffer)
            }
            buffer.flip()
            bufferId = GL15.glGenBuffers()
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, bufferId)
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buffer, GL15.GL_STATIC_DRAW)
            if (GL11.glGetError() != GL11.GL_NO_ERROR) {
                LOGGER.warn("Gun VBO bake hit a GL error, disabling VBO for this part")
                failed.add(part)
                return null
            }
            val vbo = PartVbo(bufferId, vertexCount)
            cache[part] = vbo
            success = true
            return vbo
        } catch (t: Throwable) {
            LOGGER.warn("Gun VBO bake failed ({}), falling back to immediate mode", t.toString())
            failed.add(part)
            return null
        } finally {
            try {
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previousBuffer)
            } catch (ignored: Throwable) {
            }
            if (!success) {
                if (bufferId != 0) {
                    try {
                        GL15.glDeleteBuffers(bufferId)
                    } catch (ignored: Throwable) {
                    }
                }
            }
        }
    }

    /** /tacz reload 资产重建时调用：释放全部 VBO（旧模型实例随之被替换，缓存必然整体失效）。 */
    @JvmStatic
    public fun invalidate() {
        for (vbo in cache.values) {
            try {
                GL15.glDeleteBuffers(vbo.id)
            } catch (ignored: Throwable) {
            }
        }
        cache.clear()
        failed.clear()
    }
}
