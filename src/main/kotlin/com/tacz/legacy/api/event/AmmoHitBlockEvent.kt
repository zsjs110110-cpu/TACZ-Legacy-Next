package com.tacz.legacy.api.event

import net.minecraft.block.state.IBlockState
import net.minecraft.entity.projectile.EntityThrowable
import net.minecraft.util.math.RayTraceResult
import net.minecraft.util.ResourceLocation
import net.minecraft.world.World
import net.minecraftforge.fml.common.eventhandler.Cancelable
import net.minecraftforge.fml.common.eventhandler.Event

/** Server-side bullet impact, before the block response and hit effects. */
@Cancelable
public class AmmoHitBlockEvent @JvmOverloads constructor(
    public val level: World,
    public val hitResult: RayTraceResult,
    public val state: IBlockState,
    public val ammo: EntityThrowable,
    public val gunId: ResourceLocation? = null,
    public val ammoId: ResourceLocation? = null,
    public val gunDisplayId: ResourceLocation? = null,
) : Event()
