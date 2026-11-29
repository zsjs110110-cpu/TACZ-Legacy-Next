package com.tacz.legacy.client.audio

import net.minecraft.util.ResourceLocation
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.LinkedHashSet
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal object TACZAudioProbe {
    private data class LocatedAudioAsset(
        val packFile: File,
        val assetLocation: ResourceLocation,
        val byteSize: Long?,
        val opener: () -> InputStream?,
    )

    private data class ProbeResult(
        val status: TACZAudioProbeStatus,
        val channels: Int? = null,
        val sampleRate: Int? = null,
        val notes: String? = null,
    )

    /**
     * RES-06：单个枪包源的一次性索引。
     *
     * 旧实现为每个音效、每个候选路径重复 `ZipFile` 打开/关闭，1642 个音效实测 ~9.8s；
     * 这里每个包只打开一次并建立 entry 索引，目录包直接查文件系统，流打开按需进行。
     */
    private class PackIndex(private val packFile: File) : AutoCloseable {
        private val zipFile: ZipFile? = if (packFile.isFile && packFile.name.endsWith(".zip", ignoreCase = true)) {
            runCatching { ZipFile(packFile) }.getOrNull()
        } else {
            null
        }
        private val zipEntries: Map<String, ZipEntry> = zipFile?.let { zip ->
            zip.entries().asSequence().associateBy { it.name }
        } ?: emptyMap()

        fun locate(assetPath: String, assetLocation: ResourceLocation): LocatedAudioAsset? {
            if (packFile.isDirectory) {
                val path = runCatching { packFile.toPath().resolve(assetPath) }.getOrNull() ?: return null
                if (!runCatching { Files.isRegularFile(path) }.getOrDefault(false)) return null
                return LocatedAudioAsset(
                    packFile = packFile,
                    assetLocation = assetLocation,
                    byteSize = runCatching { Files.size(path) }.getOrNull(),
                    opener = { runCatching { Files.newInputStream(path) }.getOrNull() },
                )
            }
            val entry = zipEntries[assetPath] ?: return null
            return LocatedAudioAsset(
                packFile = packFile,
                assetLocation = assetLocation,
                byteSize = entry.size.takeIf { it >= 0L },
                opener = { runCatching { zipFile?.getInputStream(entry) }.getOrNull() },
            )
        }

        override fun close() {
            runCatching { zipFile?.close() }
        }
    }

    @JvmStatic
    fun buildManifest(
        packSources: List<File>,
        audioReferences: Map<ResourceLocation, Set<TACZAudioReference>>,
    ): TACZAudioManifest {
        val indexes = packSources.mapNotNull { source ->
            runCatching { PackIndex(source) }.getOrNull()
        }
        val soundEntries = audioReferences.entries.toList()
        val results = arrayOfNulls<TACZAudioAssetDescriptor>(soundEntries.size)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val pool = Executors.newFixedThreadPool(threads) { runnable ->
            Thread(runnable, "tacz-audio-probe").apply { isDaemon = true }
        }
        try {
            val futures = soundEntries.mapIndexed { index, (soundId, references) ->
                pool.submit { results[index] = describeSound(indexes, soundId, references) }
            }
            futures.forEach { it.get() }
            val entries = LinkedHashMap<ResourceLocation, TACZAudioAssetDescriptor>()
            soundEntries.forEachIndexed { index, (soundId, _) ->
                results[index]?.let { entries[soundId] = it }
            }
            return TACZAudioManifest(entries)
        } finally {
            pool.shutdown()
            runCatching { pool.awaitTermination(5, TimeUnit.SECONDS) }
            indexes.forEach { it.close() }
        }
    }

    private fun describeSound(
        indexes: List<PackIndex>,
        soundId: ResourceLocation,
        references: Set<TACZAudioReference>,
    ): TACZAudioAssetDescriptor {
        val candidates = candidateAssetLocations(soundId)
        val located = candidates.asSequence()
            .mapNotNull { candidate ->
                val assetPath = "assets/${candidate.namespace}/${candidate.path}"
                indexes.firstNotNullOfOrNull { index -> index.locate(assetPath, candidate) }
            }
            .firstOrNull()

        if (located == null) {
            return TACZAudioAssetDescriptor(
                soundId = soundId,
                assetLocation = null,
                sourcePack = null,
                exists = false,
                byteSize = null,
                probeStatus = TACZAudioProbeStatus.MISSING,
                channels = null,
                sampleRate = null,
                references = references.toList(),
                notes = "No pack asset found for ${candidates.joinToString()}",
            )
        }

        val probe = probeAsset(located)
        return TACZAudioAssetDescriptor(
            soundId = soundId,
            assetLocation = located.assetLocation,
            sourcePack = located.packFile.name,
            exists = true,
            byteSize = located.byteSize,
            probeStatus = probe.status,
            channels = probe.channels,
            sampleRate = probe.sampleRate,
            references = references.toList(),
            notes = probe.notes,
        )
    }

    private fun candidateAssetLocations(soundId: ResourceLocation): List<ResourceLocation> {
        val candidates = LinkedHashSet<ResourceLocation>()
        val path = soundId.path.trimStart('/')

        fun add(pathCandidate: String) {
            candidates.add(ResourceLocation(soundId.namespace, pathCandidate.trimStart('/')))
        }

        when {
            path.lowercase(Locale.ROOT).endsWith(".ogg") -> add(path)
            path.startsWith("tacz_sounds/") || path.startsWith("sounds/") -> add("$path.ogg")
            else -> {
                add("tacz_sounds/$path.ogg")
                add("sounds/$path.ogg")
            }
        }
        return candidates.toList()
    }

    private fun probeAsset(located: LocatedAudioAsset): ProbeResult {
        return try {
            val stream = located.opener()
                ?: return ProbeResult(
                    status = TACZAudioProbeStatus.MISSING,
                    notes = "Located metadata but stream could not be opened",
                )
            stream.use(::probeVorbis)
        } catch (error: Exception) {
            ProbeResult(
                status = TACZAudioProbeStatus.IO_ERROR,
                notes = error.message ?: error.javaClass.simpleName,
            )
        }
    }

    private fun probeVorbis(stream: InputStream): ProbeResult {
        val packet = readFirstOggPacket(stream)
            ?: return ProbeResult(
                status = TACZAudioProbeStatus.INVALID_OGG_CAPTURE,
                notes = "Could not read initial OGG packet",
            )

        if (packet.size < 30) {
            return ProbeResult(
                status = TACZAudioProbeStatus.INVALID_VORBIS_IDENTIFICATION,
                notes = "Vorbis identification packet is too short (${packet.size} bytes)",
            )
        }

        val signature = packet.copyOfRange(1, 7).toString(StandardCharsets.US_ASCII)
        if (packet[0].toInt() != 1 || signature != "vorbis") {
            return ProbeResult(
                status = TACZAudioProbeStatus.INVALID_VORBIS_IDENTIFICATION,
                notes = "Missing Vorbis identification header",
            )
        }

        val channels = packet[11].toInt() and 0xFF
        val sampleRate = readLittleEndianInt(packet, 12)
        if (channels <= 0 || sampleRate <= 0) {
            return ProbeResult(
                status = TACZAudioProbeStatus.INVALID_VORBIS_IDENTIFICATION,
                notes = "Invalid channel/sample-rate header",
            )
        }

        return ProbeResult(
            status = TACZAudioProbeStatus.SUPPORTED_OGG_VORBIS,
            channels = channels,
            sampleRate = sampleRate,
        )
    }

    private fun readFirstOggPacket(stream: InputStream): ByteArray? {
        val packet = ByteArrayOutputStream()
        while (true) {
            val header = readExactly(stream, 27) ?: return null
            if (header[0] != 'O'.code.toByte() || header[1] != 'g'.code.toByte() || header[2] != 'g'.code.toByte() || header[3] != 'S'.code.toByte()) {
                return null
            }

            val pageSegments = header[26].toInt() and 0xFF
            val segmentTable = readExactly(stream, pageSegments) ?: return null
            val bodyLength = segmentTable.sumOf { it.toInt() and 0xFF }
            val body = readExactly(stream, bodyLength) ?: return null

            var offset = 0
            for (segmentSizeByte in segmentTable) {
                val segmentSize = segmentSizeByte.toInt() and 0xFF
                packet.write(body, offset, segmentSize)
                offset += segmentSize
                if (segmentSize < 0xFF) {
                    return packet.toByteArray()
                }
            }
        }
    }

    private fun readExactly(stream: InputStream, length: Int): ByteArray? {
        val buffer = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = stream.read(buffer, offset, length - offset)
            if (read < 0) {
                return null
            }
            offset += read
        }
        return buffer
    }

    private fun readLittleEndianInt(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }
}