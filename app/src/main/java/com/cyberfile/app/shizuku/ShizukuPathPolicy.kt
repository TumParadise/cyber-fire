package com.cyberfile.app.shizuku

private val ALLOWED = Regex("/storage/emulated/\\d+/Android/(data|obb)(/.*)?", RegexOption.DOT_MATCHES_ALL)

/**
 * The privileged service only reads inside Android/data and Android/obb.
 * Pass a canonical path, so ".." and symlinks are already resolved.
 */
fun isAllowedShizukuPath(canonicalPath: String): Boolean = ALLOWED.matches(canonicalPath)
