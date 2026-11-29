package com.tacz.legacy.client.model.listener.constraint

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI

/**
 * S3.3（对齐上游 ConstraintRotateListener/ConstraintTranslateListener）：
 * 约束值先取绝对值——旋转 `-0.5rad → 28.6479°`（旧实现 toDegreePositive 算成 331.35°），
 * 平移 `values * 16` 后取绝对值。
 */
class ConstraintListenersAbsTest {

    @Test
    fun `rotate listener takes absolute degrees of negative euler angles`() {
        val constraint = ConstraintObject()
        val listener = ConstraintRotateListener(constraint)

        listener.update(floatArrayOf(-0.5f, 0.25f, -PI.toFloat() / 2f), false)

        assertEquals(28.6479f, constraint.rotationConstraint.x(), 0.001f)
        assertEquals(Math.toDegrees(0.25).toFloat(), constraint.rotationConstraint.y(), 0.001f)
        assertEquals(90f, constraint.rotationConstraint.z(), 0.001f)
    }

    @Test
    fun `rotate listener positive angles unchanged`() {
        val constraint = ConstraintObject()
        val listener = ConstraintRotateListener(constraint)

        listener.update(floatArrayOf(0.5f, 0f, 0f), false)

        assertEquals(28.6479f, constraint.rotationConstraint.x(), 0.001f)
    }

    @Test
    fun `rotate blend keeps component wise maximum`() {
        val constraint = ConstraintObject()
        val listener = ConstraintRotateListener(constraint)

        listener.update(floatArrayOf(-0.2f, -0.5f, 0f), false)   // x=11.46°, y=28.65°, z=0
        listener.update(floatArrayOf(-0.5f, -0.2f, -0.3f), true) // x=28.65°, y=11.46°, z=17.19°

        assertEquals(28.6479f, constraint.rotationConstraint.x(), 0.001f)
        assertEquals(28.6479f, constraint.rotationConstraint.y(), 0.001f)
        assertEquals(Math.toDegrees(0.3).toFloat(), constraint.rotationConstraint.z(), 0.001f)
    }

    @Test
    fun `translate listener takes absolute pixel values times 16`() {
        val constraint = ConstraintObject()
        val listener = ConstraintTranslateListener(constraint)

        listener.update(floatArrayOf(-1f, 0.5f, -0.25f), false)

        assertEquals(16f, constraint.translationConstraint.x(), 0.0001f)
        assertEquals(8f, constraint.translationConstraint.y(), 0.0001f)
        assertEquals(4f, constraint.translationConstraint.z(), 0.0001f)
    }

    @Test
    fun `translate blend keeps component wise maximum`() {
        val constraint = ConstraintObject()
        val listener = ConstraintTranslateListener(constraint)

        listener.update(floatArrayOf(-1f, 0f, 0f), false)
        listener.update(floatArrayOf(-0.25f, -0.5f, -1f), true)

        assertEquals(16f, constraint.translationConstraint.x(), 0.0001f)
        assertEquals(8f, constraint.translationConstraint.y(), 0.0001f)
        assertEquals(16f, constraint.translationConstraint.z(), 0.0001f)
    }
}
