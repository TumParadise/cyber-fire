package com.cyberfile.app.domain.model

import java.io.IOException

enum class ShizukuError {
    /** Service not running or permission not granted. */
    NOT_READY,
    /** Shizuku is ready but the folder could not be listed. */
    FAILED
}

class ShizukuException(
    val error: ShizukuError,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)
