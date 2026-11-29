package com.tacz.legacy.client.particle
import org.junit.Assert.*
import org.junit.Test
import org.joml.Matrix4f
class RenewSmokeMathTest {
 @Test fun stripClampsAndTintFades() {
  assertEquals(0,RenewSmokeMath.frame(0.0));assertEquals(5,RenewSmokeMath.frame(1.0))
  assertEquals(0f,RenewSmokeMath.tint(.9)[1],0f)
  assertEquals(128f/255,RenewSmokeMath.tint(0.0)[1],.00001f)
 }
 @Test fun reusedTintMatchesOriginalGradientAtEveryMilliprogressAndBounds() {
  val out=FloatArray(2)
  val stops=doubleArrayOf(0.0,.3,.6,.9,1.0)
  val alpha=intArrayOf(128,117,96,0,0);val color=intArrayOf(140,128,64,0,0)
  for (n in -100..1100) {
   val p=n/1000.0;val clamped=p.coerceIn(0.0,1.0)
   var i=0;while(i<3&&clamped>stops[i+1])i++
   val f=(clamped-stops[i])/(stops[i+1]-stops[i])
   val expectedColor=((color[i]+(color[i+1]-color[i])*f)/255).toFloat()
   val expectedAlpha=((alpha[i]+(alpha[i+1]-alpha[i])*f)/255).toFloat()
   RenewSmokeMath.tintInto(p,out)
   assertEquals(expectedColor,out[0],0f);assertEquals(expectedAlpha,out[1],0f)
  }
 }
 @Test fun dragUsesSecondsAndIsPartitionIndependent() {
  assertEquals(0.0,RenewSmokeMath.travel(0.0),0.0)
  val a=.08;val b=.12
  assertEquals(RenewSmokeMath.travel(a+b),RenewSmokeMath.travel(a)+Math.exp(-1.5*a)*RenewSmokeMath.travel(b),1e-12)
  assertTrue(RenewSmokeMath.travel(.2)<.2)
 }
 @Test fun pauseAndClockRegressionDoNotAgeOrResurrect() {
  val a=RenewSmokeMath.Age();assertEquals(0.0,a.sample(0.0,false),0.0)
  assertEquals(.1,a.sample(100.0,false),1e-8)
  assertEquals(.1,a.sample(10000.0,true),1e-8)
  assertEquals(.1,a.sample(150.0,false),1e-8)
  assertEquals(.15,a.sample(200.0,false),1e-8)
  assertEquals(.15,a.sample(0.0,false),1e-8)
 }
 @Test fun baseInversePreservesWorldTranslationWithRotatedScaledGun() {
  val base=Matrix4f().rotateY(.7f).translate(3f,4f,5f)
  val muzzle=Matrix4f(base).translate(2f,3f,-4f).rotateX(.8f).scale(2f,3f,4f)
  val p=RenewSmokeAnchor.relative(base,muzzle)!!
  assertEquals(2f,p.x,.0001f);assertEquals(3f,p.y,.0001f);assertEquals(-4f,p.z,.0001f)
  assertNull(RenewSmokeAnchor.relative(Matrix4f().scale(0f),muzzle))
 }
 @Test fun fovScaleUsesHalfAngleTangentRatherThanDegreesRatio() {
  assertEquals(1f,RenewSmokeMath.fovScale(70f,70f),0f)
  assertEquals((Math.tan(Math.toRadians(30.0))/Math.tan(Math.toRadians(45.0))).toFloat(),RenewSmokeMath.fovScale(60f,90f),1e-6f)
  assertEquals(1f,RenewSmokeMath.fovScale(60f,90f)*RenewSmokeMath.fovScale(90f,60f),1e-6f)
 }
 @Test fun liveFovCompensationDoesNotMultiplyBirthScaleTwice() {
  val birth=.5f;val current=.25f;val locator=2f
  val born=RenewSmokeMath.size(.4,locator*birth,1f)
  assertEquals(born,born*RenewSmokeMath.fovCompensation(birth,birth),0f)
  assertEquals(RenewSmokeMath.size(.4,locator*current,1f),born*RenewSmokeMath.fovCompensation(birth,current),1e-6f)
  assertEquals(2f,RenewSmokeMath.fovCompensation(birth,1f),0f)
 }
 @Test fun thirdPersonAndInvalidFovRemainUncompensated() {
  assertEquals(1f,RenewSmokeMath.fovCompensation(0f,.2f),0f)
  for(v in listOf(Float.NaN,Float.POSITIVE_INFINITY,-1f,0f)) {
   assertEquals(1f,RenewSmokeMath.fovCompensation(v,.5f),0f)
   assertEquals(1f,RenewSmokeMath.fovCompensation(.5f,v),0f)
  }
  for(v in listOf<Float?>(null,Float.NaN,Float.POSITIVE_INFINITY,-1f,0f,180f,200f)) {
   assertEquals(1f,RenewSmokeMath.fovScale(v,70f),0f)
   assertEquals(1f,RenewSmokeMath.fovScale(70f,v),0f)
  }
  assertEquals(1f,RenewSmokeMath.fovCompensation(Float.MIN_VALUE,Float.MAX_VALUE),0f)
 }
}
