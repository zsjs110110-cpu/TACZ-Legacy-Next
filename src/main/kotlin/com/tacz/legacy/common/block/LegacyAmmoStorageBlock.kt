@file:Suppress("DEPRECATION")

package com.tacz.legacy.common.block

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.api.DefaultAssets
import com.tacz.legacy.api.item.IAmmoBox
import com.tacz.legacy.common.block.entity.AmmoStorageTileEntity
import com.tacz.legacy.common.gui.LegacyGuiIds
import com.tacz.legacy.common.inventory.LegacyAmmoStorageInteractionHelper
import com.tacz.legacy.common.item.LegacyItems
import net.minecraft.block.properties.PropertyDirection
import net.minecraft.block.state.BlockStateContainer
import net.minecraft.block.state.IBlockState
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.tileentity.TileEntity
import net.minecraft.util.EnumFacing
import net.minecraft.util.EnumHand
import net.minecraft.util.Mirror
import net.minecraft.util.NonNullList
import net.minecraft.util.Rotation
import net.minecraft.util.math.BlockPos
import net.minecraft.world.IBlockAccess
import net.minecraft.world.World

/**
 * S5.3：弹药库方块（上游 AmmoStorageBlock 的 1.12.2 等价）。
 *
 * 变体：铁 216 / 金 432 / 钻石 864 堆容量。
 * 内容随掉落物 NBT（BlockEntityTag）保留，放置时由 [LegacyItems] 的方块物品恢复。
 */
