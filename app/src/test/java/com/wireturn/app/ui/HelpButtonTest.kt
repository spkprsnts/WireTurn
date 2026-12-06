package com.wireturn.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A row's details sit behind its "i", apart from what tapping the row does. */
@RunWith(RobolectricTestRunner::class)
class HelpButtonTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theHelpOfASwitchRow_opensWithoutTogglingIt() {
        var checked by mutableStateOf(false)
        compose.setContent {
            SectionItem(onClick = { checked = !checked }) {
                SwitchRow(
                    label = "Retry forever",
                    checked = checked,
                    onCheckedChange = { checked = it },
                    supportingText = "Short",
                    helpText = "The long story"
                )
            }
        }
        compose.onNode(hasText("The long story")).assertDoesNotExist()
        compose.onNode(hasContentDescription("More info")).performClick()
        compose.onNode(hasText("The long story")).assertExists()
        assertFalse(checked)
        compose.onNode(hasText("Close")).performClick()
        compose.onNode(hasText("The long story")).assertDoesNotExist()
    }
}
