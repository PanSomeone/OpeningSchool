package com.openschedule.feature.settings

import androidx.lifecycle.ViewModel
import com.openschedule.core.data.SettingsStore
import com.openschedule.core.model.AppSettings
import com.openschedule.core.model.MAX_NAV_SLOTS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsViewModel(
    private val settingsStore: SettingsStore,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsStore.settings

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        settingsStore.update(transform)
    }

    fun moveNav(id: String, direction: Int) {
        settingsStore.update { current ->
            val ordered = current.nav.sortedBy { it.order }.toMutableList()
            val from = ordered.indexOfFirst { it.id == id }
            val to = from + direction
            if (from < 0 || to !in ordered.indices) return@update current
            val item = ordered.removeAt(from)
            ordered.add(to, item)
            current.copy(nav = ordered.mapIndexed { i, slot -> slot.copy(order = i) })
        }
    }

    fun reorderNav(orderedIds: List<String>) {
        if (orderedIds.isEmpty()) return
        settingsStore.update { current ->
            val byId = current.nav.associateBy { it.id }
            val placed = orderedIds.mapNotNull { byId[it] }
            val placedIds = placed.mapTo(mutableSetOf()) { it.id }
            val remaining = current.nav
                .filterNot { it.id in placedIds }
                .sortedBy { it.order }
            val reordered = (placed + remaining).mapIndexed { index, slot ->
                slot.copy(order = index)
            }
            if (reordered == current.nav) current else current.copy(nav = reordered)
        }
    }

    fun setNavVisible(id: String, visible: Boolean, hiddenIds: Set<String> = emptySet()) {
        if (id == "settings" && !visible) {
            _message.value = "设置必须保留在导航栏"
            return
        }
        val current = settingsStore.settings.value
        val visibleNow = current.nav.count { it.visible && it.id !in hiddenIds }
        if (visible && visibleNow >= MAX_NAV_SLOTS) {
            _message.value = "底部导航最多 $MAX_NAV_SLOTS 个"
            return
        }
        settingsStore.update { state ->
            // A hidden last item would leave the user with no way back here.
            if (!visible && state.nav.count { it.visible && it.id !in hiddenIds } <= 1) {
                return@update state
            }
            state.copy(nav = state.nav.map { if (it.id == id) it.copy(visible = visible) else it })
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun setNavIcon(id: String, iconKey: String) {
        settingsStore.update { current ->
            current.copy(nav = current.nav.map { if (it.id == id) it.copy(iconKey = iconKey) else it })
        }
    }

    fun setNavLabel(id: String, label: String) {
        val trimmed = label.trim()
        if (trimmed.isBlank()) return
        settingsStore.update { current ->
            current.copy(nav = current.nav.map { if (it.id == id) it.copy(label = trimmed) else it })
        }
    }
}
