package com.example.mssgr

import android.util.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.EglBase
import org.webrtc.VideoTrack

sealed class CallState {
    object Idle : CallState()
    object WaitingForOther : CallState()
    object Connecting : CallState()
    object Connected : CallState()
    data class Ended(val reason: String = "") : CallState()
}

class CallManager(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val connectionState: StateFlow<ConnectionState>,
    private val username: () -> String,
    private val credentials: suspend () -> TurnServerCredentials,
    private val sendJson: (JSONObject) -> Boolean
) {
    private val TAG = "MosquitoCalls"
    private var negotiationWatchdog: Job? = null
    private var recoveryJob: Job? = null
    private val _reconnecting = MutableStateFlow(false)
    val reconnecting: StateFlow<Boolean> = _reconnecting
    private var joined = false
    @Volatile private var callGeneration = 0
    private var turnCredentialJob: Job? = null
    @Volatile private var activeTurnCredentials: TurnServerCredentials? = null
    private val _callState = MutableStateFlow<CallState>(CallState.Idle)
    val callState: StateFlow<CallState> = _callState

    private val _speakerphoneEnabled = MutableStateFlow(false)
    val speakerphoneEnabled: StateFlow<Boolean> = _speakerphoneEnabled

    private val _microphoneMuted = MutableStateFlow(false)
    val microphoneMuted: StateFlow<Boolean> = _microphoneMuted

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack

    private val _isScreenSharing = MutableStateFlow(false)
    val isScreenSharing: StateFlow<Boolean> = _isScreenSharing

    private val _screenShareError = MutableStateFlow<String?>(null)
    val screenShareError: StateFlow<String?> = _screenShareError

    private val _activeCallPartner = MutableStateFlow<String?>(null)
    val activeCallPartner: StateFlow<String?> = _activeCallPartner

    @Volatile private var currentCallPartner: String? = null
    @Volatile private var webRtcManager: WebRTCManager? = null
    private val pendingIceCandidates = mutableListOf<IceCandidate>()
    @Volatile private var pendingRemoteOffer: String? = null

    fun onSocketLost() {
        if (currentCallPartner == null) return
        joined = false
        if (_callState.value == CallState.WaitingForOther) {
            _reconnecting.value = true
            pendingRemoteOffer = null
            pendingIceCandidates.clear()
            turnCredentialJob?.cancel()
            activeTurnCredentials = null
        } else {
            recover()
        }
    }

    fun onSocketRejected(code: Int) {
        if (currentCallPartner == null) return
        val reason = if (code == 1008) "Выполнен вход на другом устройстве."
            else "Сервер закрыл соединение ($code)."
        finishCall(reason, notify = false)
    }

    fun onSocketOpen() {
        val partner = currentCallPartner ?: return
        if (_callState.value == CallState.WaitingForOther) {
            if (turnCredentialJob?.isActive != true) prepareCall(partner)
        } else {
            requestRejoin(partner)
        }
    }

    private fun requestRejoin(partner: String) {
        if (connectionState.value != ConnectionState.Connected) return
        sendJson(JSONObject().put("type", "call_join").put("to", partner))
    }

    private fun onTransportConnected() {
        if (!joined) return
        recoveryJob?.cancel()
        negotiationWatchdog?.cancel()
        _reconnecting.value = false
        webRtcManager?.setRecovering(false)
        _callState.value = CallState.Connected
    }

    private fun recover(immediate: Boolean = false) {
        val partner = currentCallPartner ?: return
        webRtcManager?.setRecovering(true)
        if (recoveryJob?.isActive == true) return
        negotiationWatchdog?.cancel()
        _reconnecting.value = true
        // One rate-limited retry loop per call, even if ICE and the socket fail together.
        recoveryJob = scope.launch {
            if (!immediate) delay(3_000)
            var attempt = 0
            while (isActive && partner == currentCallPartner) {
                if (_callState.value != CallState.WaitingForOther || turnCredentialJob?.isActive != true) {
                    requestRejoin(partner)
                }
                delay(rejoinDelayMillis(attempt++))
            }
        }
    }

    private fun resumeNegotiation(manager: WebRTCManager) {
        val turn = activeTurnCredentials
        if (turn != null && needsTurnRefresh(turn.expiresAt, System.currentTimeMillis() / 1000L)
            && turnCredentialJob?.isActive != true) {
            turnCredentialJob = scope.launch {
                try {
                    val refreshed = credentials()
                    if (manager !== webRtcManager) return@launch
                    manager.updateTurn(refreshed)
                    activeTurnCredentials = refreshed
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w(TAG, "TURN refresh failed, retrying with existing ICE servers", failure)
                }
                if (manager === webRtcManager) manager.restartIce()
            }
        } else if (turnCredentialJob?.isActive != true) {
            manager.restartIce()
        }
    }

    fun handleSignal(json: JSONObject) {
        val partner = currentCallPartner ?: return
        if (!acceptsSignal(partner, json.optString("from"), json.optString("with"))) return
        when (val type = json.optString("type")) {
            "call_started" -> {
                joined = true
                webRtcManager?.let { manager ->
                    // A rejoin acknowledges signaling only. Wait for the new
                    // SDP exchange or an actual transport recovery.
                    resumeNegotiation(manager)
                    return
                }
                if (_callState.value != CallState.WaitingForOther) return
                _callState.value = CallState.Connecting
                watchNegotiation(partner)
                val expiry = activeTurnCredentials?.expiresAt ?: 0L
                if (needsTurnRefresh(expiry, System.currentTimeMillis() / 1000L)) {
                    prepareCall(partner, started = true)
                } else startWebRtc(partner)
            }
            "call_offer" -> {
                val sdp = json.optString("sdp")
                if (sdp.isNotBlank()) {
                    val manager = webRtcManager
                    if (manager == null) pendingRemoteOffer = sdp
                    else manager.onRemoteOffer(sdp)
                }
            }
            "call_answer" -> {
                val sdp = json.optString("sdp")
                if (sdp.isNotBlank()) webRtcManager?.onRemoteAnswer(sdp)
            }
            "ice_candidate" -> {
                val value = json.optString("candidate")
                if (value.isBlank()) return
                val candidate = IceCandidate(
                    json.optString("sdpMid").takeIf { it.isNotBlank() },
                    json.optInt("sdpMLineIndex"),
                    value
                )
                val manager = webRtcManager
                if (manager != null) manager.addIceCandidate(candidate)
                else if (pendingIceCandidates.size < 256) pendingIceCandidates.add(candidate)
            }
            "call_ended", "call_leave", "call_error", "call_disconnected", "user_disconnected", "error" -> {
                val reason = json.optString("reason").ifBlank { json.optString("message") }
                if (isExplicitHangup(type, reason)) {
                    finishCall(reason.ifBlank { "Звонок завершён" }, notify = false)
                } else {
                    joined = false
                    recover()
                }
            }
        }
    }

    private fun watchNegotiation(partner: String) {
        negotiationWatchdog?.cancel()
        negotiationWatchdog = scope.launch {
            delay(15_000)
            if (partner == currentCallPartner && _callState.value == CallState.Connecting) {
                recover(immediate = true)
            }
        }
    }

    private fun startWebRtc(partner: String) {
        if (partner.isBlank() || partner != currentCallPartner) return
        if (webRtcManager != null) return

        _callState.value = CallState.Connecting
        val turnCredentials = activeTurnCredentials
        if (turnCredentials == null || turnCredentials.expiresAt <= System.currentTimeMillis() / 1000L) {
            prepareCall(partner, started = true)
            return
        }

        val generation = callGeneration
        fun signal(frame: JSONObject) {
            scope.launch {
                if (generation == callGeneration && currentCallPartner == partner && !sendJson(frame)) {
                    joined = false
                    recover()
                }
            }
        }

        val manager = try {
            WebRTCManager(
                localUsername = username(),
                remoteUsername = partner,
                turnCredentials = turnCredentials,
                onLocalOfferGenerated = { sdp ->
                    signal(JSONObject().put("type", "call_offer").put("to", partner).put("sdp", sdp))
                },
                onLocalAnswerGenerated = { sdp ->
                    signal(JSONObject().put("type", "call_answer").put("to", partner).put("sdp", sdp))
                },
                onLocalIceCandidate = { candidate ->
                    signal(
                        JSONObject()
                            .put("type", "ice_candidate")
                            .put("to", partner)
                            .put("candidate", candidate.sdp)
                            .put("sdpMid", candidate.sdpMid)
                            .put("sdpMLineIndex", candidate.sdpMLineIndex)
                    )
                },
                onConnectionInterrupted = { failed ->
                    if (generation == callGeneration && currentCallPartner == partner) {
                        recover(immediate = failed)
                    }
                },
                onConnectionEstablished = {
                    if (generation == callGeneration && currentCallPartner == partner) {
                        onTransportConnected()
                    }
                },
                onRemoteVideoTrackChanged = { track ->
                    if (generation == callGeneration && currentCallPartner == partner) _remoteVideoTrack.value = track
                },
                onLocalScreenShareChanged = { sharing ->
                    if (generation == callGeneration && currentCallPartner == partner) _isScreenSharing.value = sharing
                },
                onScreenShareError = { message ->
                    if (generation == callGeneration && currentCallPartner == partner) _screenShareError.value = message
                },
                onError = { message ->
                    // Never dispose PeerConnection on its native callback thread.
                    scope.launch(Dispatchers.Main) {
                        if (generation == callGeneration && currentCallPartner == partner) {
                            finishCall(message)
                        }
                    }
                }
            )
        } catch (exception: Exception) {
            finishCall("Ошибка подготовки WebRTC: ${exception.message}")
            return
        } catch (error: LinkageError) {
            finishCall("Не удалось загрузить WebRTC: ${error.message}")
            return
        }

        webRtcManager = manager
        try {
            manager.startCall()
            manager.setMicrophoneMuted(_microphoneMuted.value)
            CallAudioRouter.reapply(App.instance)
            pendingRemoteOffer?.let(manager::onRemoteOffer)
            pendingRemoteOffer = null
            pendingIceCandidates.forEach(manager::addIceCandidate)
            pendingIceCandidates.clear()
        } catch (exception: Exception) {
            finishCall("Ошибка запуска WebRTC: ${exception.message}")
        } catch (error: LinkageError) {
            finishCall("Ошибка загрузки WebRTC: ${error.message}")
        }
    }

    fun joinCall(other: String) {
        if (other.isBlank() ||
            (_callState.value != CallState.Idle && _callState.value !is CallState.Ended)) return

        callGeneration++
        disposeWebRtc()
        pendingIceCandidates.clear()
        pendingRemoteOffer = null
        activeTurnCredentials = null
        turnCredentialJob?.cancel()
        currentCallPartner = other
        // Keep this value set for the entire call. MainActivity uses it to decide
        // whether destroying the Activity may close the signaling socket.
        _activeCallPartner.value = other
        _speakerphoneEnabled.value = false
        _microphoneMuted.value = false
        _remoteVideoTrack.value = null
        _isScreenSharing.value = false
        _screenShareError.value = null

        try {
            // Start the foreground service while the call screen is visible and the
            // microphone permission has already been granted by Android.
            CallAudioRouter.start(App.instance, useSpeakerphone = false)
            CallForegroundService.start(App.instance, other)
        } catch (exception: Exception) {
            Log.e(TAG, "Could not start the foreground call service", exception)
            currentCallPartner = null
            stopCallForegroundSession()
            _callState.value = CallState.Ended(
                "Не удалось запустить фоновый звонок: ${exception.message ?: exception.javaClass.simpleName}"
            )
            return
        }

        _callState.value = CallState.WaitingForOther
        prepareCall(other)
    }

    private fun prepareCall(other: String, started: Boolean = false) {
        turnCredentialJob?.cancel()
        turnCredentialJob = scope.launch {
            var attempt = 0
            while (isActive) {
                connectionState.first { it == ConnectionState.Connected }
                try {
                    val turn = credentials()
                    if (currentCallPartner != other || !isActive) return@launch
                    if (turn.expiresAt <= System.currentTimeMillis() / 1000L) {
                        throw java.io.IOException("Expired TURN credentials")
                    }
                    activeTurnCredentials = turn
                    if (started) {
                        startWebRtc(other)
                        return@launch
                    }
                    if (sendJson(JSONObject().put("type", "call_join").put("to", other))) {
                        _reconnecting.value = recoveryJob?.isActive == true
                        return@launch
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (failure !is java.io.IOException) {
                        finishCall("Не удалось начать звонок: ${failure.message ?: "ошибка сервера"}")
                        return@launch
                    }
                    _reconnecting.value = true
                    Log.w(TAG, "Retrying TURN request after connection failure")
                }
                delay(reconnectDelayMillis(attempt++))
            }
        }
    }

    fun leaveCall() = finishCall(null)

    private fun finishCall(reason: String?, notify: Boolean = true) {
        callGeneration++
        recoveryJob?.cancel()
        _reconnecting.value = false
        joined = false
        negotiationWatchdog?.cancel()
        turnCredentialJob?.cancel()
        val partner = currentCallPartner
        currentCallPartner = null
        if (notify && partner != null) sendJson(JSONObject().put("type", "call_leave").put("to", partner))
        disposeWebRtc()
        pendingIceCandidates.clear()
        pendingRemoteOffer = null
        activeTurnCredentials = null
        _callState.value = if (reason == null) CallState.Idle else CallState.Ended(reason)
        stopCallForegroundSession()
    }

    fun toggleMicrophone() {
        val muted = !_microphoneMuted.value
        _microphoneMuted.value = muted
        webRtcManager?.setMicrophoneMuted(muted)
    }

    fun toggleSpeakerphone() {
        val enabled = !_speakerphoneEnabled.value
        _speakerphoneEnabled.value = enabled
        CallAudioRouter.setSpeakerphoneEnabled(App.instance, enabled)
    }

    private fun stopCallForegroundSession() {
        CallForegroundService.stop(App.instance)
        CallAudioRouter.stop(App.instance)
        _speakerphoneEnabled.value = false
        _microphoneMuted.value = false
        _remoteVideoTrack.value = null
        _isScreenSharing.value = false
        _screenShareError.value = null
        _activeCallPartner.value = null
    }

    fun startScreenShare(intent: android.content.Intent) {
        val manager = webRtcManager ?: return
        _screenShareError.value = null
        try {
            CallForegroundService.enableMediaProjection(App.instance) { ready ->
                if (manager !== webRtcManager) return@enableMediaProjection
                if (ready) manager.startScreenCapture(intent)
                else _screenShareError.value = "Android не разрешил захват экрана."
            }
        } catch (_: RuntimeException) {
            _screenShareError.value = "Не удалось запустить службу демонстрации экрана."
        }
    }

    fun stopScreenShare() {
        webRtcManager?.stopScreenCapture()
        _isScreenSharing.value = false
    }

    fun remoteVideoEglContext(): EglBase.Context? = webRtcManager?.eglBaseContext

    fun clearScreenShareError() {
        _screenShareError.value = null
    }

    private fun disposeWebRtc() {
        runCatching { webRtcManager?.dispose() }
            .onFailure { Log.w(TAG, "WebRTC cleanup failed", it) }
        webRtcManager = null
    }

}
