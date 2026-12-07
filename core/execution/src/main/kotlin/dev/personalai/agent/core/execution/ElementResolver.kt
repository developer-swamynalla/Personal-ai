package dev.personalai.agent.core.execution

import dev.personalai.agent.core.model.ElementSelector
import dev.personalai.agent.core.model.ScreenSnapshot
import dev.personalai.agent.core.model.UiElement
import java.text.Normalizer

/** Finds the element an [ElementSelector] refers to in a snapshot. Never guesses between equals. */
class ElementResolver {

    sealed interface Result {
        data class Found(val element: UiElement) : Result
        data class NotFound(val reason: String) : Result
    }

    fun resolve(selector: ElementSelector, screen: ScreenSnapshot, wantEditable: Boolean = false): Result {
        selector.elementId?.let { id ->
            val el = screen.findById(id) ?: return Result.NotFound("Element $id is not on the current screen.")
            return Result.Found(el)
        }
        val candidates = screen.elements.filter { it.enabled && (!wantEditable || it.editable) }

        selector.viewId?.let { vid ->
            pickUnique(candidates.filter { it.viewId == vid || it.viewId?.substringAfterLast('/') == vid }, "id \"$vid\"")
                ?.let { return it }
        }
        val wanted = selector.text ?: selector.contentDescription
            ?: return Result.NotFound("No element was specified.")
        val key = norm(wanted)

        // 1) exact label match, 2) label starts with, 3) label contains. Prefer actionable elements.
        val labelled = candidates.map { it to listOfNotNull(it.text, it.contentDescription, it.hint).map(::norm) }
        for (match in listOf<(String) -> Boolean>({ it == key }, { it.startsWith(key) }, { it.contains(key) })) {
            val hits = labelled.filter { (_, labels) -> labels.any(match) }.map { it.first }
            if (hits.isEmpty()) continue
            val actionable = hits.filter { it.clickable || it.editable }
            return pickUnique(actionable.ifEmpty { hits }, "\"$wanted\"")
                ?: Result.NotFound("More than one element matches \"$wanted\"; the agent won't guess.")
        }
        return Result.NotFound("\"$wanted\" is not on the current screen.")
    }

    private fun pickUnique(list: List<UiElement>, what: String): Result? = when {
        list.size == 1 -> Result.Found(list.single())
        list.isEmpty() -> null
        // Several identical-looking matches: only accept if they are nested (same target).
        list.all { a -> list.all { b -> a.id.startsWith(b.id) || b.id.startsWith(a.id) } } ->
            Result.Found(list.maxBy { it.id.length })
        else -> null
    }

    companion object {
        /** Case, width and accent-insensitive comparison form. */
        fun norm(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().replace(Regex("\\s+"), " ").trim()
    }
}
