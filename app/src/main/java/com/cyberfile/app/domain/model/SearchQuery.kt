package com.cyberfile.app.domain.model

/**
 * What to look for. Every filled-in field must match (AND).
 *
 * Folders only take part in the name search: any other filter (extension, category, size, date)
 * describes a file, so it leaves folders out.
 */
data class SearchQuery(
    val text: String = "",
    /** Lower-case, without dots. Empty = any. */
    val extensions: Set<String> = emptySet(),
    val category: FileCategory? = null,
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    /** Epoch millis; files modified before this are left out. */
    val modifiedAfter: Long? = null,
    /** Leave folders out even when nothing else is filtered (recent files, categories). */
    val filesOnly: Boolean = false
) {
    private val words: List<String> = text.lowercase().split(' ').filter { it.isNotBlank() }

    private val hasFileOnlyFilter: Boolean
        get() = filesOnly || extensions.isNotEmpty() || category != null ||
            minSizeBytes != null || maxSizeBytes != null || modifiedAfter != null

    /** True when nothing would be filtered, i.e. every entry matches. */
    val isEmpty: Boolean get() = words.isEmpty() && !hasFileOnlyFilter

    fun matches(item: FileItem): Boolean {
        if (words.isNotEmpty()) {
            val name = item.name.lowercase()
            if (!words.all { it in name }) return false
        }
        if (item.isDirectory) return !hasFileOnlyFilter
        if (extensions.isNotEmpty() && extensionOf(item.name) !in extensions) return false
        if (category != null && categoryOf(item.name) != category) return false
        if (minSizeBytes != null && item.sizeBytes < minSizeBytes) return false
        if (maxSizeBytes != null && item.sizeBytes > maxSizeBytes) return false
        if (modifiedAfter != null && item.lastModified < modifiedAfter) return false
        return true
    }
}

/** "pdf, .MP4;jpg" -> {pdf, mp4, jpg}. */
fun parseExtensions(input: String): Set<String> =
    input.split(',', ';', ' ')
        .map { it.trim().trimStart('.').lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()
