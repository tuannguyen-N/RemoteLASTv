package com.tuannguyen.remotelastv.ui.main

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tuannguyen.remotelastv.BuildConfig
import com.tuannguyen.remotelastv.R
import com.tuannguyen.remotelastv.data.ads.AdsConsentManager
import com.tuannguyen.remotelastv.data.ads.AdsInitializer
import com.tuannguyen.remotelastv.data.ads.InterstitialAdsManager
import com.tuannguyen.remotelastv.ui.common.LocalHapticEnabled
import com.tuannguyen.remotelastv.ui.common.LocalHoldToRepeatEnabled
import com.tuannguyen.remotelastv.ui.home.components.UpdateDialog
import com.tuannguyen.remotelastv.ui.navigation.AppNavHost
import com.tuannguyen.remotelastv.ui.theme.RemoteLASTvTheme
import com.tuannguyen.remotelastv.ui.utils.InAppUpdateManager
import dagger.hilt.android.AndroidEntryPoint
import jakarta.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    @Inject
    lateinit var consentManager: AdsConsentManager

    @Inject
    lateinit var adsInitializer: AdsInitializer

    @Inject
    lateinit var interstitialAdsManager: InterstitialAdsManager

    private val updateLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->

    }

    private val updateManager by lazy { InAppUpdateManager(this, updateLauncher) }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateManager.start()
        enableEdgeToEdge()
        setContent {
            val mainViewModel: MainViewModel = hiltViewModel()
            val isHapticEnabled by mainViewModel.isHapticEnabled.collectAsStateWithLifecycle()
            val isSmoothPressEnabled by mainViewModel.isSmoothPressEnabled.collectAsStateWithLifecycle()
            val adsReady by adsInitializer.ready.collectAsStateWithLifecycle()

            LaunchedEffect(adsReady) {
                if (adsReady) interstitialAdsManager.load()
            }

            RemoteLASTvTheme {
                CompositionLocalProvider(
                    LocalHapticEnabled provides isHapticEnabled,
                    LocalHoldToRepeatEnabled provides isSmoothPressEnabled
                ) {
                    val snackbarHostState = remember { SnackbarHostState() }
                    val ready by updateManager.readyToInstall.collectAsStateWithLifecycle()

                    val availableUpdate by updateManager.availableUpdate.collectAsStateWithLifecycle()

                    availableUpdate?.let { info ->
                        UpdateDialog(
                            currentVersion = BuildConfig.VERSION_NAME,
                            latestVersion = stringResource(
                                R.string.update_build_version,
                                info.availableVersionCode(),
                            ),
                            onUpdate = { updateManager.startFlexible(info) },
                            onDismiss = updateManager::dismissPrompt,
                        )
                    }

                    LaunchedEffect(ready) {
                        if (ready) {
                            val r = snackbarHostState.showSnackbar(
                                message = getString(R.string.update_download_complete),
                                actionLabel = getString(R.string.update_install),
                                duration = SnackbarDuration.Indefinite,
                            )
                            if (r == SnackbarResult.ActionPerformed) {
                                updateManager.completeFlexibleUpdate()
                            }
                        }
                    }

                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) }
                    ) {padding ->
                        AppNavHost()
                    }
                }
            }
        }

        adsInitializer.initializeIfAllowed()

        if (savedInstanceState == null) {
            consentManager.gatherConsent(this) {
                adsInitializer.initializeIfAllowed()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateManager.check()
    }

    override fun onDestroy() {
        updateManager.stop()
        super.onDestroy()
    }
}