package com.wireturn.app.ui.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.domain.RouteAction
import com.wireturn.app.domain.RoutingRule
import com.wireturn.app.ui.screens.RuleEditScreen
import com.wireturn.app.ui.theme.WireturnTheme
import com.wireturn.app.viewmodel.MainViewModel

/** What the rule editor hands back to the rules list. */
sealed interface RuleEditResult {
    data class Saved(val rule: RoutingRule) : RuleEditResult
    data class Deleted(val id: String) : RuleEditResult
}

/** One routing rule, edited - its own activity, so the system's predictive back works on it. */
class RuleEditActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        splashScreen.setKeepOnScreenCondition { !viewModel.isInitialized.value }

        val given = RoutingRule.fromJson(intent.getStringExtra(EXTRA_RULE))
        val isNew = given == null
        // A new rule's id stays the same across a recreation: the editor's fields are keyed on it.
        val rule = given ?: RoutingRule(
            id = savedInstanceState?.getString(STATE_NEW_ID) ?: RoutingRule.newId(),
            action = RouteAction.DIRECT
        )
        newId = rule.id.takeIf { isNew }

        setContent {
            val isInitialized by viewModel.isInitialized.collectAsStateWithLifecycle()
            if (!isInitialized) return@setContent

            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()
            val xraySettings by viewModel.xraySettings.collectAsStateWithLifecycle()
            val privacyMode by viewModel.privacyMode.collectAsStateWithLifecycle()

            WireturnTheme(themeMode = themeMode, dynamicColor = dynamicTheme) {
                RuleEditScreen(
                    rule = rule,
                    isNew = isNew,
                    dpiBypassOn = xraySettings.dpiBypass,
                    privacyMode = privacyMode,
                    onDone = { edited ->
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_RULE, edited.toJson()))
                        finish()
                    },
                    onDelete = {
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_DELETED_ID, rule.id))
                        finish()
                    },
                    onBack = { finish() }
                )
            }
        }
    }

    private var newId: String? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        newId?.let { outState.putString(STATE_NEW_ID, it) }
    }

    /** Edits the rule given, or a new one for null. */
    object Edit : ActivityResultContract<RoutingRule?, RuleEditResult?>() {
        override fun createIntent(context: Context, input: RoutingRule?): Intent =
            Intent(context, RuleEditActivity::class.java).apply {
                input?.let { putExtra(EXTRA_RULE, it.toJson()) }
            }

        override fun parseResult(resultCode: Int, intent: Intent?): RuleEditResult? {
            if (resultCode != RESULT_OK || intent == null) return null
            intent.getStringExtra(EXTRA_DELETED_ID)?.let { return RuleEditResult.Deleted(it) }
            return RoutingRule.fromJson(intent.getStringExtra(EXTRA_RULE))?.let(RuleEditResult::Saved)
        }
    }

    private companion object {
        const val EXTRA_RULE = "routing_rule"
        const val EXTRA_DELETED_ID = "routing_rule_deleted"
        const val STATE_NEW_ID = "routing_rule_new_id"
    }
}
