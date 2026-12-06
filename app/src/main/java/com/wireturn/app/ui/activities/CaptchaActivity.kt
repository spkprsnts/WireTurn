package com.wireturn.app.ui.activities

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.ui.screens.CaptchaWebViewDialog
import com.wireturn.app.ui.theme.WireturnTheme
import com.wireturn.app.viewmodel.MainViewModel

class CaptchaActivity : AppCompatActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val currentUrl = androidx.compose.runtime.mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        splashScreen.setKeepOnScreenCondition { !viewModel.isInitialized.value }
        currentUrl.value = intent.getStringExtra("CAPTCHA_URL") ?: ""

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()
            val captchaSession by com.wireturn.app.CoreServiceState.captchaSession.collectAsStateWithLifecycle()

            // Закрываем окно, если ядро сообщило, что капча больше не нужна (решена или ошибка)
            androidx.compose.runtime.LaunchedEffect(captchaSession) {
                if (captchaSession == null) {
                    finish()
                }
            }

            WireturnTheme(themeMode = themeMode, dynamicColor = dynamicTheme) {
                androidx.compose.runtime.key(captchaSession?.sessionId) {
                    val session = captchaSession
                    val userScriptUrl = session?.userScriptUrl
                    if (session != null && userScriptUrl != null) {
                        // Turnable's manual captcha: the VK call page with its userscript.
                        com.wireturn.app.ui.screens.TurnableCaptchaDialog(
                            callUrl = session.url,
                            userScriptUrl = userScriptUrl,
                            onDismiss = { finish() }
                        )
                    } else if (session?.yandexCheckTransport != null) {
                        // OpenFlux's Yandex check: the carrier's document page.
                        com.wireturn.app.ui.screens.YandexCheckDialog(
                            docUrl = session.url,
                            onCookies = { jar, passed ->
                                viewModel.submitYandexCheck(session, jar, passed)
                                if (passed) finish()
                            },
                            onDismiss = { finish() }
                        )
                    } else {
                        CaptchaWebViewDialog(
                            viewModel = viewModel,
                            captchaUrl = captchaSession?.url ?: currentUrl.value,
                            // Only the window closes - the core keeps waiting until its own timeout,
                            // and HomeScreen's captcha card opens it again meanwhile.
                            onDismiss = { finish() },
                            onSuccess = { token ->
                                captchaSession?.sessionId?.let {
                                    viewModel.submitCaptchaResult(
                                        it,
                                        token
                                    )
                                }
                                // Закрываем окно локально как только WebView обнаружил успех.
                                // MainActivity не откроет его повторно благодаря lastHandledCaptchaSessionId.
                                runOnUiThread { finish() }
                            },
                            useNativeBridge = captchaSession?.needsResultToken == true
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newUrl = intent.getStringExtra("CAPTCHA_URL") ?: ""
        if (newUrl.isNotBlank() && newUrl != currentUrl.value) {
            currentUrl.value = newUrl
        }
    }
}
