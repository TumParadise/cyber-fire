package com.cyberfile.app.domain.model

enum class TransferMode { COPY, MOVE }

/** What to do when the destination already has an entry with the same name. Nothing is ever overwritten. */
enum class ConflictPolicy { SKIP, KEEP_BOTH }

enum class FileErrorReason {
    SOURCE_MISSING,
    DESTINATION_MISSING,
    INTO_ITSELF,
    ALREADY_EXISTS,
    INVALID_NAME,
    /** The copy is complete, but (part of) the original could not be removed. */
    SOURCE_NOT_REMOVED,
    UNSUPPORTED,
    /** The archive wants to write outside its own folder (absolute path or ".."). Nothing was written. */
    UNSAFE_ARCHIVE,
    /** Not a readable ZIP, damaged, or password protected (passwords are not supported). */
    CORRUPT_ARCHIVE,
    NOT_ENOUGH_SPACE,
    /** Shizuku is not running or the app has no permission. */
    SHIZUKU_NOT_READY,
    IO
}

data class FileFailure(val name: String, val reason: FileErrorReason)

data class OperationResult(
    val succeeded: Int = 0,
    val skipped: Int = 0,
    val failures: List<FileFailure> = emptyList()
)

class FileOpException(val reason: FileErrorReason, val itemName: String) :
    java.io.IOException("$reason: $itemName")

/** Result of extracting one archive. [failure] is set when nothing was extracted. */
data class ExtractResult(
    /** The new folder holding the contents; null on failure. */
    val folderPath: String? = null,
    val files: Int = 0,
    /** Entries ignored because the archive lists the same path twice (first one wins). */
    val skipped: Int = 0,
    val failure: FileFailure? = null
)
