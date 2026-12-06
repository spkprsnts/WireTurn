@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ButtonGroupScope
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.ui.theme.ContentAlpha
import kotlin.math.roundToInt

/**
 * Inline indicator for rows, usually placed after a text label.
 */
@Composable
fun IconSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null
) {
    val internalInteractionSource = interactionSource ?: LocalSettingsInteractionSource.current
    ?: remember { MutableInteractionSource() }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = modifier,
            interactionSource = internalInteractionSource,
            thumbContent = {
                Crossfade(
                    targetState = checked,
                    animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "switch_icon"
                ) { isChecked ->
                    if (isChecked) {
                        Icon(
                            painter = painterResource(R.drawable.check_24px),
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.close_24px),
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    }
                }
            }
        )
    }
}

@Composable
fun SliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    supportingText: String? = null,
    isModified: Boolean = false,
    // Off: shown, not changed - neither the slider nor the value's edit dialog take input.
    enabled: Boolean = true,
    // Details behind an "i" before the value, so supportingText can stay a line.
    helpText: String? = null,
    valueDisplay: @Composable (Float) -> Unit = {
        Text(
            text = it.roundToInt().toString(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
) {
    val showDialog = remember { mutableStateOf(false) }
    val context = LocalContext.current

    if (showDialog.value) {
        val textState = rememberTextFieldState(value.roundToInt().toString())
        AlertDialog(
            onDismissRequest = { showDialog.value = false },
            title = { Text(label) },
            text = {
                TextField(
                    state = textState,
                    inputTransformation = DigitsInput,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number
                    ),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    modifier = Modifier.fillMaxWidth(),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = textState.text.toString().toFloatOrNull()
                    if (parsed != null) {
                        onValueChange(parsed.coerceIn(valueRange))
                    }
                    showDialog.value = false
                }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog.value = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RowLabel(text = label, isModified = isModified, modifier = Modifier.weight(1f))
            if (helpText != null) {
                HelpButton(title = label, text = helpText)
                Spacer(Modifier.width(8.dp))
            }
            Surface(
                onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    showDialog.value = true
                },
                enabled = enabled,
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    valueDisplay(value)
                    Icon(
                        painter = painterResource(R.drawable.edit_24px),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = ContentAlpha.secondary)
                    )
                }
            }
        }
        // SliderState isn't keyed on `value` itself (only steps/valueRange) since it's meant to
        // own the value once created - re-set it every recomposition so this stays a fully
        // controlled component, same as the old value/onValueChange overload did internally.
        val sliderState = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
        sliderState.value = value
        Slider(
            state = sliderState,
            onValueChange = onValueChange,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        )
        SupportingText(text = supportingText)
    }
}

@Composable
fun LabeledButtonGroup(
    modifier: Modifier = Modifier,
    label: String? = null,
    supportingText: String? = null,
    isModified: Boolean = false,
    onHelpClick: (() -> Unit)? = null,
    // Details behind an "i" next to the label, so supportingText can stay a line or two.
    helpText: String? = null,
    content: ButtonGroupScope.() -> Unit
) {
    val context = LocalContext.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!label.isNullOrBlank() || onHelpClick != null || helpText != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (!label.isNullOrBlank()) {
                    RowLabel(
                        text = label,
                        isModified = isModified,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                if (helpText != null) {
                    HelpButton(title = label.orEmpty(), text = helpText)
                } else if (onHelpClick != null) {
                    HelpIconButton(onClick = onHelpClick)
                }
            }
        }
        ButtonGroup(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            expandedRatio = 0.1f,
            overflowIndicator = { menuState ->
                ButtonGroupDefaults.OverflowIndicator(menuState)
            },
            content = content
        )
        // In a locked item: why, in place of the description (see LocalSectionLock).
        SupportingText(text = LocalSectionLock.current ?: supportingText)
    }
}

/**
 * A toggleable item for [LabeledButtonGroup] with expressive shapes and fixed text wrapping.
 */
