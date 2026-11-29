package com.tacz.legacy.client.particle
import org.junit.Assert.*
import org.junit.Test
class RenewSmokeParameterTest {
 @Test fun velocityZeroSentinelAppliesAfterAttachmentMultiplication() {
  assertEquals(6.0, RenewMuzzleSemantics.smokeSpeed(0f, 2f), 0.0)
  assertEquals(6.0, RenewMuzzleSemantics.smokeSpeed(2f, 0f), 0.0)
  assertEquals(36.0, RenewMuzzleSemantics.smokeSpeed(2f, 3f), 0.0)
 }
 @Test fun countZeroSentinelIsAppliedAfterJavaDefaults() {
  assertEquals(15f, RenewMuzzleSemantics.smokeCount(0f, 1f), 0f)
  assertEquals(30f, RenewMuzzleSemantics.smokeCount(0f, 2f), 0f)
  assertEquals(15f, RenewMuzzleSemantics.smokeCount(20f, 0f), 0f)
  assertEquals(40f, RenewMuzzleSemantics.smokeCount(20f, 2f), 0f)
 }
 @Test fun zeroGunScaleSuppressesSmokeWithoutChangingItsIndependentSize() {
  assertFalse(RenewMuzzleSemantics.smokeEnabled(0f, 1f))
  assertFalse(RenewMuzzleSemantics.smokeEnabled(1f, 0f))
  assertTrue(RenewMuzzleSemantics.smokeEnabled(.3f, 1f))
 }
}