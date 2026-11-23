package com.tuannguyen.remotelastv.domain.model

object InterstitialAdPolicy {
    const val COOLDOWN_MILLIS = 2 * 60 * 1000L
    const val HOME_CYCLE_MILLIS = 3 * 60 * 1000L
    const val HOME_IDLE_MILLIS = 5 * 1000L
    const val HOME_AD_POLL_MILLIS = 10 * 1000L
    const val HOME_LOAD_RETRY_MILLIS = 60 * 1000L
}
