package com.tacz.legacy.api.util

import com.tacz.legacy.common.entity.shooter.TACZGunScriptAPI
import com.tacz.legacy.common.resource.LuaSafeCoerce
import net.minecraft.init.Bootstrap
import net.minecraft.init.Items
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaValue
import org.luaj.vm2.compiler.LuaC
import org.luaj.vm2.lib.PackageLib
import org.luaj.vm2.lib.StringLib
import org.luaj.vm2.lib.TableLib
import org.luaj.vm2.lib.jse.JseBaseLib

/**
 * API-04：LuaNbtAccessor / LuaEntityAccessor 契约测试。
 *
 * 覆盖：基本类型与子 compound 读写、缺 tag 安全创建、原始 NBT/实体不可从 Lua 直达、
 * Lua 桥上的同名 from 重载按 userdata 类型分派。实体侧动态行为需要真实 World/实体，
 * 单测无法构造，已在工单中记为 NOT RUN（见 API-04 状态说明）。
 */
class LuaAccessorTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun setup() {
            Bootstrap.register()
        }
    }

    private fun luaGlobals(accessor: LuaNbtAccessor): Globals {
        val g = Globals()
        g.load(JseBaseLib())
        g.load(PackageLib())
        g.load(TableLib())
        g.load(StringLib())
        LuaC.install(g)
        g.set("nbt", LuaSafeCoerce.coerce(accessor))
        return g
    }

    @Test
    fun `primitive put and get round trip`() {
        val tag = NBTTagCompound()
        val accessor = LuaNbtAccessor(tag)
        accessor.putInt("int", 7)
        accessor.putDouble("double", 1.5)
        accessor.putFloat("float", 2.5f)
        accessor.putLong("long", 9000000000L)
        accessor.putString("string", "value")
        accessor.putBoolean("bool", true)

        assertEquals(7, accessor.getInt("int"))
        assertEquals(1.5, accessor.getDouble("double"), 0.0)
        assertEquals(2.5f, accessor.getFloat("float"), 0.0f)
        assertEquals(9000000000L, accessor.getLong("long"))
        assertEquals("value", accessor.getString("string"))
        assertTrue(accessor.getBoolean(tag, "bool"))
    }

    @Test
    fun `contains checks key and value type`() {
        val accessor = LuaNbtAccessor(NBTTagCompound())
        accessor.putString("string", "value")
        assertTrue(accessor.contains("string"))
        assertTrue(accessor.contains("string", 8)) // NBTTagCompound.TAG_STRING
        assertFalse(accessor.contains("string", 3)) // TAG_INT
        assertFalse(accessor.contains("missing"))
    }

    @Test
    fun `nested compound round trip via putCompound`() {
        val root = NBTTagCompound()
        val accessor = LuaNbtAccessor(root)
        val child = accessor.newCompoundTag()
        child.putString("key", "value")
        accessor.putCompound("sub", child)

        val readBack = accessor.getCompound("sub")
        assertNotNull(readBack)
        assertEquals("value", readBack!!.getString("key"))
        assertEquals("value", root.getCompoundTag("sub").getString("key"))
    }

    @Test
    fun `getCompound returns null for missing key or wrong type`() {
        val accessor = LuaNbtAccessor(NBTTagCompound())
        assertNull(accessor.getCompound("missing"))
        accessor.putInt("int", 1)
        assertNull(accessor.getCompound("int"))
    }

    @Test
    fun `putCompound ignores null value`() {
        val root = NBTTagCompound()
        val accessor = LuaNbtAccessor(root)
        accessor.putCompound("sub", null)
        assertFalse(root.hasKey("sub"))
    }

    @Test
    fun `from stack creates and attaches compound when tag is absent`() {
        val stack = ItemStack(Items.STICK)
        assertNull(stack.tagCompound)
        val accessor = LuaNbtAccessor.from(stack)
        accessor.putInt("x", 3)
        assertNotNull(stack.tagCompound)
        assertEquals(3, stack.tagCompound!!.getInteger("x"))
    }

    @Test
    fun `lua script can read write and nest through the accessor`() {
        val tag = NBTTagCompound()
        val g = luaGlobals(LuaNbtAccessor(tag))

        g.load("nbt:putInt('a', 5)").call()
        assertEquals(5, tag.getInteger("a"))
        assertEquals(5, g.load("return nbt:getInt('a')").call().toint())
        assertEquals("", g.load("return nbt:getString('missing')").call().tojstring())

        g.load("local c = nbt:newCompoundTag(); c:putString('k', 'v'); nbt:putCompound('sub', c)").call()
        assertEquals("v", tag.getCompoundTag("sub").getString("k"))
        assertEquals("v", g.load("return nbt:getCompound('sub'):getString('k')").call().tojstring())
        assertTrue(g.load("return nbt:getCompound('missing')").call().isnil())
    }

    @Test
    fun `raw tag and reflection entry are not reachable from lua`() {
        val accessor = LuaNbtAccessor(NBTTagCompound())
        val userdata = LuaSafeCoerce.coerce(accessor)
        assertTrue("internal rawTag 不应按常规名暴露", userdata.get("rawTag").isnil())
        assertTrue(userdata.get("getClass").isnil())
        assertFalse(userdata.get("putInt").isnil())
    }

    @Test
    fun `static from overloads dispatch by userdata type over lua bridge`() {
        val accessor = LuaNbtAccessor(NBTTagCompound())
        val stack = ItemStack(Items.STICK)
        val from = LuaSafeCoerce.coerce(accessor).get("from")
        assertFalse("from 静态工厂应可达", from.isnil())

        val result = from.invoke(
            LuaValue.varargsOf(
                LuaSafeCoerce.coerce(accessor),
                LuaSafeCoerce.coerce(stack),
            ),
        )
        val wrapped = result.arg1().touserdata()
        assertTrue("期望从 ItemStack 重载返回 LuaNbtAccessor，实际 ${wrapped?.javaClass}", wrapped is LuaNbtAccessor)
        (wrapped as LuaNbtAccessor).putInt("marker", 9)
        assertEquals("静态 from 应包装同一 ItemStack 的 tag", 9, stack.tagCompound?.getInteger("marker"))
    }

    @Test
    fun `entity accessor public surface stays on whitelist`() {
        val names = LuaEntityAccessor::class.java.methods
            .filter { it.declaringClass == LuaEntityAccessor::class.java }
            .map { it.name }
            .toSet()
        assertTrue(
            names.containsAll(
                setOf("sendSystemMessage", "sendActionBar", "getHealth", "hurt", "literal", "translatable"),
            ),
        )
        assertFalse(names.contains("getEntity"))
        assertFalse(names.contains("rawEntity"))
        assertFalse(names.contains("getClass"))
    }

    @Test
    fun `script api getNbt creates caches and refreshes tag`() {
        val api = TACZGunScriptAPI()
        val field = TACZGunScriptAPI::class.java.getDeclaredField("itemStack").also { it.isAccessible = true }
        val stack = ItemStack(Items.STICK)
        field.set(api, stack)

        val first = api.getNbt()
        first.putInt("x", 3)
        assertNotNull("缺 tag 时应创建并挂载", stack.tagCompound)
        assertEquals(3, stack.tagCompound!!.getInteger("x"))
        assertSame("同一 tag 应复用缓存包装", first, api.getNbt())

        stack.tagCompound = NBTTagCompound()
        val refreshed = api.getNbt()
        assertNotSame("tag 被替换后应重建包装", first, refreshed)
        refreshed.putString("y", "z")
        assertEquals("z", stack.tagCompound!!.getString("y"))
    }
}
