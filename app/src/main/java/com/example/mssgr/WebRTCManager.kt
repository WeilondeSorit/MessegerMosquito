package com.example.mssgr

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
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
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

class WebRTCManager(
    private val localUsername: String,
    private val remoteUsername: String,
    private val onLocalOfferGenerated: (String) -> Unit,
    private val onLocalAnswerGenerated: (String) -> Unit,
    private val onIceCandidate: (IceCandidate) -> Unit,
    private val onConnectionEstablished: () -> Unit,
    private val onError: (String) -> Unit
) {
    private var peerConnection: PeerConnection? = null
    private var localAudioTrack: AudioTrack? = null
    private var localAudioSource: AudioSource? = null
    private var videoCapturer: ScreenCapturerAndroid? = null
    private var videoTrack: VideoTrack? = null
    private var videoSource: VideoSource? = null
    private var mediaProjection: MediaProjection? = null
    private var audioSender: RtpSender? = null
    private var videoSender: RtpSender? = null
    private var remoteDescriptionSet = false
    private val queuedIceCandidates = mutableListOf<IceCandidate>()
    private var disposed = false

    private val eglDelegate = lazy { EglBase.create() }
    private val eglBase by eglDelegate
    private val factoryDelegate = lazy { createPeerConnectionFactory() }
    private val peerConnectionFactory by factoryDelegate

    // Both clients use the same public STUN servers. A TURN relay is still needed on some NATs.
    private val iceServers = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
    )

    // Exactly one peer creates the offer, so simultaneous offer glare cannot occur.
    private val isOfferer: Boolean
        get() = localUsername.compareTo(remoteUsername) < 0

    fun startCall() {
        if (disposed || peerConnection != null) return
        createPeerConnection()
        if (peerConnection == null) {
            onError("Не удалось создать WebRTC-соединение.")
            return
        }
        ensureAudioTrack()
        if (isOfferer) createOffer()
    }

    private fun ensureAudioTrack() {
        if (localAudioTrack != null) return
        val source = peerConnectionFactory.createAudioSource(MediaConstraints())
        val track = peerConnectionFactory.createAudioTrack("mosquito-audio", source)
        localAudioSource = source
        localAudioTrack = track
        audioSender = peerConnection?.addTrack(track, listOf("mosquito-audio-stream"))
    }

    fun onRemoteOffer(sdp: String) {
        if (isOfferer) {
            onError("Получено SDP-предложение от peer, который не должен его создавать.")
            return
        }
        if (peerConnection == null) startCall()
        ensureAudioTrack()
        peerConnection?.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushQueuedCandidates()
                createAnswer()
            }
            override fun onSetFailure(error: String?) { onError("Не удалось применить удалённое SDP-предложение: $error") }
            override fun onCreateSuccess(description: SessionDescription?) = Unit
            override fun onCreateFailure(error: String?) = Unit
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    fun onRemoteAnswer(sdp: String) {
        if (!isOfferer) {
            onError("Получен SDP-ответ от peer, который не создавал предложение.")
            return
        }
        peerConnection?.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushQueuedCandidates()
            }
            override fun onSetFailure(error: String?) { onError("Не удалось применить SDP-ответ: $error") }
            override fun onCreateSuccess(description: SessionDescription?) = Unit
            override fun onCreateFailure(error: String?) = Unit
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    fun addIceCandidate(candidate: IceCandidate) {
        if (remoteDescriptionSet) {
            peerConnection?.addIceCandidate(candidate)
        } else {
            queuedIceCandidates.add(candidate)
        }
    }

    private fun flushQueuedCandidates() {
        queuedIceCandidates.forEach { peerConnection?.addIceCandidate(it) }
        queuedIceCandidates.clear()
    }

    fun setMicrophoneMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun startScreenCapture(permissionIntent: Intent) {
        if (videoTrack != null || disposed) return
        try {
            val context = App.instance
            val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = projectionManager.getMediaProjection(android.app.Activity.RESULT_OK, permissionIntent)
            videoCapturer = ScreenCapturerAndroid(permissionIntent, object : MediaProjection.Callback() {
                override fun onStop() { stopScreenCapture() }
            })
            val source = peerConnectionFactory.createVideoSource(false)
            val track = peerConnectionFactory.createVideoTrack("mosquito-screen", source)
            videoSource = source
            videoTrack = track
            videoCapturer?.initialize(
                SurfaceTextureHelper.create("MosquitoScreenCapture", eglBase.eglBaseContext),
                context,
                source.capturerObserver
            )
            videoCapturer?.startCapture(1280, 720, 15)
            videoSender = peerConnection?.addTrack(track, listOf("mosquito-screen-stream"))
        } catch (exception: Exception) {
            onError("Не удалось запустить демонстрацию экрана: ${exception.message}")
            stopScreenCapture()
        }
    }

    fun stopScreenCapture() {
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        videoSender?.let { runCatching { peerConnection?.removeTrack(it) } }
        videoSender = null
        videoTrack?.dispose()
        videoTrack = null
        videoSource?.dispose()
        videoSource = null
        mediaProjection?.stop()
        mediaProjection = null
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        stopScreenCapture()
        audioSender?.let { runCatching { peerConnection?.removeTrack(it) } }
        audioSender = null
        localAudioTrack?.dispose()
        localAudioTrack = null
        localAudioSource?.dispose()
        localAudioSource = null
        peerConnection?.close()
        peerConnection?.dispose()
        peerConnection = null
        if (factoryDelegate.isInitialized()) peerConnectionFactory.dispose()
        if (eglDelegate.isInitialized()) eglBase.release()
        queuedIceCandidates.clear()
    }

    private fun createPeerConnectionFactory(): PeerConnectionFactory {
        val context = App.instance
        val options = PeerConnectionFactory.InitializationOptions.builder(context)
            .createInitializationOptions()
        WebRtcBootstrap.initialize(context, options)

        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        return PeerConnectionFactory.builder()
            .setAudioDeviceModule(JavaAudioDeviceModule.builder(context).createAudioDeviceModule())
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
    }

    private fun createPeerConnection() {
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        peerConnection = peerConnectionFactory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate?.let(onIceCandidate)
            }
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                when (state) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> onConnectionEstablished()
                    PeerConnection.IceConnectionState.FAILED -> onError(
                        "ICE-соединение не установлено. На этой сети может понадобиться TURN-сервер."
                    )
                    else -> Unit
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
        })
    }

    private fun createOffer() {
        peerConnection?.createOffer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (description == null) return
                peerConnection?.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() { onLocalOfferGenerated(description.description) }
                    override fun onSetFailure(error: String?) { onError("Не удалось сохранить локальный offer: $error") }
                    override fun onCreateSuccess(description: SessionDescription?) = Unit
                    override fun onCreateFailure(error: String?) = Unit
                }, description)
            }
            override fun onCreateFailure(error: String?) { onError("Не удалось создать offer: $error") }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())
    }

    private fun createAnswer() {
        peerConnection?.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription?) {
                if (description == null) return
                peerConnection?.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() { onLocalAnswerGenerated(description.description) }
                    override fun onSetFailure(error: String?) { onError("Не удалось сохранить локальный answer: $error") }
                    override fun onCreateSuccess(description: SessionDescription?) = Unit
                    override fun onCreateFailure(error: String?) = Unit
                }, description)
            }
            override fun onCreateFailure(error: String?) { onError("Не удалось создать answer: $error") }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())
    }
}

private object WebRtcBootstrap {
    private var initialized = false

    @Synchronized
    fun initialize(context: Context, options: PeerConnectionFactory.InitializationOptions) {
        if (initialized) return
        PeerConnectionFactory.initialize(options)
        initialized = true
    }
}
