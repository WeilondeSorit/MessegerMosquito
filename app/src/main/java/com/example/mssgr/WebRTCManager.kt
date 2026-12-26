package com.example.mssgr

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.Log
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.MediaStreamTrack
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

/** Owns all WebRTC native resources for one peer-to-peer call. */
class WebRTCManager(
    private val localUsername: String,
    private val remoteUsername: String,
    turnCredentials: TurnServerCredentials,
    private val onLocalOfferGenerated: (String) -> Unit,
    private val onLocalAnswerGenerated: (String) -> Unit,
    private val onLocalIceCandidate: (IceCandidate) -> Unit,
    private val onConnectionInterrupted: (failed: Boolean) -> Unit,
    private val onConnectionEstablished: () -> Unit,
    private val onRemoteVideoTrackChanged: (VideoTrack?) -> Unit,
    private val onLocalScreenShareChanged: (Boolean) -> Unit,
    private val onScreenShareError: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    private var peerConnection: PeerConnection? = null
    private var localAudioTrack: AudioTrack? = null
    private var localAudioSource: AudioSource? = null
    private var videoCapturer: ScreenCapturerAndroid? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoTrack: VideoTrack? = null
    private var videoSource: VideoSource? = null
    private var audioSender: RtpSender? = null
    private var videoSender: RtpSender? = null
    private var captureGeneration = 0
    private var screenQuality = ScreenQuality()
    private var appliedReduced: Boolean? = null
    private var recovering = false
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteDescriptionSet = false
    private var makingOffer = false
    private var applyingAnswer = false
    private var answering = false
    private var credentials = turnCredentials
    @Volatile private var disposed = false
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val queuedIceCandidates = mutableListOf<IceCandidate>()
    private val localCandidates = mutableListOf<IceCandidate>()
    private var localDescriptionSent = false

    private val eglDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { EglBase.create() }
    private val eglBase by eglDelegate
    val eglBaseContext: EglBase.Context get() = eglBase.eglBaseContext
    private val factoryDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) { createPeerConnectionFactory() }
    private val peerConnectionFactory by factoryDelegate

    // Keep public STUN servers as direct-connect options. Coturn credentials are short-lived
    // and are received from the authenticated Mosquito API; no permanent secret is in the app.
    private fun iceServers(turnCredentials: TurnServerCredentials) = buildList {
        add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer())
        turnCredentials.urls
            .map(String::trim)
            .filter { it.startsWith("turn:", ignoreCase = true) || it.startsWith("turns:", ignoreCase = true) }
            .distinct()
            .forEach { url ->
                add(
                    PeerConnection.IceServer.builder(url)
                        .setUsername(turnCredentials.username)
                        .setPassword(turnCredentials.credential)
                        .createIceServer()
                )
            }
    }

    // Both clients use the same ordinal comparison, so exactly one side creates the offer.
    private val isOfferer: Boolean
        get() = isOfferer(localUsername, remoteUsername)

    fun startCall() {
        if (disposed || peerConnection != null) return
        runSafely("startCall") {
            createPeerConnection()
            if (peerConnection == null) {
                reportError("Не удалось создать WebRTC-соединение.")
                return@runSafely
            }
            ensureAudioTrack()
            if (isOfferer) createOffer()
        }
    }

    private fun ensureAudioTrack() {
        if (disposed || localAudioTrack != null) return
        val source = peerConnectionFactory.createAudioSource(MediaConstraints())
        val track = peerConnectionFactory.createAudioTrack("mosquito-audio", source)
        val sender = peerConnection?.addTrack(track, listOf("mosquito-audio-stream"))
        if (sender == null) {
            track.dispose()
            source.dispose()
            reportError("Не удалось добавить аудиодорожку в WebRTC-соединение.")
            return
        }
        localAudioSource = source
        localAudioTrack = track
        audioSender = sender
    }

    fun onRemoteOffer(sdp: String) {
        if (disposed || sdp.isBlank()) return
        runSafely("onRemoteOffer", negotiation = true) {
            if (isOfferer) {
                Log.w(TAG, "Получено SDP-предложение от peer, который не должен его создавать.")
                return@runSafely
            }
            if (peerConnection == null) startCall()
            if (peerConnection == null) return@runSafely
            ensureAudioTrack()
            if (answering) return@runSafely
            answering = true
            localDescriptionSent = false
            remoteDescriptionSet = false
            peerConnection?.setRemoteDescription(object : SdpObserver {
                override fun onSetSuccess() {
                    if (disposed) return
                    main.post {
                        if (disposed) return@post
                        remoteDescriptionSet = true
                        publishNegotiatedRemoteVideoReceiver()
                        flushQueuedCandidates()
                        createAnswer()
                    }
                }

                override fun onSetFailure(error: String?) {
                    retryNegotiation("Не удалось применить удалённое SDP-предложение: $error")
                }

                override fun onCreateSuccess(description: SessionDescription?) = Unit
                override fun onCreateFailure(error: String?) = Unit
            }, SessionDescription(SessionDescription.Type.OFFER, sdp))
        }
    }

    fun onRemoteAnswer(sdp: String) {
        if (disposed || sdp.isBlank()) return
        runSafely("onRemoteAnswer", negotiation = true) {
            if (!isOfferer) {
                Log.w(TAG, "Получен SDP-ответ от peer, который не создавал предложение.")
                return@runSafely
            }
            val connection = peerConnection ?: run {
                Log.w(TAG, "Получен SDP-ответ до создания PeerConnection.")
                return@runSafely
            }
            if (applyingAnswer || connection.signalingState() != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
                return@runSafely
            }
            applyingAnswer = true
            connection.setRemoteDescription(object : SdpObserver {
                override fun onSetSuccess() {
                    if (disposed) return
                    main.post {
                        if (disposed) return@post
                        applyingAnswer = false
                        remoteDescriptionSet = true
                        publishNegotiatedRemoteVideoReceiver()
                        flushQueuedCandidates()
                        confirmTransportAfterAnswer()
                    }
                }

                override fun onSetFailure(error: String?) {
                    retryNegotiation("Не удалось применить SDP-ответ: $error")
                }

                override fun onCreateSuccess(description: SessionDescription?) = Unit
                override fun onCreateFailure(error: String?) = Unit
            }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
        }
    }

    fun addIceCandidate(candidate: IceCandidate) {
        if (disposed) return
        runSafely("addIceCandidate", negotiation = true) {
            if (remoteDescriptionSet && peerConnection != null) {
                peerConnection?.addIceCandidate(candidate)
            } else {
                if (queuedIceCandidates.size < 256) queuedIceCandidates.add(candidate)
            }
        }
    }

    private fun flushQueuedCandidates() {
        val connection = peerConnection ?: return
        queuedIceCandidates.toList().forEach { candidate ->
            connection.addIceCandidate(candidate)
        }
        queuedIceCandidates.clear()
    }

    fun setMicrophoneMuted(muted: Boolean) {
        runSafely("setMicrophoneMuted") {
            localAudioTrack?.setEnabled(!muted)
        }
    }

    /** Starts screen sharing after Android has granted MediaProjection permission. */
    fun startScreenCapture(permissionIntent: Intent): Boolean {
        if (disposed || videoCapturer != null) return false
        try {
            val context = App.instance
            checkNotNull(videoSender) { "Не удалось подключить видеоканал" }
            screenQuality = ScreenQuality()
            if (recovering) screenQuality.interrupted()
            applyScreenQuality()
            val source = checkNotNull(videoSource) { "Видеоканал недоступен" }
            val track = checkNotNull(videoTrack) { "Видеодорожка недоступна" }
            val generation = ++captureGeneration
            val capturer = ScreenCapturerAndroid(
                permissionIntent,
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        main.post {
                            if (generation == captureGeneration) stopScreenCapture()
                        }
                    }
                }
            )
            val textureHelper = SurfaceTextureHelper.create("MosquitoScreenCapture", eglBase.eglBaseContext)
                ?: error("Не удалось создать SurfaceTextureHelper.")
            videoCapturer = capturer
            surfaceTextureHelper = textureHelper
            capturer.initialize(textureHelper, context, source.capturerObserver)
            val metrics = context.resources.displayMetrics
            val scale = minOf(1f, 1280f / maxOf(metrics.widthPixels, metrics.heightPixels))
            fun even(px: Int) = ((px * scale).toInt() / 2 * 2).coerceAtLeast(2)
            capturer.startCapture(even(metrics.widthPixels), even(metrics.heightPixels), 20)
            check(track.setEnabled(true)) { "Не удалось включить видеодорожку." }
            main.postDelayed(sampleQuality, 3_000)
            runCatching { onLocalScreenShareChanged.invoke(true) }
            return true
        } catch (exception: Exception) {
            stopScreenCapture()
            reportScreenShareError("Не удалось запустить демонстрацию экрана: ${exception.message ?: exception.javaClass.simpleName}")
            return false
        } catch (error: LinkageError) {
            stopScreenCapture()
            reportScreenShareError("Не удалось загрузить компоненты демонстрации экрана: ${error.message ?: error.javaClass.simpleName}")
            return false
        }
    }

    fun setRecovering(value: Boolean) {
        recovering = value
        if (value && videoCapturer != null) {
            screenQuality.interrupted()
            applyScreenQuality()
        }
    }

    // Adjust the encoder in place. Recreating the capturer would require fresh
    // MediaProjection consent and interrupt the remote viewer.
    private fun applyScreenQuality() {
        val sender = videoSender ?: return
        val reduced = screenQuality.reduced
        if (appliedReduced == reduced) return
        try {
            val parameters = sender.parameters
            parameters.encodings.forEach {
                it.maxFramerate = if (reduced) 10 else 20
                it.maxBitrateBps = if (reduced) 400_000 else 1_500_000
                it.scaleResolutionDownBy = if (reduced) 2.0 else 1.0
            }
            if (sender.setParameters(parameters)) appliedReduced = reduced
            else Log.w(TAG, "Screen encoder limits unavailable")
        } catch (failure: RuntimeException) {
            Log.w(TAG, "Could not adjust screen encoder", failure)
        }
    }

    private val sampleQuality = object : Runnable {
        override fun run() {
            if (disposed || videoCapturer == null) return
            val generation = captureGeneration
            if (!recovering) {
                peerConnection?.getStats { report ->
                    val stats = report.statsMap
                    val transport = stats.values.firstOrNull {
                        it.type == "transport" && it.members["selectedCandidatePairId"] != null
                    }
                    val pair = stats[transport?.members?.get("selectedCandidatePairId") as? String]?.members
                    val bitrate = (pair?.get("availableOutgoingBitrate") as? Number)?.toDouble()
                    val rtt = (pair?.get("currentRoundTripTime") as? Number)?.toDouble()
                    main.post {
                        if (disposed || recovering || generation != captureGeneration) return@post
                        screenQuality.sample(bitrate, rtt)
                        applyScreenQuality()
                    }
                }
            }
            main.postDelayed(this, 3_000)
        }
    }

    fun stopScreenCapture() {
        main.removeCallbacks(sampleQuality)
        appliedReduced = null
        captureGeneration++
        videoTrack?.setEnabled(false)
        val capturer = videoCapturer
        videoCapturer = null
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }

        val textureHelper = surfaceTextureHelper
        surfaceTextureHelper = null
        runCatching { textureHelper?.dispose() }
        runCatching { onLocalScreenShareChanged.invoke(false) }
    }

    private fun updateRemoteVideoTrack(track: VideoTrack?) {
        if (remoteVideoTrack === track) return
        remoteVideoTrack = track
        runCatching { onRemoteVideoTrackChanged.invoke(track) }
    }

    private fun publishNegotiatedRemoteVideoReceiver() {
        // A transceiver allocated before the remote offer is not necessarily
        // the one matched to the video m-line on the answering peer.
        // getTransceivers disposes the previous Java receiver wrappers. Keep
        // the same track (and its attached video sink) across ICE restarts.
        if (remoteVideoTrack != null) return
        val video = peerConnection?.transceivers?.firstOrNull {
            it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO && it.mid != null
        } ?: return
        if (!isOfferer) video.setDirection(RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
        updateRemoteVideoTrack(video.receiver.track() as? VideoTrack)
    }

    private fun reportScreenShareError(message: String) {
        Log.e(TAG, message)
        runCatching { onScreenShareError.invoke(message) }
    }

    fun dispose() {
        if (disposed) return
        disposed = true

        stopScreenCapture()
        remoteVideoTrack = null
        runCatching { onRemoteVideoTrackChanged.invoke(null) }
        audioSender?.let { sender -> runCatching { peerConnection?.removeTrack(sender) } }
        audioSender = null
        videoSender = null
        runCatching { videoTrack?.dispose() }
        videoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { localAudioSource?.dispose() }
        localAudioSource = null

        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null

        if (factoryDelegate.isInitialized()) {
            runCatching { peerConnectionFactory.dispose() }
        }
        if (eglDelegate.isInitialized()) {
            runCatching { eglBase.release() }
        }
        queuedIceCandidates.clear()
    }

    private fun createPeerConnectionFactory(): PeerConnectionFactory {
        val context = App.instance
        val initializationOptions = PeerConnectionFactory.InitializationOptions
            .builder(context)
            .createInitializationOptions()
        WebRtcBootstrap.initialize(initializationOptions)

        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        val audioDeviceModule = JavaAudioDeviceModule.builder(context).createAudioDeviceModule()

        return try {
            PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()
        } finally {
            audioDeviceModule.release()
        }
    }

    private fun configuration(turn: TurnServerCredentials) =
        PeerConnection.RTCConfiguration(iceServers(turn)).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

    fun updateTurn(turn: TurnServerCredentials) {
        if (!disposed && credentials != turn && peerConnection?.setConfiguration(configuration(turn)) == true) {
            credentials = turn
        }
    }

    // Both peers receive call_started on rejoin. Only the original offerer
    // renegotiates, preserving the tracks and the one-use MediaProjection grant.
    fun restartIce() {
        if (disposed || !isOfferer || makingOffer || applyingAnswer) return
        val connection = peerConnection ?: return
        runSafely("restartIce", negotiation = true) {
            when (connection.signalingState()) {
                PeerConnection.SignalingState.STABLE -> {
                    remoteDescriptionSet = false
                    connection.restartIce()
                    createOffer()
                }
                PeerConnection.SignalingState.HAVE_LOCAL_OFFER -> {
                    // The previous offer or answer may have been lost with the socket.
                    connection.localDescription?.let { onLocalOfferGenerated(it.description) }
                }
                else -> Unit
            }
        }
    }

    private fun createPeerConnection() {
        peerConnection = peerConnectionFactory.createPeerConnection(
            configuration(credentials),
            object : PeerConnection.Observer {
                override fun onIceCandidate(candidate: IceCandidate?) {
                    if (disposed || candidate == null) return
                    val candidateType = candidate.sdp
                        .substringAfter(" typ ", "unknown")
                        .substringBefore(' ')
                    Log.d(TAG, "Local ICE candidate type: $candidateType")

                    // Do not call onIceCandidate(candidate) here: that name resolves to this
                    // observer override and recursively invokes itself until StackOverflowError.
                    main.post {
                        if (disposed) return@post
                        if (localDescriptionSent) onLocalIceCandidate.invoke(candidate)
                        else if (localCandidates.size < 256) localCandidates.add(candidate)
                    }
                }

                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    if (disposed) return
                    Log.d(TAG, "ICE connection state: $state")
                    main.post {
                        if (disposed) return@post
                        when (state) {
                            PeerConnection.IceConnectionState.CONNECTED,
                            PeerConnection.IceConnectionState.COMPLETED -> onConnectionEstablished()
                            PeerConnection.IceConnectionState.DISCONNECTED -> onConnectionInterrupted(false)
                            PeerConnection.IceConnectionState.FAILED -> onConnectionInterrupted(true)
                            else -> Unit
                        }
                    }
                }

                override fun onConnectionChange(state: PeerConnection.PeerConnectionState?) {
                    if (state == PeerConnection.PeerConnectionState.FAILED ||
                        state == PeerConnection.PeerConnectionState.DISCONNECTED) {
                        main.post {
                            if (!disposed) onConnectionInterrupted(state == PeerConnection.PeerConnectionState.FAILED)
                        }
                    } else if (state == PeerConnection.PeerConnectionState.CONNECTED) {
                        main.post { if (!disposed) onConnectionEstablished() }
                    }
                }

                override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
                override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
                override fun onAddStream(stream: MediaStream?) = Unit
                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(channel: DataChannel?) = Unit
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) = Unit
            }
        )

        // addTrack creates a reusable transceiver on both peers. Announce a
        // disabled video track in SDP, but only capture after system consent.
        val connection = peerConnection ?: return
        runCatching {
            val source = peerConnectionFactory.createVideoSource(true)
            videoSource = source
            val track = peerConnectionFactory.createVideoTrack("mosquito-screen", source)
            videoTrack = track
            track.setEnabled(false)
            videoSender = checkNotNull(connection.addTrack(track, listOf("mosquito-screen-stream")))
        }.onFailure {
            reportScreenShareError("Не удалось подготовить видеоканал демонстрации.")
        }
    }

    private fun emitDescription(description: SessionDescription, send: (String) -> Unit) {
        if (disposed) return
        // Keep candidates behind their SDP on the socket, including on ICE
        // restart when the receiver still has the previous ICE credentials.
        send(description.description)
        localDescriptionSent = true
        localCandidates.forEach(onLocalIceCandidate)
        localCandidates.clear()
    }

    // When only signaling was lost, ICE can stay connected throughout the
    // restart. In that case there will be no new CONNECTED callback.
    private fun confirmTransportAfterAnswer() {
        if (!disposed && recovering &&
            peerConnection?.connectionState() == PeerConnection.PeerConnectionState.CONNECTED) {
            onConnectionEstablished()
        }
    }

    private fun createOffer() {
        val connection = peerConnection ?: return
        makingOffer = true
        localDescriptionSent = false
        connection.createOffer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (disposed || description == null) return
                connection.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        main.post {
                            makingOffer = false
                            emitDescription(description, onLocalOfferGenerated)
                        }
                    }

                    override fun onSetFailure(error: String?) {
                        retryNegotiation("Не удалось сохранить локальный offer: $error")
                    }

                    override fun onCreateSuccess(description: SessionDescription?) = Unit
                    override fun onCreateFailure(error: String?) = Unit
                }, description)
            }

            override fun onCreateFailure(error: String?) {
                retryNegotiation("Не удалось создать offer: $error")
            }

            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())
    }

    private fun createAnswer() {
        val connection = peerConnection ?: return
        connection.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (disposed || description == null) return
                connection.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        main.post {
                            answering = false
                            emitDescription(description, onLocalAnswerGenerated)
                            confirmTransportAfterAnswer()
                        }
                    }

                    override fun onSetFailure(error: String?) {
                        retryNegotiation("Не удалось сохранить локальный answer: $error")
                    }

                    override fun onCreateSuccess(description: SessionDescription?) = Unit
                    override fun onCreateFailure(error: String?) = Unit
                }, description)
            }

            override fun onCreateFailure(error: String?) {
                retryNegotiation("Не удалось создать answer: $error")
            }

            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())
    }

    private inline fun runSafely(operation: String, negotiation: Boolean = false, block: () -> Unit) {
        try {
            block()
        } catch (exception: Exception) {
            Log.e(TAG, "$operation failed", exception)
            val message = "Ошибка WebRTC ($operation): ${exception.message ?: exception.javaClass.simpleName}"
            if (negotiation) retryNegotiation(message) else reportError(message)
        } catch (error: LinkageError) {
            Log.e(TAG, "$operation failed because a native WebRTC library could not be loaded", error)
            reportError("Ошибка нативной библиотеки WebRTC ($operation): ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun retryNegotiation(message: String) {
        main.post {
            if (disposed) return@post
            Log.w(TAG, message)
            makingOffer = false
            applyingAnswer = false
            answering = false
            onConnectionInterrupted(true)
        }
    }

    private fun reportError(message: String) {
        if (disposed) return
        Log.e(TAG, message)
        runCatching { onError.invoke(message) }
    }

    companion object {
        private const val TAG = "MosquitoWebRTC"
    }
}

private object WebRtcBootstrap {
    @Volatile
    private var initialized = false

    @Synchronized
    fun initialize(options: PeerConnectionFactory.InitializationOptions) {
        if (initialized) return
        PeerConnectionFactory.initialize(options)
        initialized = true
    }
}
