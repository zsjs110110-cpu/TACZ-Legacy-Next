# TACZ-Legacy-Next 0.1.4

本版相对公开的 0.1.3 更新。以 TaCZ 1.2.0（Forge 1.20.1，`618c927f`）为对照，将新版内容与关键行为移植到 Minecraft 1.12.2；不是将 1.20.1 的 Mod 本体直接移植，也不代表所有行为完全一致。

## 中文

- **默认枪包更新**：内置索引从 47 把枪、96 种配件、21 种弹药增至 70 把枪、128 种配件、25 种弹药。更新对应的模型、动画、声音、配方、标签与语言资源。
- **玩法与联机**：换弹由服务端确认后再播放，进度由服务端同步；补上射击冷却与换弹门禁，并调整换弹结束事件的投递。原厂虚拟配件支持在改装界面换装；旧枪只补未初始化的原厂件，不覆盖已装配件，也不补回玩家明确卸下的槽位。方块命中特效按距离配置发送，并提供可取消的 TaCZ 命中事件。
- **瞄具、动画与渲染**：补上倍率切换和按倍率调整的鼠标灵敏度。更新热成像、镜片畸变、色差及多目镜渲染路径；修正部分 ACOG 镜片遮罩、无模板缓冲降级和第一人称持枪视角问题。第三人称枪模已支持按距离切换到低模。
- **展示方块**：普通/发光挂板上的枪、放置预览、快捷栏和副手挂身改为 3D 枪模；普通物品框和背包图标不变。挂板修正格位预览、染色同步、生存掉落和创造中键取物；展示柜补上锁定提示与槽位描边。
- **枪包、Lua 与声音**：支持只有元数据和叠加资源的枪包；统一同 ID 模型、贴图、动画与 Lua 的覆盖优先级。服务端删除的脚本不再由客户端擅自从本地旧包补回。兼容一部分第三方枪包的资源和声音路径差异。
- **工作台、JEI 与创造栏**：JEI 按枪匠工作台区分可用配方，按确切配方 ID 转移，并在枪包重载或服务器同步后刷新。修正部分配方的 1.12.2 矿典映射、展示/合成进度，以及不装 CraftTweaker 时可能触发的创造栏问题。
- **验证与限制**：发布 JAR 通过 919 项自动化测试，并实机检查 3D 挂板、预览、挂身与此前验证过的创造栏/JEI 修复。热像使用 1.12.2 的近似遮罩；未移植上游挂板网格缓存，也未验证大量挂枪的帧率。现代 KubeJS、Cloth Config 和完整控制器集成不属于本版。

## English

- **Built-in pack:** updated gun models, animations, sounds, recipes, tags, and language assets. The built-in index grows from 47 guns, 96 attachments, and 21 ammo types to 70, 128, and 25.
- **Gameplay and synchronization:** server-confirmed reloads and synchronized progress, revised reload timing and event delivery, virtual factory attachments, and safe migration of factory attachments in older saves. Block-hit effects now follow the configured distance and expose a cancellable TaCZ event.
- **Optics and rendering:** zoom input and sensitivity, thermal and lens effects, multiple oculars, fixes for selected ACOG and no-stencil paths, first-person placement fixes, and third-person distance-based gun LOD.
- **Displays:** real 3D gun models on regular and glowing pegboards, placement previews, and hotbar/offhand player mounts. Vanilla item frames and inventory icons stay unchanged. Pegboard color, drops, and pick-block behavior are fixed; display cabinets gain lock and slot feedback.
- **Gun packs and recipes:** metadata-only overlays, consistent model/texture/animation/Lua priority, server-authoritative script removals, and improved resource/audio path compatibility. JEI refreshes on pack changes, separates bench-specific recipes, and transfers the exact selected recipe. Also fixes legacy recipe, advancement, and Creative inventory cases.
- **Scope:** backport targeting TaCZ 1.2.0 behavior, not full parity. The thermal mask is a legacy approximation; upstream's pegboard mesh cache is not ported. Dense display performance and full external mod compatibility have not been validated.

**Requirements:** Minecraft **1.12.2**, Forge **14.23.5.2859**, Java **8**, MixinBooter **11.x**, and Forgelin-Continuous. Install the same mod release on client and server for multiplayer. **919 automated tests passed.**

**JAR SHA-256:** `af221d26850bf5e40debd9b5a011572f0240b785c91b4328b07f1ff2659f3792`
