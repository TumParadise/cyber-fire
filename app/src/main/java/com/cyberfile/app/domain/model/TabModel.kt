package com.cyberfile.app.domain.model

import java.util.UUID

/**
 * One open tab in the multi-tab file explorer.
 * Each tab keeps its own location history so direct paths and SAF document URIs
 * can use the same navigation model.
 */
data class TabModel(
    val id: String = UUID.randomUUID().toString(),
    val backStack: List<FileLocation>
) {
    val currentLocation: FileLocation get() = backStack.last()
    val currentPath: String get() = currentLocation.value
}
