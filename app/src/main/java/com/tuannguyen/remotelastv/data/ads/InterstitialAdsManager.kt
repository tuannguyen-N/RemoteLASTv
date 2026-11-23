package com.tuannguyen.remotelastv.data.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import com.tuannguyen.remotelastv.BuildConfig
import com.tuannguyen.remotelastv.data.di.ApplicationScope
import com.tuannguyen.remotelastv.data.local.PremiumLocalDataSource
import com.tuannguyen.remotelastv.domain.model.InterstitialAdPolicy
import com.tuannguyen.remotelastv.domain.repository.PremiumRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

@Singleton
class InterstitialAdsManager @Inject constructor(
    @param:ApplicationContext private val appContext: Context,
    premiumRepository: PremiumRepository,
    private val premiumLocalDataSource: PremiumLocalDataSource,
    @param:ApplicationScope private val appScope: CoroutineScope,
) {
    @Volatile
    private var canShowAds = false

    @Volatile
    private var loadRequested = false

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoading = false

    private var retryJob: Job? = null

    init {
        appScope.launch {
            combine(
                premiumRepository.hasSyncedPremiumStatus,
                premiumRepository.premiumStatus,
            ) { hasSyncedStatus, status ->
                hasSyncedStatus && !status.isPremium
            }.collect { canShow ->
                synchronized(this@InterstitialAdsManager) {
                    canShowAds = canShow
                    if (!canShow) {
                        interstitialAd = null
                        retryJob?.cancel()
                        retryJob = null
                    } else if (loadRequested) {
                        load()
                    }
                }
            }
        }
    }

    @Synchronized
    fun load() {
        loadRequested = true
        if (!canShowAds || isLoading || interstitialAd != null) return
        isLoading = true
        appScope.launch(Dispatchers.Main.immediate) {
            loadOnMainThread()
        }
    }

    private fun loadOnMainThread() {
        synchronized(this) {
            if (!canShowAds || interstitialAd != null) {
                isLoading = false
                return
            }
        }
        try {
            InterstitialAd.load(
                appContext,
                BuildConfig.ADMOB_INTERSTITIAL_AD_UNIT_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        synchronized(this@InterstitialAdsManager) {
                            isLoading = false
                            retryJob?.cancel()
                            retryJob = null
                            if (canShowAds) interstitialAd = ad
                        }
                    }

                    override fun onAdFailedToLoad(error: LoadAdError) {
                        synchronized(this@InterstitialAdsManager) {
                            isLoading = false
                            scheduleRetry()
                        }
                        Log.e(TAG, "Interstitial ad failed to load: code=${error.code} ${error.message}")
                    }
                },
            )
        } catch (error: RuntimeException) {
            synchronized(this) {
                isLoading = false
                scheduleRetry()
            }
            Log.e(TAG, "Could not load interstitial ad", error)
        }
    }

    @Synchronized
    fun showIfReady(
        context: Context,
        onAdShown: () -> Unit,
        onFinished: () -> Unit,
    ): Boolean {
        if (!canShowAds) return false

        val activity = context.findActivity() ?: return false

        // Cooldown is enforced by HomeViewModel via CastAdCounterRepository (persistent).
        // No redundant in-memory cooldown here to avoid blocking ads after app restarts.

        val ad = interstitialAd ?: run {
            load()
            return false
        }
        interstitialAd = null
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdShowedFullScreenContent() {
                appScope.launch {
                    try {
                        premiumLocalDataSource.incrementInterstitialAdCount()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        Log.e(TAG, "Failed to persist interstitial ad count", error)
                    }
                }
                onAdShown()
            }

            override fun onAdDismissedFullScreenContent() {
                load()
                onFinished()
            }

            override fun onAdFailedToShowFullScreenContent(error: AdError) {
                Log.e(TAG, "Interstitial ad failed to show: code=${error.code} ${error.message}")
                load()
                onFinished()
            }
        }
        return try {
            ad.show(activity)
            true
        } catch (error: RuntimeException) {
            Log.e(TAG, "Could not show interstitial ad", error)
            load()
            false
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private fun scheduleRetry() {
        if (!canShowAds || !loadRequested || retryJob?.isActive == true) return
        retryJob = appScope.launch {
            delay(InterstitialAdPolicy.HOME_LOAD_RETRY_MILLIS.milliseconds)
            synchronized(this@InterstitialAdsManager) {
                retryJob = null
                if (canShowAds && loadRequested) load()
            }
        }
    }

    private companion object {
        const val TAG = "InterstitialAdsManager"
    }
}
