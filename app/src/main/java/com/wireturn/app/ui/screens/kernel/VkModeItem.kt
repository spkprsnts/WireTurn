package com.wireturn.app.ui.screens.kernel

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.wireturn.app.data.kernel.VkMode
import com.wireturn.app.ui.LabeledButtonGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.selectableButtonItem

/** The VK join mode, one button per [VkMode], with each kernel's own names and descriptions. */
@Composable
internal fun VkModeItem(
    @StringRes label: Int,
    mode: VkMode,
    isModified: Boolean,
    optionLabels: Map<VkMode, Int>,
    descriptions: Map<VkMode, Int>,
    onSelect: (VkMode) -> Unit
) {
    SectionItem {
        // The button group's items aren't composable: their labels, read here.
        val labels = VkMode.entries.associateWith { stringResource(optionLabels.getValue(it)) }
        LabeledButtonGroup(
            label = stringResource(label),
            supportingText = stringResource(descriptions.getValue(mode)),
            isModified = isModified
        ) {
            VkMode.entries.forEachIndexed { index, option ->
                selectableButtonItem(
                    selected = mode == option,
                    onSelect = { onSelect(option) },
                    label = labels.getValue(option),
                    index = index,
                    count = VkMode.entries.size
                )
            }
        }
    }
}