fun ButtonGroupScope.selectableButtonItem(
    selected: Boolean,
    onSelect: () -> Unit,
    label: String,
    index: Int,
    count: Int,
    enabled: Boolean = true,
    iconRes: Int? = null,
    weight: Float = 1f
) {
    customItem(
        buttonGroupContent = {
            val interactionSource = remember { MutableInteractionSource() }

            val shapes = when {
                count == 1 -> ToggleButtonShapes(
                    shape = CircleShape,
                    pressedShape = CircleShape,
                    checkedShape = CircleShape
                )

                index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                index == count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }

            ToggleButton(
                checked = selected,
                onCheckedChange = { if (!selected) onSelect() },
                enabled = enabled,
                modifier = Modifier
                    .weight(weight)
                    .animateWidth(interactionSource),
                interactionSource = interactionSource,
                shapes = shapes
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (iconRes != null) {
                        Icon(
                            painter = painterResource(iconRes),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = label,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center
                    )
                }
            }
        },
        menuContent = { state ->
            DropdownMenuItem(
                text = { Text(label) },
                onClick = {
                    onSelect()
                    state.dismiss()
                },
                enabled = enabled
            )
        }
    )
}

@Composable
fun SwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    isModified: Boolean = false,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    leadingIconSize: Dp = 24.dp,
    useLargeIcon: Boolean = false,
    trailingContent: @Composable (RowScope.() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    clickable: Boolean = true,
    onRowClick: (() -> Unit)? = null,
    isSplit: Boolean = false,
    labelMarquee: Boolean = false,
    labelPrefix: String? = null,
    supportingSingleLine: Boolean = false,
    // Details behind an "i" before the switch, so supportingText can stay a line or two.
    helpText: String? = null
) {
    // In a locked item: no input - its LabelGroup shows why (see LocalSectionLock).
    val enabled = enabled && LocalSectionLock.current == null
    val parentInteractionSource = LocalSettingsInteractionSource.current
    val internalInteractionSource =
        interactionSource ?: parentInteractionSource ?: remember { MutableInteractionSource() }

    // Decouple switch interaction from parent if in split mode to avoid whole block ripple on toggle
    val switchInteractionSource =
        if (onRowClick != null || isSplit) remember { MutableInteractionSource() } else internalInteractionSource

    // Auto-disable internal clickable if we are inside a SettingsGroupItem that handles the interaction source,
    // or if we have an explicit onRowClick.
    val actualClickable = onRowClick == null && !isSplit &&
            (parentInteractionSource == null || interactionSource != null) && clickable

    // Accessibility: one node per row that says what it is, "label, switch, on".
    // - actualClickable: the label part toggles, so it carries the switch's role and state;
    // - a clickable SectionItem toggling for us: the item is the node (it merges the label) and
    //   announces the state reported to it here;
    // - otherwise the switch is a control of its own (split rows, or nothing else toggles) and
    //   gets the label as its description.
    // The switch keeps handling its taps in every case, it's only hidden from accessibility
    // where something else already speaks for it.
    val sectionToggle = LocalSectionToggle.current
    val itemToggles = onRowClick == null && !isSplit && clickable && !actualClickable &&
            sectionToggle != null
    if (itemToggles) {
        SideEffect { sectionToggle(checked) }
        DisposableEffect(sectionToggle) { onDispose { sectionToggle(null) } }
    }
    val switchSpeaksForItself = !actualClickable && !itemToggles

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        val leftPartModifier = Modifier
            .weight(1f)
            .let { m ->
                if (onRowClick != null) {
                    m.clickable(
                        enabled = enabled,
                        onClick = onRowClick
                    )
                } else if (actualClickable) {
                    m.toggleable(
                        value = checked,
                        interactionSource = internalInteractionSource,
                        indication = null,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = onCheckedChange
                    )
                } else m
            }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = leftPartModifier
        ) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                if (leadingIcon != null) {
                    if (useLargeIcon) {
                        LargeLeadingIcon(content = leadingIcon)
                    } else {
                        StandardLeadingIcon(size = leadingIconSize, content = leadingIcon)
                    }
                }

                LabelGroup(
                    label = label,
                    modifier = Modifier.weight(1f),
                    supportingText = supportingText,
                    isModified = isModified,
                    labelMarquee = labelMarquee,
                    labelPrefix = labelPrefix,
                    // A long setting name wraps rather than losing its end; a scrolling one
                    // (marquee) stays on its line.
                    labelMaxLines = if (labelMarquee) 1 else 2,
                    supportingSingleLine = supportingSingleLine
                )
            }
        }

        if (helpText != null) {
            Spacer(Modifier.width(8.dp))
            HelpButton(title = label, text = helpText)
        }

        if (onRowClick != null || isSplit) {
            TappableRowIndicator()
        } else {
            Spacer(Modifier.width(16.dp))
        }

        if (trailingContent != null) {
            trailingContent()
            Spacer(Modifier.width(16.dp))
        }

        if (switchSpeaksForItself) {
            IconSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                interactionSource = switchInteractionSource,
                modifier = Modifier.semantics { contentDescription = label }
            )
        } else {
            Box(Modifier.clearAndSetSemantics {}) {
                IconSwitch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    enabled = enabled,
                    interactionSource = switchInteractionSource
                )
            }
        }
    }
}