internal class LegacyAmmoStorageBlock(path: String, private val capacityStacks: Int) :
    LegacyBaseBlock(path, net.minecraft.block.material.Material.IRON, net.minecraft.block.SoundType.METAL) {

    init {
        defaultState = blockState.baseState.withProperty(FACING, EnumFacing.NORTH)
        // 上游 strength(2.0F)：硬度/抗爆同值。
        setResistance(2.0f)
    }

    override fun getPushReaction(state: IBlockState): net.minecraft.block.material.EnumPushReaction =
        net.minecraft.block.material.EnumPushReaction.DESTROY

    fun getCapacityStacks(): Int = capacityStacks

    override fun createBlockState(): BlockStateContainer = BlockStateContainer(this, FACING)

    override fun getStateFromMeta(meta: Int): IBlockState =
        defaultState.withProperty(FACING, EnumFacing.byHorizontalIndex(meta and 3))

    override fun getMetaFromState(state: IBlockState): Int = state.getValue(FACING).horizontalIndex

    override fun withRotation(state: IBlockState, rot: Rotation): IBlockState =
        state.withProperty(FACING, rot.rotate(state.getValue(FACING)))

    override fun withMirror(state: IBlockState, mirrorIn: Mirror): IBlockState =
        state.withProperty(FACING, mirrorIn.mirror(state.getValue(FACING)))

    override fun getStateForPlacement(
        world: World,
        pos: BlockPos,
        facing: EnumFacing,
        hitX: Float, hitY: Float, hitZ: Float,
        meta: Int,
        placer: EntityLivingBase,
        hand: EnumHand,
    ): IBlockState = defaultState.withProperty(FACING, placer.horizontalFacing.opposite)

    override fun createNewTileEntity(worldIn: World, meta: Int): TileEntity = AmmoStorageTileEntity()

    override fun onBlockActivated(
        worldIn: World,
        pos: BlockPos,
        state: IBlockState,
        playerIn: EntityPlayer,
        hand: EnumHand,
        facing: EnumFacing,
        hitX: Float, hitY: Float, hitZ: Float,
    ): Boolean {
        val tileEntity = worldIn.getTileEntity(pos)
        if (tileEntity !is AmmoStorageTileEntity) {
            return false
        }
        val held = playerIn.getHeldItem(hand)
        val boxItem = held.item
        if (boxItem is IAmmoBox) {
            if (worldIn.isRemote) {
                return true
            }
            return if (playerIn.isSneaking) {
                LegacyAmmoStorageInteractionHelper.unloadAmmoBox(tileEntity, held, boxItem, playerIn)
            } else {
                fillAmmoBox(tileEntity, held, boxItem, playerIn)
            }
        }
        if (worldIn.isRemote) {
            return true
        }
        playerIn.openGui(TACZLegacy, LegacyGuiIds.AMMO_STORAGE, worldIn, pos.x, pos.y, pos.z)
        return true
    }

    private fun fillAmmoBox(
        storage: AmmoStorageTileEntity,
        boxStack: ItemStack,
        ammoBox: IAmmoBox,
        player: EntityPlayer,
    ): Boolean {
        val ammoId = ammoBox.getAmmoId(boxStack)
        if (ammoId == DefaultAssets.EMPTY_AMMO_ID) {
            LegacyAmmoStorageInteractionHelper.actionbar(player, "message.tacz.ammo_storage.ammo_box_empty")
            return true
        }
        val current = ammoBox.getAmmoCount(boxStack)
        val levelMultiplier = ammoBox.getAmmoLevel(boxStack) + 1
        val sample = com.tacz.legacy.common.inventory.LegacyAmmoStorageHelper.createAmmoStack(ammoId, 1)
        val stackSize = com.tacz.legacy.common.inventory.LegacyAmmoStorageHelper.getStackSize(sample)
        val max = stackSize *
            com.tacz.legacy.common.config.LegacyConfigManager.server.ammoBoxStackSize * levelMultiplier
        val need = maxOf(0, max - current)
        if (need <= 0) {
            return true
        }
        val extracted = storage.extractAmmo(ammoId, need, simulate = false)
        if (extracted.isEmpty) {
            LegacyAmmoStorageInteractionHelper.actionbar(player, "message.tacz.ammo_storage.no_ammo_box_stock")
            return true
        }
        ammoBox.setAmmoCount(boxStack, current + extracted.count)
        LegacyAmmoStorageInteractionHelper.actionbar(
            player, "message.tacz.ammo_storage.picked", extracted.displayName, extracted.count,
        )
        player.world.playSound(
            null as EntityPlayer?, player.position,
            net.minecraft.init.SoundEvents.ITEM_ARMOR_EQUIP_IRON, net.minecraft.util.SoundCategory.PLAYERS,
            0.8f, 1.0f,
        )
        return true
    }

    /** 掉落物携带方块实体内容（BlockEntityTag），放置时由方块物品读回。 */
    override fun getDrops(
        drops: NonNullList<ItemStack>,
        world: IBlockAccess,
        pos: BlockPos,
        state: IBlockState,
        fortune: Int,
    ) {
        super.getDrops(drops, world, pos, state, fortune)
        val tileEntity = world.getTileEntity(pos)
        if (tileEntity is AmmoStorageTileEntity) {
            val tag = tileEntity.writeToNBT(NBTTagCompound())
            tag.removeTag("x")
            tag.removeTag("y")
            tag.removeTag("z")
            if (tag.isEmpty) {
                return
            }
            for (i in drops.indices) {
                val blockTag = NBTTagCompound()
                blockTag.setTag("BlockEntityTag", tag)
                drops[i].tagCompound = blockTag
            }
        }
    }

    override fun hasComparatorInputOverride(state: IBlockState): Boolean = true

    override fun getComparatorInputOverride(
        state: IBlockState,
        world: World,
        pos: BlockPos,
    ): Int {
        val tileEntity = world.getTileEntity(pos)
        return if (tileEntity is AmmoStorageTileEntity) {
            tileEntity.getComparatorSignal()
        } else {
            0
        }
    }

    companion object {
        internal val FACING: PropertyDirection = PropertyDirection.create("facing", EnumFacing.Plane.HORIZONTAL)

        const val IRON_CAPACITY_STACKS = 216
        const val GOLD_CAPACITY_STACKS = 432
        const val DIAMOND_CAPACITY_STACKS = 864
    }
}
