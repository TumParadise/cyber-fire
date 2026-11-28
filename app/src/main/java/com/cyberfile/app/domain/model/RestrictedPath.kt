package com.cyberfile.app.domain.model

/** True for Android/data and Android/obb (and below), which Android blocks even with all files access. */
fun isSystemRestrictedPath(path: String, rootPath: String): Boolean {
    if (!path.startsWith("$rootPath/")) return false
    val parts = path.removePrefix("$rootPath/").split('/')
    return parts.size >= 2 &&
        parts[0].equals("Android", ignoreCase = true) &&
        (parts[1].equals("data", ignoreCase = true) || parts[1].equals("obb", ignoreCase = true))
}
