package com.badmintontracker.android.ui.components

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.badmintontracker.android.MainActivity
import com.badmintontracker.android.players.HAND_OPTIONS
import com.badmintontracker.android.ui.theme.RallyTheme
import com.badmintontracker.shared.players.PlayersCopy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VolleyaPillTabsTest {
    @Test
    fun playingHandOptionsAlignAtDefaultSize() = checkHandOptions(fontScale = 1f, expectedLines = 1)

    @Test
    fun selectedPlayingHandFillsTheTrackWhenNotSetWraps() = checkHandOptions(fontScale = 2f, expectedLines = 2)

    private fun checkHandOptions(fontScale: Float, expectedLines: Int) {
        lateinit var root: RootForTest
        val labels = HAND_OPTIONS.map(PlayersCopy::handOption)
        val laidOut = CountDownLatch(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    root = LocalView.current as RootForTest
                    val density = Density(LocalDensity.current.density, fontScale = fontScale)
                    CompositionLocalProvider(LocalDensity provides density) {
                        RallyTheme(darkTheme = true) {
                            Box(Modifier.width(270.dp)) {
                                VolleyaPillTabs(
                                    labels = labels,
                                    selectedIndex = 0,
                                    onSelect = {},
                                    modifier = Modifier.onGloballyPositioned { laidOut.countDown() },
                                )
                            }
                        }
                    }
                }
            }
            assertTrue(laidOut.await(5, TimeUnit.SECONDS))
            scenario.onActivity {
                val tabs = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
                    .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                assertEquals(labels.size, tabs.size)
                val notSet = tabs.single { it.config[SemanticsProperties.Text].single().text == labels.last() }
                val layouts = mutableListOf<TextLayoutResult>()
                notSet.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
                assertEquals(expectedLines, layouts.single().lineCount)
                val chosen = tabs.single { it.config[SemanticsProperties.Selected] }.boundsInRoot
                for (tab in tabs) {
                    assertEquals(chosen.top, tab.boundsInRoot.top, 1f)
                    assertEquals(chosen.bottom, tab.boundsInRoot.bottom, 1f)
                }
            }
        }
    }
}