@Composable
fun TextFieldRow(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    supportingText: String? = null,
    isError: Boolean = false,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 1,
    leadingIcon: @Composable (() -> Unit)? = null,
    leadingIconSize: Dp = 24.dp,
    useLargeIcon: Boolean = false,
    trailingIcon: @Composable (() -> Unit)? = null,
    isModified: Boolean = false,
    onHelpClick: (() -> Unit)? = null,
    // Details behind an "i" next to the label, so supportingText can stay a line or two.
    helpText: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    // Filters or rewrites input (digits only, max length, trim). It has to live here rather than
    // in onValueChange: the field keeps its own text, see rememberSyncedTextFieldState.
    inputTransformation: InputTransformation? = null,
    privacyMode: Boolean = false,
    // Owns its own reveal/hide toggle (eye icon + SecureTextField's obfuscation) instead of the
    // caller wiring trailingIcon by hand for the same thing - a custom trailingIcon is ignored.
    // Always single-line, like SecureTextField.
    isSecret: Boolean = false,
    // Off: shown, not changed - the text stays readable (the item around it dims it), it just
    // takes no focus or input.
    enabled: Boolean = true
) {
    // In a locked item: its note, no input and no error (see LocalSectionLock).
    val lock = LocalSectionLock.current
    val enabled = enabled && lock == null
    val supportingText = lock ?: supportingText
    val isError = isError && lock == null
    val onValueChange: (String) -> Unit = if (lock == null) onValueChange else { _ -> }
    val context = LocalContext.current
    val state = rememberSyncedTextFieldState(value, onValueChange)
    var secretRevealed by rememberSaveable { mutableStateOf(false) }
    val effectiveTrailingIcon: (@Composable () -> Unit)? = if (isSecret) {
        {
            if (!privacyMode) {
                IconButton(onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    secretRevealed = !secretRevealed
                }) {
                    Icon(
                        painter = painterResource(
                            if (secretRevealed) R.drawable.visibility_24px else R.drawable.visibility_off_24px
                        ),
                        contentDescription = stringResource(
                            if (secretRevealed) R.string.cd_hide_password else R.string.cd_show_password
                        )
                    )
                }
            }
        }
    } else trailingIcon
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            RowLabel(
                text = label,
                isModified = isModified,
                modifier = Modifier.weight(1f, fill = false)
            )

            if (helpText != null) {
                HelpButton(title = label, text = helpText)
            } else if (onHelpClick != null) {
                HelpIconButton(onClick = onHelpClick)
            }
        }
        // The text lines up with the label and supporting text above and below it: no side
        // padding of its own, and a square shape so the indicator line spans the whole row. 48dp
        // tall (12dp above and below a line) instead of the field's default 56dp - the label is
        // the row's, not the field's.
        val fieldModifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .privacySpoiler(privacyMode)
        val fieldPadding = TextFieldDefaults.contentPaddingWithoutLabel(
            start = 0.dp, top = 12.dp, end = 0.dp, bottom = 12.dp
        )
        val fieldPlaceholder: @Composable () -> Unit = { Text(placeholder) }
        val fieldLeadingIcon: (@Composable () -> Unit)? = leadingIcon?.let {
            {
                if (useLargeIcon) {
                    LargeLeadingIcon(content = it)
                } else {
                    StandardLeadingIcon(size = leadingIconSize, content = it)
                }
            }
        }
        val baseColors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            errorContainerColor = Color.Transparent,
            focusedIndicatorColor = MaterialTheme.colorScheme.primary,
            unfocusedIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
            disabledIndicatorColor = Color.Transparent,
            errorIndicatorColor = MaterialTheme.colorScheme.error,
            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = ContentAlpha.secondary),
            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = ContentAlpha.secondary)
        )
        // Disabled as a lock (not for privacy mode): drawn like an idle field, the dimming is the
        // item's - the default disabled colors on top of it would leave the text unreadable.
        val fieldColors = if (enabled) baseColors else baseColors.copy(
            disabledTextColor = baseColors.unfocusedTextColor,
            disabledIndicatorColor = baseColors.unfocusedIndicatorColor,
            disabledPlaceholderColor = baseColors.unfocusedPlaceholderColor
        )
        if (isSecret && !privacyMode) {
            SecureTextField(
                state = state,
                modifier = fieldModifier,
                enabled = enabled,
                isError = isError,
                placeholder = fieldPlaceholder,
                leadingIcon = fieldLeadingIcon,
                trailingIcon = effectiveTrailingIcon,
                inputTransformation = inputTransformation,
                // Hidden, not System: no peek at the last typed character, as the old
                // PasswordVisualTransformation had it.
                textObfuscationMode = if (secretRevealed) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                keyboardOptions = if (keyboardOptions == KeyboardOptions.Default) {
                    KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    )
                } else keyboardOptions,
                shape = RectangleShape,
                contentPadding = fieldPadding,
                colors = fieldColors
            )
        } else {
            TextField(
                state = state,
                modifier = fieldModifier,
                // Privacy mode: disabled rather than readOnly, so the hidden text can't be
                // selected and copied from under the spoiler (the old PasswordVisualTransformation
                // blocked copy the same way).
                enabled = enabled && !privacyMode,
                readOnly = readOnly,
                isError = isError,
                placeholder = fieldPlaceholder,
                leadingIcon = fieldLeadingIcon,
                trailingIcon = effectiveTrailingIcon,
                inputTransformation = inputTransformation,
                outputTransformation = if (privacyMode) MaskedOutput else null,
                keyboardOptions = keyboardOptions,
                lineLimits = if (singleLine || isSecret) {
                    TextFieldLineLimits.SingleLine
                } else {
                    TextFieldLineLimits.MultiLine(
                        minHeightInLines = minLines,
                        maxHeightInLines = maxOf(minLines, maxLines)
                    )
                },
                shape = RectangleShape,
                contentPadding = fieldPadding,
                colors = fieldColors
            )
        }
        if (supportingText?.isNotEmpty() ?: false) {
            Spacer(Modifier.height(2.dp))
            SupportingText(text = supportingText)
        }
    }
}

