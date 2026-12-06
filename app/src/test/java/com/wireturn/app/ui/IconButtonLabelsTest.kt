package com.wireturn.app.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Icon-only buttons say what they do to TalkBack, not just "button". */
@RunWith(RobolectricTestRunner::class)
class IconButtonLabelsTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theBackButton_isNamed() {
        var back = false
        compose.setContent { AppTopAppBar(title = "Settings", onBack = { back = true }) }
        compose.onAllNodes(hasContentDescription("Back")).assertCountEquals(1)[0]
            .assertHasClickAction().performClick()
        assertTrue(back)
    }

    @Test
    fun aSecretFieldsEye_saysWhatItWillDo() {
        compose.setContent {
            TextFieldRow(label = "Password", value = "x", onValueChange = {}, isSecret = true, onHelpClick = {})
        }
        compose.onNode(hasContentDescription("More info")).assertHasClickAction()
        compose.onNode(hasContentDescription("Show password")).assertHasClickAction().performClick()
        compose.onNode(hasContentDescription("Hide password")).assertHasClickAction()
    }
}
