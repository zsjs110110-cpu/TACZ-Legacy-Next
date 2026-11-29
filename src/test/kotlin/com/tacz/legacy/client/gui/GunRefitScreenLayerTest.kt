package com.tacz.legacy.client.gui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertEquals
import org.objectweb.asm.ClassReader
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.JumpInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.AbstractInsnNode

/** Bytecode-level guard: checks the shipped renderer without initializing Minecraft or GL. */
class GunRefitScreenLayerTest {
    private fun compiledScreen(): String = javaClass.classLoader
        .getResourceAsStream("com/tacz/legacy/client/gui/GunRefitScreen.class")!!
        .use { String(it.readBytes(), Charsets.ISO_8859_1) }

    @Test
    fun `refit never draws the smithing workbench atlas`() {
        val bytecode = compiledScreen()
        assertFalse(bytecode.contains("textures/gui/gun_smith_table.png"))
        assertFalse(bytecode.contains("textures/gui/gun_smith_table_side.png"))
        assertFalse(bytecode.contains("drawTaczWorkbenchBackdrop"))
    }

    @Test
    fun `real attachment controls and information remain present`() {
        val bytecode = compiledScreen()
        for (name in listOf("drawWorkbenchInfo", "drawAttachmentPanelBackdrop", "drawStatsPanel",
            "drawColorPreview", "renderHoveredTooltips")) {
            assertTrue("Missing refit layer: $name", bytecode.contains(name))
        }
        for (texture in listOf("refit_slot.png", "refit_slot_icons.png", "refit_turn_page.png", "refit_unload.png")) {
            assertTrue("Missing refit texture: $texture", bytecode.contains("textures/gui/$texture"))
        }
    }

    @Test
    fun `smithing atlas remains available for the actual workbench`() {
        for (texture in listOf("gun_smith_table.png", "gun_smith_table_side.png")) {
            javaClass.classLoader.getResourceAsStream("assets/tacz/textures/gui/$texture").use {
                assertTrue("Workbench asset removed: $texture", it != null)
            }
        }
    }
    @Test
    fun `expanded stats and compact information are mutually exclusive`() {
        val node = ClassNode()
        javaClass.classLoader.getResourceAsStream("com/tacz/legacy/client/gui/GunRefitScreen.class")!!.use {
            ClassReader(it).accept(node, 0)
        }
        val method = node.methods.first { it.name == "drawScreen" && it.desc == "(IIF)V" }
        val flag = method.instructions.toArray().filterIsInstance<FieldInsnNode>()
            .single { it.name == "HIDE_GUN_PROPERTY_PANEL" }
        var next = flag.next
        while (next != null && next.opcode < 0) next = next.next
        val branch = next as JumpInsnNode
        assertTrue(branch.opcode == Opcodes.IFEQ || branch.opcode == Opcodes.IFNE)

        // Follow each toggle outcome through its merge, without loading Minecraft or invoking GL.
        fun layers(start: AbstractInsnNode): Set<String> {
            val result = mutableSetOf<String>()
            var instruction: AbstractInsnNode? = start
            val visited = mutableSetOf<AbstractInsnNode>()
            while (instruction != null && visited.add(instruction)) {
                val current = instruction
                if (current is MethodInsnNode && current.name in listOf("drawStatsPanel", "drawWorkbenchInfo")) {
                    result.add(current.name)
                }
                if (current.opcode == Opcodes.RETURN) break
                if (current is JumpInsnNode) {
                    assertEquals("Unexpected conditional after panel selection", Opcodes.GOTO, current.opcode)
                    instruction = current.label
                } else {
                    instruction = current.next
                }
            }
            return result
        }
        val hidden = if (branch.opcode == Opcodes.IFNE) branch.label else branch.next
        val expanded = if (branch.opcode == Opcodes.IFEQ) branch.label else branch.next
        assertEquals(setOf("drawWorkbenchInfo"), layers(hidden))
        assertEquals(setOf("drawStatsPanel"), layers(expanded))
    }

}