/**
 * A text setting shown as its value and edited in a dialog: tap the row, type, OK - the way
 * Android's own settings do it. For settings saved as they change and changed now and then
 * (SettingsScreen): OK applies a finished value, none half-typed. In a form with a Save button
 * the field stays in its row (TextFieldRow). Blank shows [placeholder], the default it stands
 * for; [isValid] holds OK back.
 */
@Composable
fun TextValueItem(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    position: ItemPosition = ItemPosition.Middle,
    placeholder: String = "",
    supportingText: String? = null,
    isValid: (String) -> Boolean = { true },
    singleLine: Boolean = true,
    inputTransformation: InputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    // Shown, not editable, and why (SectionItem's lockedBy).
    lockedBy: String? = null,
    // Details behind an "i" at the row's end, so supportingText can stay a line or two.
    helpText: String? = null
) {
    val context = LocalContext.current
    var editing by rememberSaveable { mutableStateOf(false) }
    SectionItem(
        chevron = true,
        position = position,
        lockedBy = lockedBy,
        onClick = {
            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
            editing = true
        }
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                RowLabel(text = label)
                Spacer(Modifier.height(LabelGroupDefaults.SupportingGap))
                SupportingText(value.ifBlank { placeholder })
                (LocalSectionLock.current ?: supportingText)?.takeIf { it.isNotEmpty() }?.let {
                    Spacer(Modifier.height(4.dp))
                    SupportingText(it)
                }
            }
            if (helpText != null) {
                Spacer(Modifier.width(8.dp))
                HelpButton(title = label, text = helpText)
            }
        }
    }
    if (editing) {
        TextInputDialog(
            title = label,
            initial = value,
            onConfirm = {
                if (it != value) onValueChange(it)
                editing = false
            },
            onDismiss = { editing = false },
            placeholder = placeholder,
            isValid = isValid,
            singleLine = singleLine,
            inputTransformation = inputTransformation,
            keyboardOptions = keyboardOptions
        )
    }
}

