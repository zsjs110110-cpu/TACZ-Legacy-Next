package com.tacz.legacy.client.renderer.item

import com.tacz.legacy.client.model.bedrock.BedrockPart
import org.joml.Matrix4f
import org.joml.Vector3f
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * A04 golden：定位节点变换四象限数值验证。
 *
 * 验证目标：本侧渲染链 P·Q·M_full·v == 上游参照 T(1.5)·chain·S·T(-1.5)·v
 * （Q = T(1.5)·S·T(-1.5)，v = anchor 局部顶点）。
 * 四象限：
 * - Q1 单位缩放 + 无旋转（bind 平移非零）
 * - Q2 均匀缩放
 * - Q3 旋转 + 非均匀缩放（bind 状态）
 * - Q4 嵌套父骨骼（3 层链）+ 动画增量（运行时 xRot≠bind、offset/四元数非零）
 */
class LegacyPositioningMathGoldenTest {

    private fun part(
        x: Float, y: Float, z: Float,
        initRotX: Float = 0f, initRotY: Float = 0f, initRotZ: Float = 0f,
    ): BedrockPart {
        val p = BedrockPart("test")
        p.setPos(x, y, z)
        p.setInitRotationAngle(initRotX, initRotY, initRotZ)
        p.xRot = initRotX
        p.yRot = initRotY
        p.zRot = initRotZ
        return p
    }

    /** 渲染链合成：P·Q·M_full（v 前乘）。 */
    private fun renderPipeline(nodePath: List<BedrockPart>, scale: Vector3f): Matrix4f {
        val positioning = LegacyPositioningMath.buildPositioningMatrix(nodePath, scale)
        // Q = T(1.5)·S·T(-1.5)
        val q = Matrix4f()
            .translate(0f, 1.5f, 0f)
            .mul(Matrix4f().scale(scale))
            .mul(Matrix4f().translate(0f, -1.5f, 0f))
        val mFull = LegacyPositioningMath.runtimeChainMatrix(nodePath)
        return Matrix4f(positioning).mul(q).mul(mFull)
    }

    private fun assertMatrixNear(expected: Matrix4f, actual: Matrix4f, tolerance: Float = 1e-4f) {
        for (row in 0..3) {
            for (col in 0..3) {
                assertEquals("matrix[$row][$col]", expected.get(row, col), actual.get(row, col), tolerance)
            }
        }
    }

    @Test
    fun `held item grip maps to the hand with nested bones and display scale`() {
        val parent = part(0f, 24f, -8f, initRotY = 0.3f)
        val grip = part(0f, -6.875f, 5.35f, initRotZ = 0.2f)
        grip.offsetY = 0.1f
        grip.xScale = 1.4f
        val path = listOf(parent, grip)
        val scale = Vector3f(0.6f, 0.8f, 1f)
        val held = LegacyPositioningMath.buildHeldItemMatrix(path, scale)
        assertNotNull(held)
        assertMatrixNear(Matrix4f().scaling(scale), held!!.mul(LegacyPositioningMath.runtimeChainMatrix(path)))
    }

    // ---------- Q1：单位缩放 + 无旋转 ----------

    @Test
    fun `quadrant1 unit scale identity rotation`() {
        // ak47 thirdperson_hand 实测 bind 值：pivot=[0, 6.825, 5.425]
        val node = part(0f, 6.825f, 5.425f)
        val scale = Vector3f(1f, 1f, 1f)
        assertMatrixNear(LegacyPositioningMath.upstreamReferenceMatrix(listOf(node), scale), renderPipeline(listOf(node), scale))
    }

    // ---------- Q2：均匀缩放 ----------

    @Test
    fun `quadrant2 uniform scale`() {
        val node = part(0f, 6.825f, 5.425f)
        val scale = Vector3f(2f, 2f, 2f)
        assertMatrixNear(LegacyPositioningMath.upstreamReferenceMatrix(listOf(node), scale), renderPipeline(listOf(node), scale))
    }

    // ---------- Q3：旋转 + 非均匀缩放 ----------

    @Test
    fun `quadrant3 rotation with nonuniform scale`() {
        // ak47 fixed 实测 bind 值：pivot=[1.35, 7.05625, 5.10625], rotation=[0, 90, 0]
        val node = part(1.35f, 7.05625f, 5.10625f, initRotY = Math.toRadians(90.0).toFloat())
        val scale = Vector3f(1.2f, 0.8f, 1.5f)
        assertMatrixNear(LegacyPositioningMath.upstreamReferenceMatrix(listOf(node), scale), renderPipeline(listOf(node), scale))
    }

