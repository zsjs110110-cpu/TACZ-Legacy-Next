package com.tacz.legacy.client.renderer

import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import org.lwjgl.opengl.GL11
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * 上游 RenderDistance.inRenderHighPolyModelDistance 的 1.12.2 等价（S4.3）。
 *
 * 上游读 PoseStack 的 ModelView 矩阵平移分量（m30/m31/m32，视图空间物品位置）；
 * 1.12 无 PoseStack，TEISR 渲染时 GL 矩阵栈顶的 ModelView 矩阵等价（含实体平移），
 * 直接 glGetFloatv 读平移分量。
 *
 * 语义（对齐上游）：
 * - GunLodRenderDistance <= 0 → false（不按距离切换，始终走 LOD 渲染路径；
 *   调用方在 LOD 模型缺失时回退高模，观感与现状一致）
 * - 否则 平移模长平方 < distance² → true（高模）
 *
 * 上游 ScreenItemVboContext.isActive()（屏幕物品绘制永远高模）不需要等价：
 * 本侧 GUI 预览（TACZGuiModelPreviewRenderer）直接调 model.render，不经 TEISR，
 * 天然不进入本判定。
 */
@SideOnly(Side.CLIENT)
internal object LegacyRenderDistance {
    /** LWJGL2 将矩阵写入直接缓冲区，浮点视图必须按原生字节序读取。 */
    private val MATRIX_BUFFER: FloatBuffer = ByteBuffer.allocateDirect(64)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    fun inRenderHighPolyModelDistance(): Boolean {
        val distance = LegacyConfigManager.client.gunLodRenderDistance
        MATRIX_BUFFER.clear()
        // 1.12.2 MCP 映射名：LWJGL 的 glGetFloatv 在编译环境是 GL11.glGetFloat（同 glGetBooleanv→glGetBoolean 先例）
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX_BUFFER)
        val tx = MATRIX_BUFFER.get(12).toDouble()
        val ty = MATRIX_BUFFER.get(13).toDouble()
        val tz = MATRIX_BUFFER.get(14).toDouble()
        return isHighPolyDistance(distance, tx * tx + ty * ty + tz * tz)
    }

    /** 距离判定的纯逻辑（单测锁定语义）：0/负 = 始终走 LOD 渲染路径；否则平移模长平方 < distance² 才走高模。 */
    internal fun isHighPolyDistance(distance: Int, translationSq: Double): Boolean {
        if (distance <= 0) {
            return false
        }
        val d = distance.toDouble()
        return translationSq < d * d
    }
}
