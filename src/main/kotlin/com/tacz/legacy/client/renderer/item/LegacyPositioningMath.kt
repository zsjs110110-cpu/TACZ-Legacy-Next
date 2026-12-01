package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.client.model.bedrock.BedrockPart
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f

/**
 * A04：定位节点变换矩阵构造（上游 SbmGunTransforms 语义对齐）。
 *
 * 上游（1.20 SBM）：外部视角（fixed/ground/thirdperson_hand）以定位骨骼 anchor 为渲染根，
 * display 变换 = B·T(1.5)·[bind 链 R·T(pivot×s)]·S·T(-1.5)·B⁻¹ —— anchor 子树定位到
 * **bind 位置**（含 bind 旋转），display scale 逐轴作用在顶点与 bind 平移上，且外部视角无动画。
 *
 * 本侧（1.12）：渲染走完整 ModelPart 链（含动画）。定位矩阵需满足：
 *   P·Q·M_full·v == T(1.5)·chain·S·T(-1.5)·v   （v = anchor 局部顶点）
 * 其中 Q = T(1.5)·S·T(-1.5)（[applyScaleTransform]），M_full = root→anchor 运行时链。
 * 解出 P = T(1.5)·chain·S·T(-1.5)·M_full⁻¹·T(1.5)·S⁻¹·T(-1.5)：
 * - bind 状态（M_full == chain）时渲染 = T(1.5)·chain·S·T(-1.5)·v，与上游逐项一致；
 * - 动画状态（M_full = chain·anim）时 M_full⁻¹ 消掉动画增量，渲染与 bind 态相同
 *   （上游外部视角本就无动画，行为对齐）。
 *
 * chain 的 bind 旋转用 [BedrockPart.getInitRotX] 等初始值（动画改写 xRot 前的 bind 角），
 * 不用运行时 xRot；M_full⁻¹ 按运行时值逐层求逆（旋转 + bind 平移 + 动画 offset + 动画四元数）。
 * BedrockPart 的 xScale/yScale/zScale（模型内缩放）不在求逆范围——上游 SBM 已把它烘进顶点，
 * 本侧保留为已知差异（登记 UPSTREAM-DIFF）。
 */
internal object LegacyPositioningMath {

    /** Place the authored grip at the origin of Minecraft's held-item transform. */
    fun buildHeldItemMatrix(nodePath: List<BedrockPart>, scale: Vector3f?): Matrix4f? {
        val inverseGrip = runtimeChainMatrix(nodePath).invert()
        if (!inverseGrip.isFinite) return null
        return if (scale == null) inverseGrip else Matrix4f().scaling(scale).mul(inverseGrip)
    }

    /**
     * 构造定位节点变换矩阵 P。
     *
     * @param nodePath root→anchor 的骨骼链（非空、至少一层）
     * @param scale display 缩放（各分量非零）
     */
    fun buildPositioningMatrix(nodePath: List<BedrockPart>, scale: Vector3f): Matrix4f {
        // M_full⁻¹：运行时链的逆（leaf→root，与 [BedrockPart.translateAndRotateAndScale] 逐层互逆：
        // 动画四元数⁻¹ → 旋转⁻¹ → bind 平移⁻¹ → 动画 offset⁻¹）。
        val mFullInv = Matrix4f()
        for (i in nodePath.size - 1 downTo 0) {
            val part = nodePath[i]
            val quaternion = part.additionalQuaternion
            if (quaternion.x != 0f || quaternion.y != 0f || quaternion.z != 0f || quaternion.w != 1f) {
                mFullInv.mul(Matrix4f().rotation(Quaternionf(quaternion).conjugate()))
            }
            if (part.xRot != 0f) {
                mFullInv.rotate(-part.xRot, 1f, 0f, 0f)
            }
            if (part.yRot != 0f) {
                mFullInv.rotate(-part.yRot, 0f, 1f, 0f)
            }
            if (part.zRot != 0f) {
                mFullInv.rotate(-part.zRot, 0f, 0f, 1f)
            }
            mFullInv.translate(-part.x / 16f, -part.y / 16f, -part.z / 16f)
            mFullInv.translate(-part.offsetX, -part.offsetY, -part.offsetZ)
        }
        // P = T(1.5)·chain_s·S·T(-1.5)·M_full⁻¹·T(1.5)·S⁻¹·T(-1.5)
        // （chain_s 的 bind 平移带 scale 分量，对齐上游 bindX*scale.x()/16 语义）
        val chain = bindChainMatrix(nodePath, scale)
        val scaleMatrix = Matrix4f().scale(scale)
        val inverseScale = Matrix4f().scale(1f / scale.x(), 1f / scale.y(), 1f / scale.z())
        return Matrix4f()
            .translate(0f, 1.5f, 0f)
            .mul(chain)
            .mul(scaleMatrix)
            .mul(Matrix4f().translate(0f, -1.5f, 0f))
            .mul(mFullInv)
            .mul(Matrix4f().translate(0f, 1.5f, 0f))
            .mul(inverseScale)
            .mul(Matrix4f().translate(0f, -1.5f, 0f))
    }

