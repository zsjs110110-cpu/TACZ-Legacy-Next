package com.tacz.legacy.command

import com.tacz.legacy.TACZLegacy
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.common.config.ServerToggleKey
import com.tacz.legacy.common.foundation.TaczDebugState
import com.tacz.legacy.common.item.GunTooltipPart
import com.tacz.legacy.common.resource.DefaultGunPackExporter
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import com.tacz.legacy.common.resource.TACZPackConvertor
import net.minecraft.command.CommandBase
import net.minecraft.command.CommandException
import net.minecraft.command.EntitySelector
import net.minecraft.command.ICommandSender
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.server.MinecraftServer
import net.minecraft.util.math.BlockPos
import net.minecraft.util.text.TextComponentString
import net.minecraft.util.text.TextComponentTranslation
import java.io.File
import java.nio.file.FileAlreadyExistsException
import java.util.Locale

internal object TaczServerCommand : CommandBase() {
    /** EV-09：对齐上游 PegboardStressCommand 的上限与槽位布局。 */
    private const val MAX_STRESS_GUNS: Int = 16_384
    private const val STRESS_BOARDS_PER_ROW: Int = 32
    private val DISPLAY_STRESS_SLOTS = intArrayOf(1, 3, 9, 11)

    // EV-08：上游配置命令使用 camelCase 键；这里以去下划线小写形式匹配，兼容旧 snake_case 输入。
    private val toggleNameMap: Map<String, ServerToggleKey> = mapOf(
        "defaulttablelimit" to ServerToggleKey.DEFAULT_TABLE_LIMIT,
        "servershootnetworkcheck" to ServerToggleKey.SERVER_SHOOT_NETWORK_CHECK,
        "servershootcooldowncheck" to ServerToggleKey.SERVER_SHOOT_COOLDOWN_CHECK,
    )

    private fun resolveToggleKey(raw: String): ServerToggleKey? =
        toggleNameMap[raw.replace("_", "").lowercase(Locale.ROOT)]

    override fun getName(): String = "tacz"

    override fun getUsage(sender: ICommandSender): String =
        "/tacz reload | overwrite <true|false> | config <default_table_limit|server_shoot_network_check|server_shoot_cooldown_check> <true|false> | debug <true|false> | attachment_lock [players|selector] <true|false> | dummy [players|selector] <amount> | hide_tooltip_part [players|selector] <mask> | list_pack | issues [page] | convert"

    override fun getRequiredPermissionLevel(): Int = 2

    override fun execute(server: MinecraftServer, sender: ICommandSender, args: Array<String>) {
        if (args.isEmpty()) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }

