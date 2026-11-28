package com.cyberfile.app.domain.model

import java.util.UUID

/**
 * One open tab in the multi-tab file explorer.
 * Each tab keeps its own folder history so switching tabs preserves
 * where the user was browsing. Immutable so it can live inside UI state.
 */
data class TabModel(
    val id: String = UUID.randomUUID().toString(),
    val backStack: List<String>
) {
    val currentPath: String get() = backStack.last()
}
