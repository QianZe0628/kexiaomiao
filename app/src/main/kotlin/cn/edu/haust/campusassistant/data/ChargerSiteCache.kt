package cn.edu.haust.campusassistant.data

import android.util.AtomicFile
import cn.edu.haust.campusassistant.core.network.recoverable
import cn.edu.haust.scraper.chargers.ChargerCore
import cn.edu.haust.scraper.chargers.ChargerSiteDetailResponse
import java.io.File
import java.util.UUID

/** Small, replaceable cache of public site responses. No requests, location, headers or subscription data. */
internal class ChargerSiteCache(private val folder: File) {
    private fun file(provider: String, rawName: String): File {
        val key = UUID.nameUUIDFromBytes("${provider.length}:$provider$rawName".toByteArray())
        return File(folder, "$key.json")
    }

    @Synchronized
    fun read(provider: String, rawName: String): ChargerSiteDetailResponse? = recoverable {
        val target = file(provider, rawName)
        if (!target.isFile || target.length() !in 1..LIMIT) return null
        ChargerCore.parseSiteDetailJson(AtomicFile(target).readFully().toString(Charsets.UTF_8))
    }.getOrNull()

    @Synchronized
    fun write(provider: String, rawName: String, data: ChargerSiteDetailResponse) {
        recoverable {
            // Cache the typed fields only, ignoring unrelated response attributes.
            val bytes = kotlinx.serialization.json.Json.encodeToString(ChargerSiteDetailResponse.serializer(), data).toByteArray()
            if (bytes.size.toLong() > LIMIT) return
            if (!folder.isDirectory && !folder.mkdirs()) return
            val target = file(provider, rawName)
            val atomic = AtomicFile(target)
            val out = atomic.startWrite()
            try {
                out.write(bytes)
                atomic.finishWrite(out)
            } catch (error: Throwable) {
                atomic.failWrite(out)
                throw error
            }
            folder.listFiles().orEmpty().filter { it != target && it.extension == "json" }
                .sortedByDescending { it.lastModified() }.drop(11).forEach { it.delete() }
        }
    }

    private companion object {
        const val LIMIT = 512L * 1024
    }
}
