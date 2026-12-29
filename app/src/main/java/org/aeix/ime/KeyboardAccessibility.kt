package org.aeix.ime

import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityEvent
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import kotlin.math.ceil
import kotlin.math.floor

internal class KeyboardAccessibility(
    private val keyboard: View,
    private val available: () -> Boolean,
    private val description: (KeySpec) -> String,
    private val longClickDescription: (KeySpec) -> String?,
    private val alternates: (KeySpec) -> List<String>,
    private val activate: (KeySpec, Int, Int?) -> Boolean,
    private val canScroll: (Int) -> Boolean,
    private val scroll: (Int) -> Boolean
) : ExploreByTouchHelper(keyboard) {
    private var nextId = 1
    private val ids = mutableMapOf<KeySpec, Int>()
    private var keys = linkedMapOf<Int, KeyCell>()
    private val alternateActions = listOf(
        R.id.keyboard_alternate_1, R.id.keyboard_alternate_2, R.id.keyboard_alternate_3,
        R.id.keyboard_alternate_4, R.id.keyboard_alternate_5, R.id.keyboard_alternate_6,
        R.id.keyboard_alternate_7, R.id.keyboard_alternate_8, R.id.keyboard_alternate_9,
        R.id.keyboard_alternate_10
    )

    fun updateKeys(cells: List<KeyCell>, resetIds: Boolean = false) {
        if (resetIds) {
            clearFocus()
            ids.clear()
        }
        keys = linkedMapOf<Int, KeyCell>().apply {
            cells.filter { it.key.label.isNotEmpty() && it.visibleWidth > 0f && it.visibleHeight > 0f }
                .forEach { cell -> put(ids.getOrPut(cell.key) { nextId++ }, cell) }
        }
        invalidateKeys()
    }

    fun invalidateKeys() {
        if (!available() || accessibilityFocusedVirtualViewId !in keys) clearFocus()
        invalidateRoot()
    }

    private fun clearFocus() {
        val focused = accessibilityFocusedVirtualViewId
        if (focused != INVALID_ID) getAccessibilityNodeProvider(keyboard)?.performAction(
            focused, AccessibilityNodeInfoCompat.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null)
    }

    override fun getVirtualViewAt(x: Float, y: Float): Int {
        if (!available()) return INVALID_ID
        return keys.entries.lastOrNull { it.value.contains(x, y) }?.key ?: INVALID_ID
    }

    override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
        if (available()) virtualViewIds.addAll(keys.entries.sortedWith(
            compareBy({ it.value.visibleTop }, { it.value.visibleLeft })).map { it.key })
    }

    override fun onPopulateNodeForVirtualView(virtualViewId: Int, node: AccessibilityNodeInfoCompat) {
        val cell = keys[virtualViewId]
        node.className = "android.widget.Button"
        if (cell == null || !available()) {
            node.contentDescription = "按键不可用"
            node.isEnabled = false
            node.isFocusable = false
            node.setBoundsInParent(Rect())
            node.setBoundsInScreen(Rect())
            return
        }
        node.contentDescription = description(cell.key)
        node.isEnabled = true
        node.isFocusable = true
        node.isClickable = true
        node.isTextEntryKey = cell.key.action !in setOf(
            KeyAction.SHIFT, KeyAction.LANGUAGE, KeyAction.SYMBOLS, KeyAction.ALPHABET, KeyAction.SYMBOL_CATEGORY)
        node.setBoundsInParent(Rect(
            floor(cell.visibleLeft.toDouble()).toInt(), floor(cell.visibleTop.toDouble()).toInt(),
            ceil(cell.visibleRight.toDouble()).toInt(), ceil(cell.visibleBottom.toDouble()).toInt()))
        node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK)
        longClickDescription(cell.key)?.let { label ->
            node.isLongClickable = true
            node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                AccessibilityNodeInfoCompat.ACTION_LONG_CLICK, label))
        }
        alternates(cell.key).take(alternateActions.size).forEachIndexed { index, text ->
            node.addAction(AccessibilityNodeInfoCompat.AccessibilityActionCompat(
                alternateActions[index], "输入${KeyboardAccessibilityLabels.text(text)}"))
        }
    }

    override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
        if (!available()) return false
        val key = keys[virtualViewId]?.key ?: return false
        val alternate = alternateActions.indexOf(action).takeIf { it >= 0 }
        if (action != AccessibilityNodeInfoCompat.ACTION_CLICK &&
            action != AccessibilityNodeInfoCompat.ACTION_LONG_CLICK && alternate == null) return false
        if (action == AccessibilityNodeInfoCompat.ACTION_LONG_CLICK && longClickDescription(key) == null) return false
        if (alternate != null && alternate !in alternates(key).indices) return false
        if (!activate(key, action, alternate)) return false
        if (virtualViewId in keys) sendEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_CLICKED)
        return true
    }

    override fun onPopulateNodeForHost(node: AccessibilityNodeInfoCompat) {
        node.isScrollable = available() && (canScroll(-1) || canScroll(1))
        if (available() && canScroll(-1)) node.addAction(
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD)
        if (available() && canScroll(1)) node.addAction(
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD)
    }

    override fun performAccessibilityAction(host: View, action: Int, arguments: Bundle?): Boolean {
        val direction = when (action) {
            AccessibilityNodeInfoCompat.ACTION_SCROLL_FORWARD -> 1
            AccessibilityNodeInfoCompat.ACTION_SCROLL_BACKWARD -> -1
            else -> return super.performAccessibilityAction(host, action, arguments)
        }
        return available() && canScroll(direction) && scroll(direction)
    }
}
