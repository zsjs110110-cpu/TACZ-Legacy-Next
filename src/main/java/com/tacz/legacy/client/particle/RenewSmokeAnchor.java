package com.tacz.legacy.client.particle;
import java.nio.FloatBuffer;
import java.util.WeakHashMap;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
/** Capture before RenderLivingBase applies entity/body/hand transforms. */
@Mod.EventBusSubscriber(modid="tacz", value=Side.CLIENT)
public final class RenewSmokeAnchor {
 private static final WeakHashMap<EntityLivingBase,Frame> FRAMES=new WeakHashMap<>();
 private static final FloatBuffer BUFFER=BufferUtils.createFloatBuffer(16);
 private static class Frame {final Matrix4f base;final Vec3d origin;final RenderLivingEvent.Pre<?> event;
  Frame(Matrix4f b,Vec3d o,RenderLivingEvent.Pre<?> e){base=b;origin=o;event=e;}}
 @SubscribeEvent public static void renderTick(TickEvent.RenderTickEvent e){FRAMES.clear();}
 @SubscribeEvent(priority=EventPriority.LOWEST, receiveCanceled=true) public static void pre(RenderLivingEvent.Pre<?> e){
  FRAMES.remove(e.getEntity());
  if(e.isCanceled()||com.tacz.legacy.client.render.ShadowPassGuard.isShadowPass())return;
  EntityLivingBase p=e.getEntity();
  if(!LegacyMuzzleParticles.hasPendingSmoke(p))return;
  float t=e.getPartialRenderTick();
  Vec3d origin=new Vec3d(p.lastTickPosX+(p.posX-p.lastTickPosX)*t-e.getX(),
   p.lastTickPosY+(p.posY-p.lastTickPosY)*t-e.getY(),p.lastTickPosZ+(p.posZ-p.lastTickPosZ)*t-e.getZ());
  FRAMES.put(p,new Frame(matrix(),origin,e));
 }
 @SubscribeEvent public static void post(RenderLivingEvent.Post<?> e){FRAMES.remove(e.getEntity());}
 private static Matrix4f matrix(){BUFFER.clear();GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX,BUFFER);return new Matrix4f().set(BUFFER);}
 /** Absolute world muzzle transform. Retain bone rotation/scale for smoke shape and velocity. */
 public static Matrix4f worldMatrix(Matrix4f base,Matrix4f muzzle,double ox,double oy,double oz){
  if(!finite(base)||!finite(muzzle)||!Double.isFinite(ox)||!Double.isFinite(oy)||!Double.isFinite(oz))return null;
  float determinant=base.determinant();
  if(!Float.isFinite(determinant)||Math.abs(determinant)<1e-9f)return null;
  Matrix4f relative=new Matrix4f(base).invert().mul(muzzle);
  Matrix4f world=new Matrix4f().translation((float)ox,(float)oy,(float)oz).mul(relative);
  return finite(world)?world:null;
 }
 private static boolean finite(Matrix4f matrix){
  if(matrix==null)return false;
  for(int col=0;col<4;col++)for(int row=0;row<4;row++)if(!Float.isFinite(matrix.get(col,row)))return false;
  return true;
 }
 /** Compatibility point helper; production passes the complete transform instead. */
 public static Vector3f relative(Matrix4f base,Matrix4f muzzle){
  Matrix4f transform=worldMatrix(base,muzzle,0,0,0);
  return transform==null?null:transform.getTranslation(new Vector3f());
 }
 public static void consume(EntityLivingBase entity,ItemStack stack){
  if(entity==null||com.tacz.legacy.client.render.ShadowPassGuard.isShadowPass()||!LegacyMuzzleParticles.hasPendingSmoke(entity))return;
  Frame f=FRAMES.remove(entity);if(f==null||f.event.isCanceled())return;
  Matrix4f world=worldMatrix(f.base,matrix(),f.origin.x,f.origin.y,f.origin.z);if(world==null)return;
  LegacyMuzzleParticles.consumeSmoke(entity,stack,true,world,1.0f);
 }
}
