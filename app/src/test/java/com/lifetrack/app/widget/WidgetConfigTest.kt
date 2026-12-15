package com.lifetrack.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.lifetrack.app.LifeTrackApp
import com.lifetrack.app.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The widget settings screen saves theme, accent, background and layout for that one widget. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class WidgetConfigTest {
    @get:Rule val rule = createEmptyComposeRule()

    @Test fun settingsScreenSavesChoicesForThatWidget() {
        val app = ApplicationProvider.getApplicationContext<LifeTrackApp>()
        val manager = AppWidgetManager.getInstance(app)
        val id = shadowOf(manager).createWidget(TasksWidgetProvider::class.java, R.layout.widget_list)
        val other = shadowOf(manager).createWidget(TasksWidgetProvider::class.java, R.layout.widget_list)
        val intent = Intent(app, WidgetConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        ActivityScenario.launch<WidgetConfigActivity>(intent).use {
            rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Save widget")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Dark").performSemanticsAction(SemanticsActions.OnClick)
            rule.onNodeWithText("See-through").performSemanticsAction(SemanticsActions.OnClick)
            rule.onNodeWithText("Compact").performSemanticsAction(SemanticsActions.OnClick)
            rule.onNodeWithContentDescription("Teal accent").performClick()
            rule.onNodeWithText("Save widget").performClick()
            rule.waitUntil(5_000) { WidgetPrefs.load(app, id).theme == WidgetTheme.DARK }
        }
        val cfg = WidgetPrefs.load(app, id)
        assertEquals(WidgetBackground.TRANSLUCENT, cfg.background)
        assertEquals(WidgetLayout.COMPACT, cfg.layout)
        assertEquals(widgetAccents[1].second, cfg.accent)
        assertEquals("other widgets keep their own settings", WidgetConfig(), WidgetPrefs.load(app, other))
    }
}
