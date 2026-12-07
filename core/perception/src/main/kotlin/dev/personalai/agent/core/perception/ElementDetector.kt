package dev.personalai.agent.core.perception

import dev.personalai.agent.core.model.ElementType

/** Classifies a node into an [ElementType] from its class name and capabilities. */
class ElementDetector {

    fun classify(node: NodeView): ElementType {
        val cls = node.className.orEmpty()
        val simple = cls.substringAfterLast('.')
        return when {
            node.isEditable || simple.endsWith("EditText") || simple == "AutoCompleteTextView" -> ElementType.TEXT_FIELD
            simple.contains("Switch") || simple == "ToggleButton" -> ElementType.SWITCH
            simple.contains("CheckBox") || simple == "CheckedTextView" -> ElementType.CHECKBOX
            simple.contains("RadioButton") -> ElementType.CHECKBOX
            simple.endsWith("Button") || simple == "Chip" -> ElementType.BUTTON
            simple.contains("Tab") && node.isClickable -> ElementType.TAB
            simple.contains("Menu") -> ElementType.MENU
            simple in LIST_CLASSES || (node.isScrollable && node.childCount > 0) -> ElementType.LIST
            simple.contains("Image") -> if (node.isClickable) ElementType.BUTTON else ElementType.IMAGE
            simple.endsWith("TextView") || simple == "Text" -> if (node.isClickable) ElementType.BUTTON else ElementType.TEXT
            node.isClickable -> ElementType.BUTTON
            node.childCount > 0 -> ElementType.CONTAINER
            !node.text.isNullOrBlank() -> ElementType.TEXT
            else -> ElementType.OTHER
        }
    }

    private companion object {
        val LIST_CLASSES = setOf(
            "RecyclerView", "ListView", "GridView", "ScrollView", "HorizontalScrollView",
            "NestedScrollView", "ViewPager", "ViewPager2", "LazyColumn", "LazyRow",
        )
    }
}
