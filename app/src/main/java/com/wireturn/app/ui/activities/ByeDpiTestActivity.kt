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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.ui.screens.ByeDpiTestScreen
import com.wireturn.app.ui.theme.WireturnTheme
import com.wireturn.app.viewmodel.MainViewModel

/** The ByeDPI strategy finder: opened with the strategy now in the field, returns the one applied. */
class ByeDpiTestActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val currentArgs = intent.getStringExtra(EXTRA_ARGS).orEmpty()

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()

            WireturnTheme(themeMode = themeMode, dynamicColor = dynamicTheme) {
                ByeDpiTestScreen(
                    currentArgs = currentArgs,
                    onApply = { args ->
                        setResult(RESULT_OK, Intent().putExtra(EXTRA_ARGS, args))
                        finish()
                    },
                    onBack = { finish() }
                )
            }
        }
    }

    /** In: the strategy now set (tried first). Out: the one picked, or null. */
    object PickStrategy : ActivityResultContract<String, String?>() {
        override fun createIntent(context: Context, input: String): Intent =
            Intent(context, ByeDpiTestActivity::class.java).putExtra(EXTRA_ARGS, input)

        override fun parseResult(resultCode: Int, intent: Intent?): String? =
            intent?.getStringExtra(EXTRA_ARGS)?.takeIf { resultCode == RESULT_OK }
    }

    private companion object {
        const val EXTRA_ARGS = "byedpi_args"
    }
}
