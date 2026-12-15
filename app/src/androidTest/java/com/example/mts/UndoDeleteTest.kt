package com.example.mts

import android.app.Application
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mts.ui.common.BaseVm
import com.example.mts.ui.common.CollectMessages
import com.example.mts.ui.common.LocalSnackbar
import com.example.mts.ui.theme.SmartPantryTheme
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exposes the undoable delete; the "server" delete only counts its calls. */
class FakeDeleteVm(app: Application) : BaseVm(app) {
    val deletes = AtomicInteger()
    fun remove(id: String) = deleteWithUndo(id, "Telur dihapus", delete = { deletes.incrementAndGet() })
}

@RunWith(AndroidJUnit4::class)
class UndoDeleteTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val snackbar = SnackbarHostState()
    private lateinit var vm: FakeDeleteVm

    @Before
    fun showScreen() {
        vm = FakeDeleteVm(context.applicationContext as Application)
        compose.setContent {
            SmartPantryTheme(dark = false) {
                CompositionLocalProvider(LocalSnackbar provides snackbar) {
                    CollectMessages(vm)
                    SnackbarHost(snackbar)
                }
            }
        }
    }

    @Test
    fun undoBringsTheItemBackAndNeverDeletes() {
        compose.runOnIdle { vm.remove("eggs") }
        compose.onNodeWithText("Telur dihapus").assertExists()
        assertTrue("eggs" in vm.hidden.value)

        compose.onNodeWithText(context.getString(R.string.undo)).performClick()

        compose.waitUntil { "eggs" !in vm.hidden.value }
        assertEquals(0, vm.deletes.get())
    }

    @Test
    fun closingTheSnackbarDeletesOnceAndKeepsTheItemHidden() {
        compose.runOnIdle { vm.remove("eggs") }
        compose.onNodeWithText("Telur dihapus").assertExists()

        compose.runOnIdle { snackbar.currentSnackbarData?.dismiss() }

        compose.waitUntil { vm.deletes.get() == 1 }
        compose.waitForIdle()
        assertEquals(1, vm.deletes.get())
        assertTrue("eggs" in vm.hidden.value)
        assertFalse(compose.onAllNodesWithTextExists("Telur dihapus"))
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextExists(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
}