/**
 * One value typed in a dialog, from [initial]: OK hands [onConfirm] the trimmed text, and only
 * while [isValid] holds. [supportingText] says what goes in, under the field.
 */
@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    placeholder: String = "",
    supportingText: String? = null,
    isValid: (String) -> Boolean = { true },
    singleLine: Boolean = true,
    inputTransformation: InputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    val state = rememberTextFieldState(initial, initialSelection = TextRange(initial.length))
    val text = state.text.toString().trim()
    val valid = isValid(text)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val apply = { onConfirm(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                TextField(
                    state = state,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    placeholder = { Text(placeholder) },
                    isError = !valid,
                    inputTransformation = inputTransformation,
                    keyboardOptions = keyboardOptions.copy(imeAction = ImeAction.Done),
                    // The keyboard's Done is OK.
                    onKeyboardAction = { if (valid) apply() },
                    lineLimits = if (singleLine) TextFieldLineLimits.SingleLine
                    else TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                    // In line with the title, as the rows' fields are with their labels.
                    contentPadding = TextFieldDefaults.contentPaddingWithoutLabel(start = 0.dp, end = 0.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        errorContainerColor = Color.Transparent
                    )
                )
                // Under the field rather than in its slot, which is indented past the text.
                if (supportingText != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (valid) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = apply, enabled = valid) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}

/**
 * The "i" next to a row's label: [text] - what the row's one- or two-line description leaves out -
 * in a dialog titled [title]. A control of its own inside a clickable row, so tapping it
 * doesn't toggle or open the row.
 */
@Composable
fun HelpButton(title: String, text: String, modifier: Modifier = Modifier) {
    var shown by rememberSaveable { mutableStateOf(false) }
    HelpIconButton(onClick = { shown = true }, modifier = modifier)
    if (shown) {
        AlertDialog(
            onDismissRequest = { shown = false },
            title = { Text(title) },
            text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = { shown = false }) { Text(stringResource(R.string.btn_close)) }
            }
        )
    }
}

@Composable
private fun HelpIconButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    IconButton(
        onClick = {
            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
            onClick()
        },
        modifier = modifier.size(24.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.info_24px),
            contentDescription = stringResource(R.string.cd_help),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
    }
}
