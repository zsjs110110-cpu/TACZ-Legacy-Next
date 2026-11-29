package com.tacz.legacy.client.particle;
import com.tacz.legacy.common.foundation.LegacyGunClock;
import com.tacz.legacy.client.resource.TACZClientAssetManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.lwjgl.opengl.*;
/** Detached, independently textured built-in smoke. Does not implement arbitrary Molang. */
public final class RenewSmokeParticle extends Particle {
 public static final ResourceLocation DEFINITION=new ResourceLocation("tacz","muzzle_flash_smoke");
 public static final ResourceLocation TEXTURE=new ResourceLocation("tacz","textures/particle/smoke_strip.png");
 public static ResourceLocation textureFor(ResourceLocation id){return DEFINITION.equals(id)?TEXTURE:null;}
 private final double x0,y0,z0,vx,vy,vz,life,spin,spinRate;
 private final float scale,randomSize,birthFovScale;
 private final long epoch=LegacyGunClock.currentEpoch();
 private final float[] tint=new float[2];
 private final RenewSmokeMath.TickAge clock=new RenewSmokeMath.TickAge();
 public RenewSmokeParticle(World world,double x,double y,double z,double vx,double vy,double vz,float scale) {
  this(world,x,y,z,vx,vy,vz,scale,0f);
 }
 /** scale already includes the locator and birth FOV factors; zero disables FP compensation. */
 public RenewSmokeParticle(World world,double x,double y,double z,double vx,double vy,double vz,float scale,float birthFovScale) {
  super(world,x,y,z); x0=x;y0=y;z0=z;this.vx=vx;this.vy=vy;this.vz=vz;this.scale=scale;this.birthFovScale=birthFovScale;
  life=.12+rand.nextDouble()*.13;spin=rand.nextDouble()*360-180;spinRate=rand.nextDouble()*120-60;
  randomSize=.8f+rand.nextFloat()*.4f;
 }
 @Override public int getFXLayer(){return 3;}
 @Override public void onUpdate(){
  Minecraft mc=Minecraft.getMinecraft();
  if(epoch!=LegacyGunClock.currentEpoch()||mc.world!=world){setExpired();return;}
  if(mc.isGamePaused())return;
  // Pending-queue time and render calls do not age SBM world particles.
  if(clock.tick(false)>=life||++particleAge>8)setExpired();
 }
 @Override public void renderParticle(BufferBuilder ignored,Entity camera,float partial,float rx,float rz,float ryz,float rxy,float rxz){
  Minecraft mc=Minecraft.getMinecraft();
  if(epoch!=LegacyGunClock.currentEpoch()||mc.world!=world){
   setExpired();return;
  }
  if(com.tacz.legacy.client.render.ShadowPassGuard.isShadowPass())return;
  double age=clock.seconds();
  if(age>=life){setExpired();return;}
  ResourceLocation texture=TACZClientAssetManager.INSTANCE.getTextureLocation(TEXTURE);if(texture==null)return;
  try (com.tacz.legacy.client.render.RenewParticleShaderScope shader =
       com.tacz.legacy.client.render.RenewParticleShaderScope.begin()) {
   if(!shader.canDraw())return;
  double travel=clock.interpolatedTravel(partial);posX=x0+vx*travel;posY=y0+vy*travel;posZ=z0+vz*travel;
  double x=posX-interpPosX,y=posY-interpPosY,z=posZ-interpPosZ;
  double progress=clock.appearanceSeconds()/life;float half=RenewSmokeMath.size(progress,scale,randomSize);
  // SBM changes billboard size after FOV changes, not the detached trajectory.
  if(birthFovScale>0f)half*=RenewSmokeMath.fovCompensation(birthFovScale,RenewSmokeFov.currentScale());RenewSmokeMath.tintInto(progress,tint);
  int tile=RenewSmokeMath.frame(progress),active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
  GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);int binding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
  float lx=OpenGlHelper.lastBrightnessX,ly=OpenGlHelper.lastBrightnessY;GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
  try {
   mc.getTextureManager().bindTexture(texture);GL11.glEnable(GL11.GL_TEXTURE_2D);GL11.glEnable(GL11.GL_BLEND);
   GL11.glEnable(GL11.GL_DEPTH_TEST);GL11.glDepthMask(false);GL11.glDisable(GL11.GL_LIGHTING);GL11.glDisable(GL11.GL_ALPHA_TEST);GL11.glDisable(GL11.GL_CULL_FACE);
   GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE);GL11.glColor4f(tint[0],tint[0],tint[0],tint[1]);
   BlockPos bp=new BlockPos(posX,posY,posZ);int light=world.isBlockLoaded(bp)?world.getCombinedLight(bp,0):0;
   OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,light&65535,(light>>16)&65535);
   double a=Math.toRadians(spin+spinRate*clock.interpolatedSeconds(partial)),c=Math.cos(a),s=Math.sin(a);
   GL11.glBegin(GL11.GL_QUADS);
   try { for(int i=0;i<4;i++) {
    double u=(i==0||i==1)?-half:half,v=(i==0||i==3)?-half:half;
    double h=u*c-v*s,k=u*s+v*c;
    GL11.glTexCoord2d((tile+((i==0||i==1)?0:1))/6.,(i==0||i==3)?1:0);
    GL11.glVertex3d(x+rx*h+rxy*k,y+rz*k,z+ryz*h+rxz*k);
   }}finally{GL11.glEnd();}
  }finally{
   try{OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,lx,ly);}
   finally{GlStateManager.bindTexture(binding);GL11.glPopAttrib();GlStateManager.setActiveTexture(active);}
  }
  }
 }
}
