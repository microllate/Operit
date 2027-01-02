package com.ai.assistance.operit.ui.common.markdown

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatSelectionMenuAndroidTest {
    @get:Rule val rule = createComposeRule()

    @Test fun reboundSlotCopiesCurrentMessageAfterPreviousSelectionWasCleared() {
        val row = mutableIntStateOf(0)
        val words = listOf("middle", "second", "third")
        val writes = mutableListOf<String>()
        // Observe Foundation's actual menu data, independent of platform labels and popup UI.
        val menu = AtomicReference<TextContextMenuDataProvider?>()
        val probe = object : TextContextMenuProvider {
            override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
                menu.set(dataProvider)
                awaitCancellation()
            }
        }
        val session = object : TextContextMenuSession { override fun close() = Unit }
        rule.setContent {
            val real = LocalClipboard.current
            val clipboard = remember(real) {
                object : Clipboard by real {
                    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
                        writes.add(clipEntry?.clipData?.getItemAt(0)?.text.toString())
                    }
                }
            }
            CompositionLocalProvider(
                LocalClipboard provides clipboard,
                LocalTextContextMenuToolbarProvider provides probe,
                LocalChatTextSelection provides true,
            ) {
                Box(Modifier.padding(top = 100.dp)) {
                    // Force the reuse path without relying on LazyColumn's prefetch distance.
                    ReusableContent(row.intValue) {
                        ChatBodySelection { BasicText("one ${words[row.intValue]} two") }
                    }
                }
            }
        }
        words.forEachIndexed { index, word ->
            rule.runOnIdle {
                menu.set(null)
                row.intValue = index
            }
            rule.onNodeWithText("one $word two").performTouchInput { longClick(center) }
            rule.waitUntil(3000) { menu.get() != null }
            val provider = rule.runOnIdle {
                val current = checkNotNull(menu.get())
                val copy = current.data().components.single { it.key == TextContextMenuKeys.CopyKey }
                (copy as TextContextMenuItem).onClick.invoke(session)
                current
            }
            rule.runOnIdle {
                assertEquals(words.take(index + 1), writes)
                // Simulate ActionMode refreshing after release, before the slot is rebound.
                val released = provider.data().components
                assertTrue(released.any { it.key == TextContextMenuKeys.SelectAllKey })
                assertTrue(released.none { it.key == TextContextMenuKeys.CopyKey })
            }
        }
    }
}
