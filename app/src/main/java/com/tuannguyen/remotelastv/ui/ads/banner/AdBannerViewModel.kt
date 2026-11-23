package com.tuannguyen.remotelastv.ui.ads.banner

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.tuannguyen.remotelastv.BuildConfig
import com.tuannguyen.remotelastv.data.ads.AdsInitializer
import com.tuannguyen.remotelastv.domain.repository.PremiumRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import jakarta.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class AdBannerViewModel @Inject constructor(
    adsInitializer: AdsInitializer,
    premiumRepository: PremiumRepository,
) : ViewModel() {

    val adsReady: StateFlow<Boolean> = adsInitializer.ready

    private val _canShowAds = MutableStateFlow(false)
    val canShowAds: StateFlow<Boolean> = _canShowAds.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private var adView: AdView? = null
    private var widthDp: Int = -1
    private var retryJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                premiumRepository.hasSyncedPremiumStatus,
                premiumRepository.premiumStatus,
            ) { hasSyncedStatus, status ->
                hasSyncedStatus && !status.isPremium
            }.collect { canShowAds ->
                _canShowAds.value = canShowAds
                if (!canShowAds) releaseAdView()
            }
        }
    }

    /**
     * Returns (or lazily creates) the [AdView] for the given [activityContext] and [screenWidthDp].
     *
     * Must be called with an **Activity** context so AdMob can resolve window metrics for
     * adaptive banner sizing and produce accurate ad requests.
     */
    fun getOrCreate(activityContext: Context, screenWidthDp: Int): AdView? {
        if (!_canShowAds.value) return null

        val existing = adView
        if (existing != null && widthDp == screenWidthDp) return existing

        cancelRetry()
        existing?.destroy()
        _loaded.value = false
        widthDp = screenWidthDp

        val newAdView = AdView(activityContext).apply {
            setAdSize(
                AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(
                    activityContext,
                    screenWidthDp,
                )
            )
            adUnitId = BuildConfig.ADMOB_HOME_BANNER_AD_UNIT_ID
        }
        adView = newAdView
        newAdView.adListener = object : AdListener() {
            override fun onAdLoaded() {
                if (adView !== newAdView) return
                cancelRetry()
                _loaded.value = true
            }

            override fun onAdFailedToLoad(error: LoadAdError) {
                if (adView !== newAdView) return
                Log.e(
                    TAG,
                    "Banner ad failed to load (code=${error.code}, domain=${error.domain}): ${error.message}",
                )
                scheduleRetry(newAdView)
            }
        }
        newAdView.loadAd(AdRequest.Builder().build())
        return newAdView
    }

    private fun scheduleRetry(target: AdView) {
        cancelRetry()
        retryJob = viewModelScope.launch {
            delay(RETRY_DELAY_MILLIS)
            if (adView === target && _canShowAds.value) {
                target.loadAd(AdRequest.Builder().build())
            }
        }
    }

    private fun releaseAdView() {
        cancelRetry()
        adView?.destroy()
        adView = null
        widthDp = -1
        _loaded.value = false
    }

    private fun cancelRetry() {
        retryJob?.cancel()
        retryJob = null
    }

    override fun onCleared() {
        releaseAdView()
    }

    private companion object {
        const val TAG = "AdBannerViewModel"
        // Give AdMob enough time to recover inventory between retries.
        const val RETRY_DELAY_MILLIS = 60_000L
    }
}
