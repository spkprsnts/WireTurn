package com.wireturn.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A setting shown as its value, applied only by OK and only when valid. */
@RunWith(RobolectricTestRunner::class)
class TextValueItemTest {

    @get:Rule
    val compose = createComposeRule()

    private var value by mutableStateOf("15")
    private var applied = 0

    private fun show() = compose.setContent {
        TextValueItem(
            label = "Interval",
            value = value,
            onValueChange = { value = it; applied++ },
            isValid = { (it.toIntOrNull() ?: 0) >= 1 }
        )
    }

    private fun edit(text: String) {
        compose.onNode(hasText("Interval")).performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement(text)
    }

    @Test
    fun okAppliesAFinishedValue() {
        show()
        compose.onNode(hasText("15")).assertExists()
        edit(" 30 ")
        compose.onNode(hasText("OK")).assertIsEnabled().performClick()
        assertEquals("30", value)
        assertEquals(1, applied)
        compose.onNode(hasText("30")).assertExists()
    }

    @Test
    fun anInvalidValue_canOnlyBeCancelled() {
        show()
        edit("0")
        compose.onNode(hasText("OK")).assertIsNotEnabled()
        compose.onNode(hasText("Cancel")).performClick()
        assertEquals("15", value)
        assertEquals(0, applied)
    }
}
