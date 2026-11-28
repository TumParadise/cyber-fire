package com.cyberfile.app.domain.model

/** Outcome of a search or listing scan. */
data class SearchOutcome(
    val items: List<FileItem>,
    /** More matches existed than the limit allowed. */
    val truncated: Boolean,
    /** Folders that could not be read and were skipped. */
    val skippedFolders: Int
)

data class CategoryStat(val category: FileCategory, val count: Int, val bytes: Long)

data class StorageAnalysis(
    val totalFiles: Int,
    val totalBytes: Long,
    /** Only categories that have files, biggest first. */
    val categories: List<CategoryStat>,
    /** Biggest files first. */
    val largest: List<FileItem>,
    /** Files big enough to be worth comparing for duplicates (see the scanner's minimum size). */
    val duplicateCandidates: List<FileItem>,
    val skippedFolders: Int
)

/** Files with identical size and identical content. Never deleted automatically. */
data class DuplicateGroup(val sizeBytes: Long, val files: List<FileItem>) {
    /** Space that would be freed by keeping just one copy. */
    val wastedBytes: Long get() = sizeBytes * (files.size - 1)
}
