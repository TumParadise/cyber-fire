package com.cyberfile.app.domain.model

data class StorageInfo(
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long
) {
    val usedPercent: Int
        get() = if (totalBytes == 0L) 0 else ((usedBytes * 100) / totalBytes).toInt()
}