    @Test
    fun `quadrant3 compound rotation and steep nonuniform scale`() {
        val node = part(2.5f, 12f, 14.75f, initRotX = Math.toRadians(30.0).toFloat(), initRotY = Math.toRadians(45.0).toFloat(), initRotZ = Math.toRadians(15.0).toFloat())
        val scale = Vector3f(0.5f, 2f, 1.7f)
        assertMatrixNear(LegacyPositioningMath.upstreamReferenceMatrix(listOf(node), scale), renderPipeline(listOf(node), scale))
    }

    // ---------- Q4：嵌套父骨骼 + 动画增量 ----------

    @Test
    fun `quadrant4 nested bones with animation delta`() {
        val root = part(0f, 0f, 0f)
        val mid = part(1.35f, 7.05625f, 5.10625f, initRotY = Math.toRadians(90.0).toFloat())
        val anchor = part(0f, 6.825f, 5.425f, initRotZ = Math.toRadians(20.0).toFloat())
        val path = listOf(root, mid, anchor)
        val scale = Vector3f(1.1f, 0.9f, 1.3f)
        // 动画增量：运行时旋转偏离 bind + 动画 offset + 动画四元数
        anchor.xRot = Math.toRadians(10.0).toFloat()
        anchor.offsetX = 0.05f
        anchor.additionalQuaternion = org.joml.Quaternionf().rotationY(Math.toRadians(5.0).toFloat())
        // 上游外部视角无动画：参照矩阵不受运行时 xRot/offset/quaternion 影响
        assertMatrixNear(LegacyPositioningMath.upstreamReferenceMatrix(path, scale), renderPipeline(path, scale))
    }

    @Test
    fun `quadrant4 deep chain uniform`() {
        val a = part(2f, 3f, 4f, initRotX = Math.toRadians(10.0).toFloat())
        val b = part(1f, -2f, 0.5f, initRotZ = Math.toRadians(-25.0).toFloat())
        val c = part(-0.5f, 1.5f, 2f, initRotY = Math.toRadians(60.0).toFloat())
        val d = part(3f, 0f, -1f)
        val path = listOf(a, b, c, d)
        val scale = Vector3f(0.75f, 1.25f, 1f)
        assertMatrixNear(LegacyPositioningMath.upstreamReferenceMatrix(path, scale), renderPipeline(path, scale))
    }

    // ---------- 旧实现的已知差异（回归护栏） ----------

    @Test
    fun `old formula dropped bind translation new formula preserves it`() {
        // ak47 thirdperson_hand bind 平移 = (0, 6.825/16, 5.425/16) 格。
        // 旧公式 S·I·S⁻¹ 消掉 bind 链，anchor 恒渲染在 (0,1.5,0)；
        // 新公式 anchor 原点渲染位置 = T(1.5)·chain·S·T(-1.5)·0 —— bind 状态、单位缩放下
        // v=0 经 T(-1.5)→S→chain→T(1.5)，T(-1.5) 与 T(1.5) 相消，原点=chain 平移=bind 位置。
        val node = part(0f, 6.825f, 5.425f)
        val scale = Vector3f(1f, 1f, 1f)
        val upstream = LegacyPositioningMath.upstreamReferenceMatrix(listOf(node), scale)
        val anchorOrigin = Matrix4f(upstream).transformPosition(org.joml.Vector3f(0f, 0f, 0f))
        assertEquals(0f, anchorOrigin.x, 1e-5f)
        assertEquals(6.825f / 16f, anchorOrigin.y, 1e-4f)
        assertEquals(5.425f / 16f, anchorOrigin.z, 1e-4f)
    }

    @Test
    fun `uniform scale scales anchor bind position`() {
        // 均匀缩放 2×（上游 chain 平移带 s 分量）：anchor 原点 = (bind·s/16) + (0,1.5,0) - (0,1.5·s,0)
        // x/z 分量 = bind×2/16；y = bindy×2/16 - 1.5
        val node = part(0f, 6.825f, 5.425f)
        val upstream = LegacyPositioningMath.upstreamReferenceMatrix(listOf(node), Vector3f(2f, 2f, 2f))
        val anchorOrigin = Matrix4f(upstream).transformPosition(org.joml.Vector3f(0f, 0f, 0f))
        assertEquals(0f, anchorOrigin.x, 1e-5f)
        assertEquals(6.825f / 16f * 2f - 1.5f, anchorOrigin.y, 1e-4f)
        assertEquals(5.425f / 16f * 2f, anchorOrigin.z, 1e-4f)
    }
}