        when (args[0].lowercase(Locale.ROOT)) {
            "reload" -> handleReload(sender)
            "overwrite" -> handleOverwrite(sender, args)
            "config" -> handleConfig(sender, args)
            "debug" -> handleDebug(sender, args)
            "attachment_lock" -> handleAttachmentLock(server, sender, args)
            "dummy" -> handleDummyAmmo(server, sender, args)
            "hide_tooltip_part" -> handleHideTooltipPart(server, sender, args)
            "list_pack" -> handleListPacks(sender)
            "issues" -> handleIssues(sender, args)
            "convert" -> handleConvert(sender)
            else -> sender.sendMessage(TextComponentString(getUsage(sender)))
        }
    }

    override fun getTabCompletions(
        server: MinecraftServer,
        sender: ICommandSender,
        args: Array<String>,
        targetPos: BlockPos?
    ): MutableList<String> {
        if (args.isEmpty()) {
            return mutableListOf()
        }
        if (args.size == 1) {
            return getListOfStringsMatchingLastWord(
                args,
                listOf("reload", "overwrite", "config", "debug", "attachment_lock", "dummy", "hide_tooltip_part", "list_pack", "issues", "convert")
            )
        }
        if (args.size == 2 && (args[0].equals("overwrite", true) || args[0].equals("debug", true))) {
            return getListOfStringsMatchingLastWord(args, listOf("true", "false"))
        }
        if (args.size == 2 && args[0].equals("config", true)) {
            return getListOfStringsMatchingLastWord(
                args,
                listOf("defaultTableLimit", "serverShootNetworkCheck", "serverShootCooldownCheck"),
            )
        }
        if (args.size == 3 && args[0].equals("config", true)) {
            return getListOfStringsMatchingLastWord(args, listOf("true", "false"))
        }
        if (args.size == 2 && (args[0].equals("attachment_lock", true) || args[0].equals("dummy", true) || args[0].equals("hide_tooltip_part", true))) {
            return getListOfStringsMatchingLastWord(args, server.onlinePlayerNames.toList() + listOf("@a", "@p", "@r"))
        }
        if (args.size == 3 && args[0].equals("attachment_lock", true)) {
            return getListOfStringsMatchingLastWord(args, listOf("true", "false"))
        }
        return mutableListOf()
    }

    private fun handleReload(sender: ICommandSender): Unit {
        val startedAt = System.nanoTime()
        LegacyConfigManager.reloadAll()
        val exportResult = LegacyConfigManager.getGameDirectory()?.let(DefaultGunPackExporter::ensureInstalled)
        // 快照/数据脚本已由 ensureInstalled → TACZGunPackRuntimeRegistry.reload 刷新；
        // 再触发客户端资产重建（专用服为空实现，集成/客户端在 main 线程重建模型、贴图、脚本）。
        com.tacz.legacy.TACZLegacy.proxy.onGunPackReloaded()
        // 兼容层 ③ C2：把刷新后的枪包数据同步给在线客户端
        com.tacz.legacy.common.event.GunPackSyncHandler.broadcast()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000.0
        sender.sendMessage(TextComponentTranslation("commands.tacz.reload.success", String.format(Locale.ROOT, "%.3f", elapsedMs)))
        // 战利品注入只在 LootTableLoadEvent（表首次加载）时执行，reload 不会重注入已加载的表。
        // 不提示的话，改完 injector 的包作者会以为 reload 没生效，而日志显示的是"成功"。
        sender.sendMessage(TextComponentTranslation("commands.tacz.reload.loot_needs_world_reload"))
        if (exportResult?.reinstallFailed == true) {
            // 重装失败和"跳过导出"是两回事：前者默认包可能已经不完整，必须让玩家
            // 知道要重启，而不是读起来像"一切正常"。
            sender.sendMessage(TextComponentTranslation("commands.tacz.reload.reinstall_failed"))
        } else if (exportResult?.skipped == true) {
            // 用的是"已存在、跳过导出"的专用文案：overwrite_off 讲的是覆盖开关，
            // 与"目录已存在所以这次没重导出"不是一回事（X-4）。
            sender.sendMessage(TextComponentTranslation("commands.tacz.reload.skipped_needs_restart"))
        }
    }

    private fun handleOverwrite(sender: ICommandSender, args: Array<String>): Unit {
        if (args.size < 2) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val enabled = parseBoolean(args[1])
        LegacyConfigManager.setOverwriteEnabled(enabled)
        sender.sendMessage(
            TextComponentTranslation(
                if (enabled) "commands.tacz.reload.overwrite_on" else "commands.tacz.reload.overwrite_off"
            )
        )
    }

    private fun handleConfig(sender: ICommandSender, args: Array<String>): Unit {
        if (args.size < 3) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val key = resolveToggleKey(args[1])
        if (key == null) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val enabled = parseBoolean(args[2])
        LegacyConfigManager.applyServerToggle(key, enabled)
        sender.sendMessage(TextComponentTranslation("${key.translationKey}.${if (enabled) "enabled" else "disabled"}"))
    }

    private fun handleDebug(sender: ICommandSender, args: Array<String>): Unit {
        if (args.size < 2) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        if (args[1].equals("pegboard", ignoreCase = true)) {
            handlePegboardStress(sender, args)
            return
        }
        TaczDebugState.enabled = parseBoolean(args[1])
        sender.sendMessage(TextComponentString("[TACZ] debug ${if (TaczDebugState.enabled) "enabled" else "disabled"}."))
    }

    /**
     * EV-09：对齐上游 `PegboardStressCommand`——批量放置挂板并填充枪械展示槽，
     * 用于验证挂板多块/多枪渲染与槽位索引。用法：
     * `/tacz debug pegboard <count> [same|different] [<x> <y> <z>]`
     */
    private fun handlePegboardStress(sender: ICommandSender, args: Array<String>): Unit {
        if (args.size < 3) {
            sender.sendMessage(TextComponentString("usage: /tacz debug pegboard <count> [same|different] [x y z]"))
            return
        }
        val requested = parseInt(args[2], 1).coerceIn(1, MAX_STRESS_GUNS)
        val same = !args.getOrNull(3).equals("different", ignoreCase = true)
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        val guns = com.tacz.legacy.common.resource.TACZGunPackPresentation.sortedGuns(snapshot).map { gun ->
            val stack = ItemStack(com.tacz.legacy.common.item.LegacyItems.MODERN_KINETIC_GUN)
            com.tacz.legacy.common.item.LegacyItems.MODERN_KINETIC_GUN.setGunId(stack, gun.id)
            com.tacz.legacy.common.item.LegacyItems.MODERN_KINETIC_GUN.setCurrentAmmoCount(stack, gun.data.ammoAmount.coerceAtLeast(0))
            stack
        }
        if (guns.isEmpty()) {
            sender.sendMessage(TextComponentString("[TACZ] pegboard stress: no gun loaded."))
            return
        }
        val player = sender.commandSenderEntity as? EntityPlayerMP
        val world = player?.world ?: serverOrNull(sender)?.getWorld(0)
        if (world == null) {
            sender.sendMessage(TextComponentString("[TACZ] pegboard stress: no world."))
            return
        }
        val forward = player?.horizontalFacing ?: net.minecraft.util.EnumFacing.NORTH
        val right = forward.rotateY()
        val boardCount = (requested + DISPLAY_STRESS_SLOTS.size - 1) / DISPLAY_STRESS_SLOTS.size
        val columns = minOf(STRESS_BOARDS_PER_ROW, boardCount)
        var origin = (player?.position ?: sender.position).offset(forward, 4).up()
            .offset(right, -(columns - 1) / 2)
        if (args.size >= 7) {
            origin = BlockPos(parseInt(args[4], origin.x), parseInt(args[5], origin.y), parseInt(args[6], origin.z))
        }
        val positions = ArrayList<BlockPos>(boardCount)
        for (i in 0 until boardCount) {
            val pos = origin.offset(right, i % columns).up(i / columns)
            if (pos.y < 0 || pos.y >= 256 || !world.isBlockLoaded(pos) || !world.isAirBlock(pos)) {
                sender.sendMessage(TextComponentString("[TACZ] pegboard stress: blocked at ${pos.x},${pos.y},${pos.z}."))
                return
            }
            positions += pos
        }
        val state = com.tacz.legacy.common.block.LegacyBlocks.GUN_PEGBOARD.defaultState
            .withProperty(com.tacz.legacy.common.block.LegacyGunPegboardBlock.FACING, forward)
        var placed = 0
        for (board in 0 until boardCount) {
            val pos = positions[board]
            if (!world.setBlockState(pos, state, 3)) {
                sender.sendMessage(TextComponentString("[TACZ] pegboard stress: failed at ${pos.x},${pos.y},${pos.z}, placed=$placed."))
                return
            }
            val pegboard = world.getTileEntity(pos) as? com.tacz.legacy.common.block.entity.GunPegboardTileEntity
            if (pegboard == null) {
                sender.sendMessage(TextComponentString("[TACZ] pegboard stress: no tile entity at ${pos.x},${pos.y},${pos.z}, placed=$placed."))
                return
            }
            val slots = minOf(DISPLAY_STRESS_SLOTS.size, requested - placed)
            for (slot in 0 until slots) {
                val gunStack = guns[if (same) 0 else (placed + slot) % guns.size]
                if (!pegboard.setItem(DISPLAY_STRESS_SLOTS[slot], gunStack.copy())) {
                    sender.sendMessage(TextComponentString("[TACZ] pegboard stress: slot ${DISPLAY_STRESS_SLOTS[slot]} rejected at ${pos.x},${pos.y},${pos.z}, placed=$placed."))
                    return
                }
            }
            placed += slots
        }
        val distinct = if (same) 1 else minOf(requested, guns.size)
        sender.sendMessage(
            TextComponentString(
                "[TACZ] pegboard stress: placed=$placed boards=$boardCount distinct=$distinct origin=${origin.x},${origin.y},${origin.z}"
            )
        )
    }

    private fun serverOrNull(sender: ICommandSender): MinecraftServer? =
        try {
            sender.server
        } catch (_: Throwable) {
            null
        }

    private fun handleAttachmentLock(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit {
        val (players, valueIndex) = resolveTargets(sender, args, defaultValueIndex = 1)
        if (args.size <= valueIndex) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val locked = parseBoolean(args[valueIndex])
        applyToHeldGuns(players, sender) { player, gunStack, gun ->
            gun.setAttachmentLock(gunStack, locked)
            sender.sendMessage(TextComponentString("[TACZ] set attachment lock=${locked} for ${player.name}."))
        }
    }

    private fun handleDummyAmmo(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit {
        val (players, valueIndex) = resolveTargets(sender, args, defaultValueIndex = 1)
        if (args.size <= valueIndex) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val amount = parseInt(args[valueIndex], 0)
        applyToHeldGuns(players, sender) { player, gunStack, gun ->
            gun.setDummyAmmoAmount(gunStack, amount)
            sender.sendMessage(TextComponentString("[TACZ] set dummy ammo=${amount} for ${player.name}."))
        }
    }

    private fun handleHideTooltipPart(server: MinecraftServer, sender: ICommandSender, args: Array<String>): Unit {
        val (players, valueIndex) = resolveTargets(sender, args, defaultValueIndex = 1)
        if (args.size <= valueIndex) {
            sender.sendMessage(TextComponentString(getUsage(sender)))
            return
        }
        val mask = parseInt(args[valueIndex], 0)
        applyToHeldGuns(players, sender) { player, gunStack, _ ->
            GunTooltipPart.setHideFlags(gunStack, mask)
            sender.sendMessage(TextComponentString("[TACZ] set tooltip mask=${mask} for ${player.name}."))
        }
    }

    /**
     * B10（X-47）：列出当前运行时快照里已加载的枪包。
     * 数据来自服务端快照，专用服上只反映服务端自己的包；集成服与客户端共用同一份扫描结果。
     */
    private fun handleListPacks(sender: ICommandSender): Unit {
        val snapshot = TACZGunPackRuntimeRegistry.getSnapshot()
        if (snapshot.packs.isEmpty()) {
            sender.sendMessage(TextComponentString("[TACZ] no gun pack loaded."))
            return
        }
        sender.sendMessage(TextComponentString("[TACZ] loaded ${snapshot.packs.size} gun pack(s):"))
        snapshot.packs.toSortedMap().forEach { (packKey, pack) ->
            // packs 的 key 是包目录/zip 文件名，不是命名空间；命名空间只能来自包内 gunpack_info。
            // 一个 zip 可以同时提供多个命名空间，此时按 infoByNamespace 逐条展开。
            if (pack.infoByNamespace.isEmpty()) {
                // B10：没有 gunpack_info 时没有可用的命名空间。若拿 packKey 去 guns.keys 里按
                // namespace 计数，结果恒为 0，会把"info 没解析出来"误报成"包里没有枪/配件"。
                // 因此这里只显示包名并明确标注，不做任何计数。
                sender.sendMessage(
                    TextComponentString("- $packKey (pack_info not parsed) [${pack.sourceFile.name}]")
                )
                return@forEach
            }
            pack.infoByNamespace.toSortedMap().forEach { (namespace, info) ->
                // 计数是按 namespace 在全局快照里统计的：同一 namespace 被多个包提供时，
                // 每个包对应的这一行都会显示该 namespace 的全局总数（现状，未按包拆分归属）。
                val gunCount = snapshot.guns.keys.count { it.namespace == namespace }
                val attachmentCount = snapshot.attachments.keys.count { it.namespace == namespace }
                sender.sendMessage(
                    TextComponentString(
                        "- $namespace \"${info.name}\" v${info.version} [${pack.sourceFile.name}] guns=$gunCount attachments=$attachmentCount"
                    )
                )
            }
        }
        if (snapshot.issues.isNotEmpty()) {
            sender.sendMessage(TextComponentString("[TACZ] ${snapshot.issues.size} issue(s); run /tacz issues to inspect."))
        }
    }

    /**
     * B10（D-24）：输出当前快照的 issues（原先只写日志，游戏内无法查询）。
     * 支持分页，避免一个破损包产生上百条 issue 时刷屏。
     */
    private fun handleIssues(sender: ICommandSender, args: Array<String>): Unit {
        val issues = TACZGunPackRuntimeRegistry.getSnapshot().issues
        if (issues.isEmpty()) {
            sender.sendMessage(TextComponentString("[TACZ] no gun pack issues."))
            return
        }
        val pageSize = 10
        val pageCount = (issues.size + pageSize - 1) / pageSize
        val page = if (args.size >= 2) parseInt(args[1], 1).coerceAtMost(pageCount) else 1
        sender.sendMessage(TextComponentString("[TACZ] gun pack issues: ${issues.size} (page $page/$pageCount)"))
        val start = (page - 1) * pageSize
        val end = minOf(start + pageSize, issues.size)
        for (index in start until end) {
            sender.sendMessage(TextComponentString("${index + 1}. ${issues[index]}"))
        }
        if (pageCount > 1) {
            sender.sendMessage(TextComponentString("[TACZ] usage: /tacz issues <1-$pageCount>"))
        }
    }

    /**
     * B10（X-47）：把旧格式枪包（zip 内为 `<namespace>/pack.json` 布局）转换为当前格式。
     *
     * 上游把旧包放在 `config/tacz/custom`；本移植的扫描根是 `<gameDir>/tacz`。
     * 两处都扫描、统一输出到扫描根，转换后 `/tacz reload` 即可加载。
     * 目录格式（未压缩）旧包无法转换，保持原样跳过，并在发现时给出可读提示。
     */
    private fun handleConvert(sender: ICommandSender): Unit {
        val gameDirectory = LegacyConfigManager.getGameDirectory()
        if (gameDirectory == null) {
            sender.sendMessage(TextComponentString("[TACZ] game directory is not available yet."))
            return
        }
        val targetDirectory = File(gameDirectory, TACZLegacy.MOD_ID)
        val sourceDirectories = listOf(
            File(gameDirectory, TACZLegacy.MOD_ID),
            File(gameDirectory, TACZPackConvertor.LEGACY_PACK_FOLDER.toString()),
        ).distinctBy { it.absoluteFile.path }

        val startedAt = System.nanoTime()
        var converted = 0
        var skipped = 0
        var failed = 0
        val archives = sourceDirectories.flatMap { directory ->
            directory.listFiles { file -> file.isFile && file.name.endsWith(".zip", ignoreCase = true) }
                ?.sortedBy { it.name.lowercase(Locale.ROOT) }
                .orEmpty()
                .toList()
        }
        // B10：目录格式旧包（未压缩的 `<namespace>/pack.json` 布局）不在上面的 *.zip 枚举里，
        // 本命令不实现目录转换，但不能静默跳过：给出一条可读提示，与 converted=0 区分开。
        val legacyDirectories = sourceDirectories.flatMap { directory ->
            directory.listFiles { file -> file.isDirectory }
                ?.filter { packDirectory ->
                    packDirectory.listFiles { child -> child.isDirectory }
                        ?.any { namespaceDirectory -> File(namespaceDirectory, "pack.json").isFile } == true
                }
                .orEmpty()
        }
        if (legacyDirectories.isNotEmpty()) {
            sender.sendMessage(
                TextComponentString(
                    "[TACZ] note: ${legacyDirectories.size} directory-format legacy pack(s) skipped " +
                        "(only *.zip is converted; a directory pack is a folder containing <namespace>/pack.json): " +
                        legacyDirectories.joinToString { it.name }
                )
            )
        }
        archives.forEach { archive ->
            val readResult = runCatching { TACZPackConvertor.fromZipFile(archive) }
            readResult.exceptionOrNull()?.let { throwable ->
                failed++
                TACZLegacy.logger.warn("[TACZ] failed to read legacy gun pack {}", archive.absolutePath, throwable)
            }
            val legacyPack = readResult.getOrNull()
            if (legacyPack == null) {
                // 不是旧格式（没有 <namespace>/pack.json）才算 skipped；读取失败已计入 failed。
                if (readResult.isSuccess) {
                    skipped++
                }
                return@forEach
            }
            try {
                legacyPack.convertTo(targetDirectory)
                converted++
            } catch (_: FileAlreadyExistsException) {
                skipped++
            } catch (throwable: Throwable) {
                // convertTo 只写同目录临时文件，失败时已在内部删除临时文件并重新抛出；
                // 这里无需（也不应）删除目标文件——目标要么不存在，要么是上一次的完整包。
                failed++
                TACZLegacy.logger.warn("[TACZ] failed to convert legacy gun pack {}", archive.absolutePath, throwable)
            }
        }
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000.0
        if (archives.isEmpty()) {
            sender.sendMessage(
                TextComponentString(
                    "[TACZ] no legacy pack (*.zip with <namespace>/pack.json) found under " +
                        sourceDirectories.joinToString { it.absolutePath }
                )
            )
            return
        }
        sender.sendMessage(
            TextComponentString(
                String.format(
                    Locale.ROOT,
                    "[TACZ] convert finished in %.1f ms: converted=%d, skipped=%d (not legacy or target exists), failed=%d. Target: %s",
                    elapsedMs,
                    converted,
                    skipped,
                    failed,
                    targetDirectory.absolutePath,
                )
            )
        )
        if (converted > 0) {
            sender.sendMessage(TextComponentString("[TACZ] run /tacz reload to load the converted pack(s)."))
        }
    }

    /**
     * EV-07：目标参数对齐上游 EntityArgument.entities()——名字或多实体选择器（@a/@p/@r/@e），
     * 省略时默认命令发送者本人；返回解析出的玩家列表与值参数下标。
     */
    private fun resolveTargets(
        sender: ICommandSender,
        args: Array<String>,
        defaultValueIndex: Int,
    ): Pair<List<EntityPlayerMP>, Int> {
        if (args.size >= defaultValueIndex + 2) {
            val players = EntitySelector.getPlayers(sender, args[1])
            if (players.isEmpty()) {
                throw CommandException("commands.generic.player.notFound", args[1])
            }
            return players to (defaultValueIndex + 1)
        }
        val commandPlayer = sender.commandSenderEntity as? EntityPlayerMP
            ?: throw CommandException("commands.generic.player.unspecified")
        return listOf(commandPlayer) to defaultValueIndex
    }

    private fun applyToHeldGuns(
        players: List<EntityPlayerMP>,
        sender: ICommandSender,
        operation: (EntityPlayerMP, ItemStack, com.tacz.legacy.api.item.IGun) -> Unit,
    ): Int {
        var applied = 0
        for (player in players) {
            val stack = player.heldItemMainhand
            val gun = com.tacz.legacy.api.item.IGun.getIGunOrNull(stack) ?: continue
            if (stack.isEmpty) {
                continue
            }
            operation(player, stack, gun)
            applied++
        }
        if (applied == 0) {
            sender.sendMessage(TextComponentString("[TACZ] no target is holding a TACZ gun."))
        }
        return applied
    }
}
