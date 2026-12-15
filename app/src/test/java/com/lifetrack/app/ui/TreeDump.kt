package com.lifetrack.app.ui

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performScrollToNode

/** All visible texts on screen, for debugging failed waits. */
fun ComposeTestRule.dumpTexts(): String {
    fun walk(n: SemanticsNode): List<String> =
        (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList()) + n.children.flatMap { walk(it) }
    return onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { walk(it) }.joinToString(" | ")
}

/** Waits for [text] to appear, scrolling the main list to it when it is below the fold (LazyColumn only composes visible items). */
fun ComposeTestRule.waitForScrolling(text: String, timeoutMs: Long = 6_000, substring: Boolean = true) {
    try {
        waitUntil(timeoutMs) {
            if (onAllNodes(androidx.compose.ui.test.hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()) true
            else {
                runCatching {
                    onAllNodes(androidx.compose.ui.test.hasScrollAction()).fetchSemanticsNodes().indices.forEach { i ->
                        runCatching { onAllNodes(androidx.compose.ui.test.hasScrollAction())[i].performScrollToNode(androidx.compose.ui.test.hasText(text, substring = substring)) }
                    }
                }
                onAllNodes(androidx.compose.ui.test.hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()
            }
        }
    } catch (e: Throwable) {
        println("SCREEN while waiting for '$text': " + dumpTexts()); throw e
    }
}

/** Grants POST_NOTIFICATIONS before the activity starts (as a user who tapped Allow would have). */
class GrantNotificationsRule : org.junit.rules.TestRule {
    override fun apply(base: org.junit.runners.model.Statement, description: org.junit.runner.Description) = object : org.junit.runners.model.Statement() {
        override fun evaluate() {
            org.robolectric.Shadows.shadowOf(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>())
                .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            base.evaluate()
        }
    }
}
