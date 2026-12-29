package cn.edu.haust.campusassistant.core.designsystem

/** Some feeds lack unique IDs. Keep the ordinary identity and number only equal occurrences. */
internal inline fun <T> List<T>.itemKeys(prefix: String, id: (T) -> String): List<String> {
    val seen = HashMap<String, Int>(size)
    return map { row ->
        val raw = id(row)
        val n = seen[raw] ?: 0
        seen[raw] = n + 1
        "$prefix:$n:$raw"
    }
}
