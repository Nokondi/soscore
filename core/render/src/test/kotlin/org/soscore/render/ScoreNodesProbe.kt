package org.soscore.render

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeProvider
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat

/** The score's accessibility nodes as assistive technology sees them, found under [root]. */
internal class ScoreNodesProbe(root: View) {
    private val view: ScoreNodesView = checkNotNull(find(root)) { "No score nodes view under $root" }
    private val provider: AccessibilityNodeProvider = checkNotNull(view.accessibilityNodeProvider)

    /** Every node, in reading order, with its id. */
    fun all(): List<Pair<Int, AccessibilityNodeInfoCompat>> = view.nodes.ids().map { it to info(it) }

    private fun info(id: Int) = AccessibilityNodeInfoCompat.wrap(checkNotNull(provider.createAccessibilityNodeInfo(id)))

    /** Each node's id with the id of the node it says it's read after (null for the first). */
    fun links(): List<Pair<Int, Int?>> = view.nodes.ids().map { it to view.nodes.before(it) }

    /** The last [count] nodes' descriptions, in reading order. */
    fun lastDescriptions(count: Int): List<String> =
        view.nodes.ids().takeLast(count).map { info(it).contentDescription.toString() }

    /** How many nodes there are. */
    fun count(): Int = view.nodes.ids().size

    /** The descriptions read, in reading order. */
    fun descriptions(): List<String> = all().map { it.second.contentDescription.toString() }

    /** The node read as [description] (as spoken, so "A 4" has its invisible space). */
    fun node(description: String): Pair<Int, AccessibilityNodeInfoCompat> =
        all().single { it.second.contentDescription.toString() == description }

    /** The custom actions' labels on [node]. */
    fun customActions(node: AccessibilityNodeInfoCompat): List<String> = node.actionList
        .filter { it.label != null }
        .filter {
            it.id != AccessibilityNodeInfoCompat.ACTION_CLICK &&
                it.id != AccessibilityNodeInfoCompat.ACTION_LONG_CLICK
        }
        .map { it.label.toString() }

    /** Performs the action [action] (an id) on node [id], as assistive technology would. */
    fun perform(id: Int, action: Int): Boolean = provider.performAction(id, action, null)

    /** Performs the custom action labelled [label] on node [id]. */
    fun perform(id: Int, label: String): Boolean {
        val node = info(id)
        return perform(id, node.actionList.single { it.label?.toString() == label }.id)
    }

    private fun find(v: View): ScoreNodesView? = when (v) {
        is ScoreNodesView -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
        else -> null
    }
}
