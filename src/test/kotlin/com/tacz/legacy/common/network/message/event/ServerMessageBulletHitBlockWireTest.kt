package com.tacz.legacy.common.network.message.event

import io.netty.buffer.Unpooled
import net.minecraft.util.EnumFacing
import net.minecraft.util.ResourceLocation
import net.minecraft.util.math.BlockPos
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * 审计 §20：S4.5 给既有消息追加字段后的线格式兼容护栏。
 * 旧格式（pre-S4 服务端，33 字节基础体）必须可解码（注册纪律 rule 3），
 * 否则新客户端连旧服会在首发射弹击中方块时越界断连。
 */
class ServerMessageBulletHitBlockWireTest {

    private fun writeBase(buf: io.netty.buffer.ByteBuf) {
        buf.writeLong(BlockPos(1, 2, 3).toLong())
        buf.writeByte(EnumFacing.UP.index)
        buf.writeDouble(1.5)
        buf.writeDouble(2.5)
        buf.writeDouble(3.5)
    }

    @Test
    fun `old 33-byte format decodes and re-encodes with absent flags`() {
        val old = Unpooled.buffer()
        try {
            writeBase(old)
            assertEquals(33, old.readableBytes())
            val msg = ServerMessageBulletHitBlock()
            msg.fromBytes(old)
            assertEquals(0, old.readableBytes())
            val re = Unpooled.buffer()
            try {
                msg.toBytes(re)
                // 基础 33 + 三个 absent 标志位；null id 不得写字符串
                assertEquals(36, re.readableBytes())
                val bytes = ByteArray(re.readableBytes())
                re.readBytes(bytes)
                assertEquals(0.toByte(), bytes[33])
                assertEquals(0.toByte(), bytes[34])
                assertEquals(0.toByte(), bytes[35])
            } finally {
                re.release()
            }
        } finally {
            old.release()
        }
    }

    @Test
    fun `new format round trips byte identical`() {
        val msg = ServerMessageBulletHitBlock(
            BlockPos(10, 20, 30), EnumFacing.NORTH, 0.25, 0.5, 0.75,
            ResourceLocation("tacz:9x19"), ResourceLocation("tacz:ammo_display_9x19"), true,
        )
        val first = Unpooled.buffer()
        try {
            msg.toBytes(first)
            val a = ByteArray(first.readableBytes())
            first.readBytes(a)
            val decoded = ServerMessageBulletHitBlock()
            decoded.fromBytes(Unpooled.wrappedBuffer(a))
            val second = Unpooled.buffer()
            try {
                decoded.toBytes(second)
                val b = ByteArray(second.readableBytes())
                second.readBytes(b)
                assertArrayEquals(a, b)
            } finally {
                second.release()
            }
        } finally {
            first.release()
        }
    }

    @Test
    fun `truncated base body is rejected`() {
        val buf = Unpooled.buffer()
        try {
            buf.writeLong(0L)
            buf.writeByte(0)
            try {
                ServerMessageBulletHitBlock().fromBytes(buf)
                fail("expected rejection of truncated body")
            } catch (expected: IllegalArgumentException) {
                // ok
            }
        } finally {
            buf.release()
        }
    }
}