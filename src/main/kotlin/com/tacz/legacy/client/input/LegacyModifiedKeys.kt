package com.tacz.legacy.client.input

import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import org.lwjgl.input.Keyboard

/**
 * 修饰键组合框架（施工图 S0.2）。
 *
 * 1.12 的 `KeyBinding` 没有 modifier 概念（上游 1.20 的 `KeyModifier.ALT + R` 无法直接表达），
 * 这里在客户端 tick 里用 `Keyboard.isKeyDown` 做组合键的**边沿检测**：组合从"不满足"变"满足"
 * 的那一 tick 记一次 pressed，消费方轮询 [consumePressed]。暂停时不采样（与上游输入门禁一致）。
 *
 * 只负责采样与边沿，不负责行为；行为由消费方（如 S2 卸弹）在自己的 tick 处理里消费。
 */
public object LegacyModifiedKeys {
    public const val MOD_ALT: Int = 1
    public const val MOD_CTRL: Int = 2
    public const val MOD_SHIFT: Int = 4

    private class Binding(val modifiers: Int, val keyCode: Int) {
        var wasDown: Boolean = false
        var pressed: Boolean = false
    }

    private val bindings = LinkedHashMap<String, Binding>()

    @JvmStatic
    public fun register(name: String, modifiers: Int, keyCode: Int) {
        bindings[name] = Binding(modifiers, keyCode)
    }

    /** 取走一次"本 tick 之前累积的按下边沿"；无则 false。 */
    @JvmStatic
    public fun consumePressed(name: String): Boolean {
        val binding = bindings[name] ?: return false
        val value = binding.pressed
        binding.pressed = false
        return value
    }

    /** ALT 当前是否按住（客户端）。供"ALT+R 不应同时触发普通 R 键"的门禁使用。 */
    @JvmStatic
    public fun isAltDown(): Boolean =
        Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU)

    /** 纯逻辑入口，单测直接驱动；[keyDown] 按 keyCode 查询当前是否按下。 */
    public fun sampleOnce(paused: Boolean, alt: Boolean, ctrl: Boolean, shift: Boolean, keyDown: (Int) -> Boolean) {
        if (paused) {
            return
        }
        bindings.values.forEach { binding ->
            val modifiersOk =
                (binding.modifiers and MOD_ALT == 0 || alt) &&
                    (binding.modifiers and MOD_CTRL == 0 || ctrl) &&
                    (binding.modifiers and MOD_SHIFT == 0 || shift)
            // 只支持键盘键码（>=0）：KeyBinding 允许绑定鼠标（负值），Keyboard.isKeyDown 不接受。
            val down = modifiersOk && binding.keyCode >= 0 && keyDown(binding.keyCode)
            if (down && !binding.wasDown) {
                binding.pressed = true
            }
            binding.wasDown = down
        }
    }

    @SubscribeEvent
    public fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END) {
            return
        }
        val mc = net.minecraft.client.Minecraft.getMinecraft()
        // GUI 打开时不采样：上游 KeyMapping 的 IN_GAME 上下文在 GUI 内不触发，
        // 否则在背包里按 ALT+R 会留下边沿，关界面后误触发卸弹。
        if (mc.isGamePaused || mc.currentScreen != null) {
            return
        }
        sampleOnce(
            paused = false,
            alt = Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU),
            ctrl = Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL),
            shift = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT),
            keyDown = Keyboard::isKeyDown,
        )
    }
}
