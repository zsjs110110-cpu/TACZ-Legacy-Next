package com.tacz.legacy.client.particle;
/** Built-in smoke JSON subset. Seconds and world blocks, not ticks or model pixels. */
public final class RenewSmokeMath {
 private RenewSmokeMath() {}
 /** Lateral hand-to-world projection ratio; invalid or missing FOV uses identity. */
 public static float fovScale(Float worldFov,Float itemFov) {
  if(worldFov==null||itemFov==null||!Float.isFinite(worldFov)||!Float.isFinite(itemFov)
    ||worldFov<=0f||worldFov>=180f||itemFov<=0f||itemFov>=180f)return 1f;
  double ratio=Math.tan(Math.toRadians(worldFov)*.5)/Math.tan(Math.toRadians(itemFov)*.5);
  float result=(float)ratio;
  return Float.isFinite(result)&&result>0f?result:1f;
 }
 /** Birth scale is already baked into particle size. TP uses birth=0 and stays unchanged. */
 public static float fovCompensation(float birth,float current) {
  if(!Float.isFinite(birth)||birth<=0f||!Float.isFinite(current)||current<=0f)return 1f;
  float ratio=current/birth;
  return Float.isFinite(ratio)&&ratio>0f?ratio:1f;
 }
 public static double travel(double seconds) { return -Math.expm1(-1.5*Math.max(0,seconds))/1.5; }
 /** Built-in SBM: damp velocity first, then integrate position at 20 Hz (no acceleration). */
 public static double tickTravel(long ticks) {
  return ticks<=0?0:.05*.925*(-Math.expm1(ticks*Math.log(.925)))/(1-.925);
 }
 public static int frame(double progress) {return Math.min(5,Math.max(0,(int)(progress*6)));}
 public static float size(double p,float scale,float randomScale) {return (float)(.1+.22*Math.max(0,Math.min(1,p)))*scale*randomScale;}
 private static final double[] TINT_STOPS={0,.3,.6,.9,1};
 private static final int[] TINT_ALPHA={128,117,96,0,0}, TINT_COLOR={140,128,64,0,0};
 /** Compatibility convenience; render callers reuse an output pair instead. */
 public static float[] tint(double p) {float[] out=new float[2];tintInto(p,out);return out;}
 public static void tintInto(double p,float[] out) {
  double[] at=TINT_STOPS;int[] a=TINT_ALPHA,c=TINT_COLOR;
  p=Math.max(0,Math.min(1,p)); int i=0;while(i<3&&p>at[i+1])i++;
  double f=(p-at[i])/(at[i+1]-at[i]);
  out[0]=(float)((c[i]+(c[i+1]-c[i])*f)/255);
  out[1]=(float)((a[i]+(a[i+1]-a[i])*f)/255);
 }
 /** SBM world lifetime advances only when the particle manager actually ticks it. */
 public static final class TickAge {
  private long ticks;
  public double seconds(){return ticks*.05;}
  /** Components evaluate the pre-tick age before ParticleInstance advances lifetime. */
  public double appearanceSeconds(){return Math.max(0L,ticks-1)*.05;}
  public double tick(boolean paused){if(!paused)ticks++;return seconds();}
  private static double partial(float partial){return Float.isFinite(partial)?Math.max(0,Math.min(1,partial)):0;}
  /** Interpolate position endpoints, not the nonlinear trajectory at an interpolated age. */
  public double interpolatedTravel(float partial){
   double old=tickTravel(Math.max(0L,ticks-1)),current=tickTravel(ticks);
   return old+(current-old)*partial(partial);
  }
  public double interpolatedSeconds(float partial){
   double old=appearanceSeconds();return old+(seconds()-old)*partial(partial);
  }
 }
 public static final class Age {
  private boolean bound,paused;private double last,age;
  public double sample(double now,boolean pause) {
   if(!Double.isFinite(now))return age;
   if(pause){paused=true;return age;}
   if(!bound||paused){last=now;bound=true;}
   else if(now>last){age+=(now-last)/1000;last=now;}
   paused=false;return age;
  }
 }
}
