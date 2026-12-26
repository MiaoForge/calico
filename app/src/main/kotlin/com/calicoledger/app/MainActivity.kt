package com.calicoledger.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.calicoledger.app.data.ThemeMode
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.app.ui.CalicoAppShell
import com.calicoledger.app.ui.components.launchSettingsIntentWithFallback
import com.calicoledger.app.ui.onboarding.OnboardingScreen
import com.calicoledger.app.ui.onboarding.OnboardingViewModel
import com.calicoledger.app.ui.theme.CalicoTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesRepository: UserPreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by preferencesRepository.preferences.collectAsState(initial = null)
            val currentPrefs = prefs
            val darkTheme = when (currentPrefs?.themeMode ?: ThemeMode.SYSTEM) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            CalicoTheme(darkTheme = darkTheme) {
                if (currentPrefs == null) {
                    Box(modifier = Modifier.fillMaxSize().background(CalicoTheme.colors.canvas))
                } else if (!currentPrefs.hasCompletedOnboarding) {
                    val context = LocalContext.current
                    val onboardingViewModel: OnboardingViewModel = hiltViewModel()
                    val onboardingState by onboardingViewModel.uiState.collectAsState()
                    OnboardingScreen(
                        state = onboardingState,
                        onRefreshPermissions = onboardingViewModel::refreshPermissions,
                        onSelectPrimaryCurrency = onboardingViewModel::setPrimaryCurrency,
                        onSelectSecondaryCurrency = onboardingViewModel::setSecondaryCurrency,
                        onBudgetInputChange = onboardingViewModel::setBudgetInput,
                        onRequestChannelSettings = { channel ->
                            launchSettingsIntentWithFallback(
                                context = context,
                                primaryIntent = onboardingViewModel.createSettingsIntent(channel),
                                fallbackIntent = onboardingViewModel.createFallbackSettingsIntent(channel),
                            )
                        },
                        onOpenAppDetailsSettings = {
                            launchSettingsIntentWithFallback(
                                context = context,
                                primaryIntent = onboardingViewModel.createAppDetailsSettingsIntent(),
                            )
                        },
                        onSmsPermissionResult = onboardingViewModel::onSmsPermissionResult,
                        onDismissSmsDeniedDialog = onboardingViewModel::dismissSmsDeniedDialog,
                        onIncludeSampleDataChange = onboardingViewModel::setIncludeSampleData,
                        onDismissStatus = onboardingViewModel::dismissStatus,
                        onNextStep = onboardingViewModel::nextStep,
                        onPreviousStep = onboardingViewModel::previousStep,
                        onSkip = onboardingViewModel::skipOnboarding,
                        onComplete = onboardingViewModel::completeOnboarding,
                    )
                } else {
                    CalicoAppShell()
                }
            }
        }
    }
}
