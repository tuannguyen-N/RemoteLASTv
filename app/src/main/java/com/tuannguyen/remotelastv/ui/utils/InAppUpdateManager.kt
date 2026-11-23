package com.tuannguyen.remotelastv.ui.utils

import android.content.Context
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class InAppUpdateManager(
    context: Context,
    private val launcher: ActivityResultLauncher<IntentSenderRequest>,
) {
    private val manager = AppUpdateManagerFactory.create(context)

    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate = _availableUpdate.asStateFlow()

    private val _readyToInstall = MutableStateFlow(false)
    val readyToInstall = _readyToInstall.asStateFlow()

    private val listener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) _readyToInstall.value = true
    }

    fun start() = manager.registerListener(listener)
    fun stop() = manager.unregisterListener(listener)

    fun check() {
        manager.appUpdateInfo
            .addOnSuccessListener { info ->
                if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    _readyToInstall.value = true
                    return@addOnSuccessListener
                }
                when (info.updateAvailability()) {
                    UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS ->
                        launch(info, AppUpdateType.IMMEDIATE)

                    UpdateAvailability.UPDATE_AVAILABLE -> when {
                        info.updatePriority() >= 4 &&
                                info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) ->
                            launch(info, AppUpdateType.IMMEDIATE)

                        info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) ->
                            _availableUpdate.value = info
                    }
                }
            }
            .addOnFailureListener { Log.w("InAppUpdate", "check failed", it) }
    }

    fun startFlexible(info: AppUpdateInfo) {
        _availableUpdate.value = null
        launch(info, AppUpdateType.FLEXIBLE)
    }

    fun dismissPrompt() { _availableUpdate.value = null }

    private fun launch(info: AppUpdateInfo, type: Int) {
        manager.startUpdateFlowForResult(
            info, launcher, AppUpdateOptions.newBuilder(type).build()
        )
    }

    fun completeFlexibleUpdate() = manager.completeUpdate()
}