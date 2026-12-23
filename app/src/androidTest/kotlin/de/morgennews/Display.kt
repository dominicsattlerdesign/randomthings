package de.morgennews

import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry

/** Liest und bedient, was gerade auf dem Bildschirm zu sehen ist, auch außerhalb der App. */
class Display {
    private val screen = InstrumentationRegistry.getInstrumentation().uiAutomation

    /** Während die Leiste rollt, kann ein eben gefundener Reiter schon veraltet sein. Dann wird er neu gesucht. */
    fun click(text: String) {
        repeat(20) { attempt ->
            var node: AccessibilityNodeInfo? = find(text, exact = true)
            while (node != null && !node.isClickable && !node.isSelected) node = node.parent
            // Auf langsamen Geräten kommt die Bestätigung eines Tipps manchmal zu spät. Dann ist der Reiter schon gewählt.
            if (node?.isSelected == true) return
            if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
            android.util.Log.i("StartProbe", "„$text“ Versuch ${attempt + 1}: antippbar=${node != null}")
            Thread.sleep(500)
        }
        throw AssertionError("„$text“ lässt sich nicht antippen. Sichtbar:\n${screen.rootInActiveWindow?.outline()}")
    }

    /** Ob ein Text gerade zu sehen ist, ohne darauf zu warten. */
    fun shows(text: String): Boolean {
        screen.serviceInfo = screen.serviceInfo
        return screen.rootInActiveWindow?.search { text in it } != null
    }

    fun scrollDown() {
        fun AccessibilityNodeInfo.list(): AccessibilityNodeInfo? =
            if (isScrollable && AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD in actionList) this else (0 until childCount).firstNotNullOfOrNull { getChild(it)?.list() }
        screen.serviceInfo = screen.serviceInfo
        screen.rootInActiveWindow?.list()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        Thread.sleep(1_000)
    }

    fun waitGone(text: String) {
        val end = System.currentTimeMillis() + 60_000
        while (true) {
            screen.serviceInfo = screen.serviceInfo
            if (screen.rootInActiveWindow?.search { text in it } == null) return
            check(System.currentTimeMillis() < end) { "„$text“ ist noch zu sehen" }
            Thread.sleep(500)
        }
    }

    fun find(text: String, exact: Boolean = false): AccessibilityNodeInfo {
        val end = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < end) {
            screen.serviceInfo = screen.serviceInfo // verwirft die zwischengespeicherte Oberfläche
            screen.rootInActiveWindow?.search { shown -> if (exact) shown == text else text in shown }?.let { return it }
            Thread.sleep(500)
        }
        throw AssertionError("„$text“ ist nicht zu sehen. Sichtbar:\n${screen.rootInActiveWindow?.outline()}")
    }

    private fun AccessibilityNodeInfo.outline(depth: Int = 0): String =
        "  ".repeat(depth) + "${text ?: "-"} antippbar=$isClickable gewählt=$isSelected\n" + (0 until childCount).joinToString("") { getChild(it)?.outline(depth + 1).orEmpty() }

    /** Androids eigene Textsuche findet in Compose nichts. */
    private fun AccessibilityNodeInfo.search(matches: (String) -> Boolean): AccessibilityNodeInfo? =
        if (text?.let { matches(it.toString()) } == true) this else (0 until childCount).firstNotNullOfOrNull { getChild(it)?.search(matches) }
}
