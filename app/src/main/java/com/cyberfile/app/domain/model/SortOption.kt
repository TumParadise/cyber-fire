package com.cyberfile.app.domain.model

enum class SortKey { NAME, DATE, SIZE, TYPE }

data class SortOption(val key: SortKey = SortKey.NAME, val ascending: Boolean = true)

/** Folders are always listed first; name is the tie-breaker. */
fun List<FileItem>.sortedBy(option: SortOption): List<FileItem> {
    val byName = compareBy<FileItem> { it.name.lowercase() }.thenBy { it.name }
    val primary: Comparator<FileItem> = when (option.key) {
        SortKey.NAME -> byName
        SortKey.DATE -> compareBy { it.lastModified }
        SortKey.SIZE -> compareBy { it.sizeBytes }
        SortKey.TYPE -> compareBy {
            if (it.isDirectory) "" else it.name.substringAfterLast('.', "").lowercase()
        }
    }
    val directed = if (option.ascending) primary else primary.reversed()
    return sortedWith(
        compareByDescending<FileItem> { it.isDirectory }.then(directed).then(byName)
    )
}
