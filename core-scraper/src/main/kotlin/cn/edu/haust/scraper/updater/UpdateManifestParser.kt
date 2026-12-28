package cn.edu.haust.scraper.updater

import java.text.Collator
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

@Serializable
data class UpdateManifest(
    val schemaVersion: Int = 1,
    val versionName: String,
    val versionCode: Int,
    val releaseNotes: String = "",
    val apkUrl: String,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val mirrors: List<String> = emptyList(),
    val forceUpdate: Boolean = false,
)

data class UpdateChannels(val stable: UpdateManifest?, val beta: UpdateManifest?)

object UpdateManifestParser {
    const val DEFAULT_REPO = "asweopqvcbmbko-cmyk/kexiaomiao"
    const val MANIFEST_BRANCH = "main"
    const val MANIFEST_FILE = "update-manifest.json"

    private val githubMirrorPrefixes = listOf(
        "https://edgeone.gh-proxy.com/",
        "https://gh-proxy.com/",
        "https://ghfast.top/",
    )
    private val githubApk = Regex(
        """^https://(?:github\.com|objects\.githubusercontent\.com|release-assets\.githubusercontent\.com)/""",
        RegexOption.IGNORE_CASE,
    )
    private val semver = Regex("""^([0-9]+)\.([0-9]+)\.([0-9]+)(?:-([0-9A-Za-z.-]+))?""")
    private val digits = Regex("[0-9]+")

    fun buildManifestUrls(repo: String = DEFAULT_REPO, branch: String = MANIFEST_BRANCH): List<String> {
        val rawGithub = "https://raw.githubusercontent.com/$repo/$branch/$MANIFEST_FILE?t=${System.currentTimeMillis()}"
        val jsDelivr = "https://cdn.jsdelivr.net/gh/$repo@$branch/$MANIFEST_FILE"
        return githubMirrorPrefixes.map { it + rawGithub } + listOf(rawGithub, jsDelivr)
    }

    fun buildApkDownloadUrls(apkUrl: String, extraMirrors: List<String> = emptyList()): List<String> {
        val clean = apkUrl.trimLegacy()
        if (!clean.startsWith("https://")) return emptyList()
        return buildSet {
            for (mirror in extraMirrors) {
                val url = mirror.trimLegacy()
                if (url.startsWith("https://")) add(url)
            }
            if (githubApk.containsMatchIn(clean)) {
                for (prefix in githubMirrorPrefixes) add(prefix + clean)
            }
            add(clean)
        }.toList()
    }

    fun parseManifest(rawJson: String): UpdateManifest? = parseChannels(rawJson)?.stable

    fun parseChannels(rawJson: String): UpdateChannels? {
        val root = try {
            Json.parseToJsonElement(rawJson) as? JsonObject ?: return null
        } catch (_: SerializationException) {
            return null
        }
        val schemaVersion = (root["schemaVersion"] as? JsonPrimitive)?.intOrNull ?: 1
        if ("stable" !in root && "beta" !in root) return UpdateChannels(parseRelease(root, schemaVersion), null)
        return UpdateChannels(
            (root["stable"] as? JsonObject)?.let { parseRelease(it, schemaVersion) },
            (root["beta"] as? JsonObject)?.let { parseRelease(it, schemaVersion) },
        )
    }

    private fun parseRelease(release: JsonObject, schemaVersion: Int): UpdateManifest? {
        val versionName = release["versionName"].stringValue() ?: return null
        val versionCode = (release["versionCode"] as? JsonPrimitive)?.intOrNull ?: return null
        val apkUrl = release["apkUrl"].stringValue()?.takeIf { it.isNotEmpty() } ?: return null
        return UpdateManifest(
            schemaVersion = schemaVersion,
            versionName = versionName,
            versionCode = versionCode,
            releaseNotes = (release["releaseNotes"].stringValue() ?: release["notes"].stringValue()).orEmpty(),
            apkUrl = apkUrl,
            sha256 = release["sha256"].stringValue().orEmpty(),
            sizeBytes = (release["sizeBytes"] as? JsonPrimitive)?.longOrNull
                ?: (release["size"] as? JsonPrimitive)?.longOrNull ?: 0L,
            mirrors = (release["mirrors"] as? JsonArray)?.mapNotNull { it.stringValue() }.orEmpty(),
            forceUpdate = release["forceUpdate"] == JsonPrimitive(true),
        )
    }

    fun isNewer(manifest: UpdateManifest, currentVersionCode: Int, currentVersionName: String): Boolean {
        val diff = compareSemver(manifest.versionName, currentVersionName)
        return if (diff == 0) manifest.versionCode > currentVersionCode else diff > 0
    }

    private data class Semver(val core: List<Double>, val prerelease: List<String>)

    private fun parseSemver(version: String): Semver? {
        val trimmed = version.trimLegacy()
        val clean = if (trimmed.startsWith('v', ignoreCase = true)) trimmed.drop(1) else trimmed
        val match = semver.find(clean) ?: return null
        val (major, minor, patch, pre) = match.destructured
        return Semver(
            core = listOf(major.toDouble(), minor.toDouble(), patch.toDouble()),
            prerelease = if (pre.isEmpty()) emptyList() else pre.lowercase().split('.'),
        )
    }

    private fun compareSemver(candidate: String, current: String): Int {
        val left = parseSemver(candidate)
        val right = parseSemver(current)
        if (left == null || right == null) return Collator.getInstance().compare(candidate, current)
        for (index in left.core.indices) {
            val diff = left.core[index].compareTo(right.core[index])
            if (diff != 0) return diff
        }
        if (left.prerelease.isEmpty() || right.prerelease.isEmpty()) {
            return left.prerelease.isEmpty().compareTo(right.prerelease.isEmpty())
        }
        for (index in 0 until minOf(left.prerelease.size, right.prerelease.size)) {
            val diff = comparePrereleasePart(left.prerelease[index], right.prerelease[index])
            if (diff != 0) return diff
        }
        return left.prerelease.size.compareTo(right.prerelease.size)
    }

    private fun comparePrereleasePart(left: String, right: String): Int {
        val leftNumber = left.takeIf(digits::matches)?.toDouble()
        val rightNumber = right.takeIf(digits::matches)?.toDouble()
        return when {
            leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
            leftNumber != null -> -1
            rightNumber != null -> 1
            else -> left.compareTo(right)
        }
    }

    private fun JsonElement?.stringValue(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun String.trimLegacy(): String = trim { char ->
        char in '\u0009'..'\u000D' || char in '\u2000'..'\u200A' ||
            char in " \u00A0\u1680\u2028\u2029\u202F\u205F\u3000\uFEFF"
    }
}
