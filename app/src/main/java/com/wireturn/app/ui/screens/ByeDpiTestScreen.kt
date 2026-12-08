@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui.screens

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.ByeDpiTester
import com.wireturn.app.ByeDpiTester.SiteGroup
import com.wireturn.app.ByeDpiTester.Status
import com.wireturn.app.ByeDpiTester.StrategyResult
import com.wireturn.app.R
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionHeader
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.showExclusiveToast
import kotlinx.coroutines.launch

/**
 * Finds a ByeDPI strategy for this network (see ByeDpiTester): picks the sites, runs the
 * strategies, lists them best first. Applying one hands it back to the Xray settings, unsaved.
 */
@Composable
fun ByeDpiTestScreen(
    currentArgs: String,
    onApply: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val state by ByeDpiTester.state.collectAsStateWithLifecycle()

    var groupNames by rememberSaveable {
        mutableStateOf(SiteGroup.DEFAULT.map { it.name })
    }
    val groups = remember(groupNames) { groupNames.map { SiteGroup.valueOf(it) }.toSet() }
    var expandedArgs by rememberSaveable { mutableStateOf<String?>(null) }

    // A run takes minutes: the screen staying on keeps the device from sleeping through it.
    val view = LocalView.current
    DisposableEffect(state.running) {
        view.keepScreenOn = state.running
        onDispose { view.keepScreenOn = false }
    }

    // Tried ones, best first; ones ciadpi rejected at the end.
    val results = remember(state.strategies) {
        state.strategies
            .filter { it.status == Status.DONE || it.status == Status.FAILED }
            .sortedWith(compareBy<StrategyResult> { it.status == Status.FAILED }.thenByDescending { it.percent })
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = rememberTopAppBarState(),
        flingAnimationSpec = null
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.noFlingExpandConnection()),
        topBar = {
            AppTopAppBar(
                title = stringResource(R.string.byedpi_test_title),
                scrollBehavior = scrollBehavior,
                onBack = onBack
            )
        },
        floatingActionButton = {
            SmallExtendedFloatingActionButton(
                modifier = Modifier.navigationBarsPadding(),
                onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    if (state.running) ByeDpiTester.stop()
                    else if (groups.isEmpty()) context.showExclusiveToast(context.getString(R.string.byedpi_test_no_sites))
                    else {
                        expandedArgs = null
                        ByeDpiTester.start(context, currentArgs, groups)
                    }
                },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                icon = {
                    Icon(
                        painterResource(if (state.running) R.drawable.stop_24px else R.drawable.play_arrow_24px),
                        null
                    )
                },
                text = {
                    Text(stringResource(if (state.running) R.string.byedpi_test_stop else R.string.byedpi_test_start))
                }
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 840.dp)
                .padding(padding)
                .consumeWindowInsets(padding),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 18.dp,
                bottom = 96.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            ),
            verticalArrangement = Arrangement.spacedBy(androidx.compose.material3.ListItemDefaults.SegmentedGap)
        ) {
            item(key = "sites") {
                SectionGroup(title = stringResource(R.string.byedpi_test_sites)) {
                    SectionItem(position = ItemPosition.Single) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            LabelGroup(
                                label = stringResource(R.string.byedpi_test_sites_label),
                                supportingText = stringResource(R.string.byedpi_test_sites_desc)
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SiteGroup.entries.forEach { group ->
                                    val selected = group in groups
                                    FilterChip(
                                        selected = selected,
                                        enabled = !state.running,
                                        onClick = {
                                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                            groupNames = if (selected) groupNames - group.name
                                            else groupNames + group.name
                                        },
                                        label = { Text(stringResource(group.label)) },
                                        leadingIcon = if (selected) {
                                            {
                                                Icon(
                                                    painterResource(R.drawable.check_24px),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(FilterChipDefaults.IconSize)
                                                )
                                            }
                                        } else null
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (state.running) {
                item(key = "progress") {
                    val running = state.strategies.getOrNull(state.current)
                    Column(modifier = Modifier.padding(top = 19.dp)) {
                        SectionItem(position = ItemPosition.Single) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                LabelGroup(
                                    label = if (state.strategies.isEmpty()) stringResource(R.string.byedpi_test_preparing)
                                    else stringResource(
                                        R.string.byedpi_test_progress,
                                        state.current + 1,
                                        state.strategies.size
                                    ),
                                    supportingText = running?.let {
                                        stringResource(R.string.byedpi_test_sites_ok, it.okCount, it.total)
                                    }
                                )
                                LinearWavyProgressIndicator(
                                    progress = {
                                        if (state.strategies.isEmpty()) 0f
                                        else state.finishedCount / state.strategies.size.toFloat()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                running?.let { StrategyArgs(it.args, expanded = false) }
                            }
                        }
                    }
                }
            }

            if (results.isNotEmpty()) {
                item(key = "results_header") {
                    Box(modifier = Modifier.padding(start = 8.dp, top = 19.dp)) {
                        SectionHeader(title = stringResource(R.string.byedpi_test_results))
                    }
                }
            }
            itemsIndexed(results, key = { _, it -> "result_" + it.args }) { index, result ->
                val expanded = expandedArgs == result.args
                SectionItem(
                    modifier = Modifier.animateItem(),
                    position = when {
                        results.size == 1 -> ItemPosition.Single
                        index == 0 -> ItemPosition.Top
                        index == results.lastIndex -> ItemPosition.Bottom
                        else -> ItemPosition.Middle
                    },
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        expandedArgs = if (expanded) null else result.args
                    }
                ) {
                    StrategyResultRow(
                        result = result,
                        expanded = expanded,
                        onApply = {
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            onApply(result.args)
                        },
                        onCopy = {
                            scope.launch {
                                clipboard.setClipEntry(ClipData.newPlainText("ByeDPI", result.args).toClipEntry())
                                context.showExclusiveToast(context.getString(R.string.byedpi_test_copied))
                            }
                        },
                        applyEnabled = !state.running
                    )
                }
            }
        }
    }
}

@Composable
private fun StrategyResultRow(
    result: StrategyResult,
    expanded: Boolean,
    onApply: () -> Unit,
    onCopy: () -> Unit,
    applyEnabled: Boolean
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (result.status == Status.FAILED) "—" else "${result.percent}%",
                style = MaterialTheme.typography.titleLarge,
                color = when {
                    result.status == Status.FAILED -> MaterialTheme.colorScheme.onSurfaceVariant
                    result.percent >= 90 -> MaterialTheme.colorScheme.primary
                    result.percent >= 50 -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.error
                },
                modifier = Modifier.width(64.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                StrategyArgs(result.args, expanded)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(
                            if (result.status == Status.FAILED) stringResource(R.string.byedpi_test_failed)
                            else stringResource(R.string.byedpi_test_sites_ok, result.okCount, result.total)
                        )
                        if (result.isCurrent) append(" · ").append(stringResource(R.string.byedpi_test_current))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (expanded) {
            val failed = result.sites.filterNot { it.ok }.map { it.site }
            if (failed.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.byedpi_test_failed_sites, failed.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 64.dp, top = 8.dp)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                IconTextButton(
                    text = stringResource(R.string.byedpi_test_copy),
                    icon = R.drawable.content_copy_24px,
                    onClick = onCopy
                )
                if (result.status == Status.DONE) {
                    FilledTonalButton(
                        onClick = onApply,
                        enabled = applyEnabled,
                        shapes = ButtonDefaults.shapes()
                    ) {
                        Text(stringResource(R.string.byedpi_test_apply))
                    }
                }
            }
        }
    }
}

@Composable
private fun StrategyArgs(args: String, expanded: Boolean) {
    Text(
        text = args,
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        maxLines = if (expanded) Int.MAX_VALUE else 2,
        overflow = TextOverflow.Ellipsis
    )
}