    /**
     * 上游 bind 链：root→leaf 正向，bind 旋转（initRot）+ bind 平移带 scale 分量
     * （上游 SbmGunTransforms：`bindX * scale.x / 16`，模型变大时 bind 距离随之放大）。
     */
    fun bindChainMatrix(nodePath: List<BedrockPart>, scale: Vector3f): Matrix4f {
        val chain = Matrix4f()
        for (part in nodePath) {
            if (part.getInitRotX() != 0f) {
                chain.rotate(part.getInitRotX(), 1f, 0f, 0f)
            }
            if (part.getInitRotY() != 0f) {
                chain.rotate(part.getInitRotY(), 0f, 1f, 0f)
            }
            if (part.getInitRotZ() != 0f) {
                chain.rotate(part.getInitRotZ(), 0f, 0f, 1f)
            }
            chain.translate(part.x * scale.x() / 16f, part.y * scale.y() / 16f, part.z * scale.z() / 16f)
        }
        return chain
    }

    /**
     * 上游参照公式（golden 基准）：T(1.5)·chain_s·S·T(-1.5)。
     * 用于测试与量化本侧渲染链与上游规则的偏差。
     */
    fun upstreamReferenceMatrix(nodePath: List<BedrockPart>, scale: Vector3f): Matrix4f {
        return Matrix4f()
            .translate(0f, 1.5f, 0f)
            .mul(bindChainMatrix(nodePath, scale))
            .mul(Matrix4f().scale(scale))
            .mul(Matrix4f().translate(0f, -1.5f, 0f))
    }

    /**
     * 渲染期 M_full（root→anchor 运行时链，leaf 展开态）：与 [BedrockPart.translateAndRotateAndScale]
     * 同序构造（offset → bind 平移 → Rz·Ry·Rx → 动画四元数 → 缩放）。
     */
    fun runtimeChainMatrix(nodePath: List<BedrockPart>): Matrix4f {
        val matrix = Matrix4f()
        for (part in nodePath) {
            matrix.translate(part.offsetX, part.offsetY, part.offsetZ)
            matrix.translate(part.x / 16f, part.y / 16f, part.z / 16f)
            if (part.zRot != 0f) {
                matrix.rotate(part.zRot, 0f, 0f, 1f)
            }
            if (part.yRot != 0f) {
                matrix.rotate(part.yRot, 0f, 1f, 0f)
            }
            if (part.xRot != 0f) {
                matrix.rotate(part.xRot, 1f, 0f, 0f)
            }
            val quaternion = part.additionalQuaternion
            if (quaternion.x != 0f || quaternion.y != 0f || quaternion.z != 0f || quaternion.w != 1f) {
                matrix.mul(Matrix4f().rotation(Quaternionf(quaternion)))
            }
            matrix.scale(part.xScale, part.yScale, part.zScale)
        }
        return matrix
    }
}
