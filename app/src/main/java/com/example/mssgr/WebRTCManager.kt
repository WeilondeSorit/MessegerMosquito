package com.example.mssgr

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.JavaAudioDeviceModule

class WebRTCManager(
    private val localUsername: String,
    private val remoteUsername: String,
    private val signalSender: (JSONObject) -> Unit,
    private val onLocalOfferGenerated: (String) -> Unit,
    private val onLocalAnswerGenerated: (String) -> Unit,
    private val onIceCandidate: (IceCandidate) -> Unit,
    private val onConnectionEstablished: () -> Unit,
    private val onError: (String) -> Unit
) {
    private var peerConnection: PeerConnection? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoCapturer: ScreenCapturerAndroid? = null
    private var videoTrack: VideoTrack? = null
    private var mediaProjection: MediaProjection? = null

    // Сохраняем RtpSender для последующего удаления
    private var audioSender: RtpSender? = null
    private var videoSender: RtpSender? = null

    // EglBase нужен для видео, создаём в lazy
    private val eglBase: EglBase by lazy { EglBase.create() }

    private val peerConnectionFactory: PeerConnectionFactory by lazy {
        createPeerConnectionFactory()
    }

    private val iceServers = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("turn:relay.metered.ca:80")
            .setUsername("openrelayproject")
            .setPassword("openrelayproject")
            .createIceServer(),
        PeerConnection.IceServer.builder("turn:relay.metered.ca:443")
            .setUsername("openrelayproject")
            .setPassword("openrelayproject")
            .createIceServer()
    )

    private var isOfferer = false

    fun startCall() {
        isOfferer = localUsername.compareTo(remoteUsername) < 0
        createPeerConnection()
        val audioSource = peerConnectionFactory.createAudioSource(MediaConstraints())
        localAudioTrack = peerConnectionFactory.createAudioTrack("audio", audioSource)
        // addTrack возвращает RtpSender, сохраняем его
        audioSender = peerConnection?.addTrack(localAudioTrack, listOf("0"))
        if (isOfferer) createOffer()
    }

    fun onRemoteOffer(sdp: String) {
        if (isOfferer) return
        // ВАЖНО: не создаём новое PeerConnection здесь — оно уже создано в startCall().
        // Раньше повторный вызов createPeerConnection() создавал ВТОРОЕ соединение,
        // и звонящий получал ответ от "чужого" (осиротевшего) соединения, из-за чего
        // звонок никогда не устанавливался. На случай, если onRemoteOffer придёт
        // раньше startCall() (маловероятная гонка), делаем ленивую инициализацию.
        if (peerConnection == null) {
            createPeerConnection()
            val audioSource = peerConnectionFactory.createAudioSource(MediaConstraints())
            localAudioTrack = peerConnectionFactory.createAudioTrack("audio", audioSource)
            audioSender = peerConnection?.addTrack(localAudioTrack, listOf("0"))
        }
        peerConnection?.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onSetSuccess() { createAnswer() }
            override fun onCreateFailure(p0: String?) { onError("setRemoteDescription failed: $p0") }
            override fun onSetFailure(p0: String?) { onError("setRemoteDescription failed: $p0") }
        }, SessionDescription(SessionDescription.Type.OFFER, sdp))
    }

    fun onRemoteAnswer(sdp: String) {
        peerConnection?.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    fun addIceCandidate(sdp: String, sdpMid: String, sdpMLineIndex: Int) {
        val candidate = IceCandidate(sdpMid, sdpMLineIndex, sdp)
        peerConnection?.addIceCandidate(candidate)
    }

    fun setMicrophoneMuted(mute: Boolean) {
        localAudioTrack?.setEnabled(!mute)
    }

    fun startScreenCapture(projectionIntent: Intent) {
        if (videoTrack != null) return
        val context = App.instance
        val mediaProjectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mediaProjectionManager.getMediaProjection(android.app.Activity.RESULT_OK, projectionIntent)

        videoCapturer = ScreenCapturerAndroid(projectionIntent, object : MediaProjection.Callback() {
            override fun onStop() { stopScreenCapture() }
        })

        val videoSource = peerConnectionFactory.createVideoSource(false)
        videoTrack = peerConnectionFactory.createVideoTrack("screen", videoSource)

        // Исправленный вызов initialize
        videoCapturer?.initialize(
            SurfaceTextureHelper.create("CaptureThread", eglBase.eglBaseContext),
            context,
            videoSource.capturerObserver
        )
        videoCapturer?.startCapture(1920, 1080, 15)

        videoSender = peerConnection?.addTrack(videoTrack, listOf("0"))
    }

    fun stopScreenCapture() {
        videoCapturer?.stopCapture()
        videoCapturer?.dispose()
        // removeTrack ожидает RtpSender
        videoSender?.let { peerConnection?.removeTrack(it) }
        videoSender = null
        videoTrack = null
        mediaProjection?.stop()
        mediaProjection = null
    }

    fun dispose() {
        stopScreenCapture()
        // Удаляем аудио-отправитель
        audioSender?.let { peerConnection?.removeTrack(it) }
        audioSender = null
        localAudioTrack?.dispose()
        localAudioTrack = null
        peerConnection?.close()
        peerConnection = null
        peerConnectionFactory.dispose()
        eglBase.release()
    }

    private fun createPeerConnectionFactory(): PeerConnectionFactory {
        val options = PeerConnectionFactory.InitializationOptions.builder(App.instance)
            .setFieldTrials("WebRTC-H264HighProfile/Enabled/")
            .createInitializationOptions()
        PeerConnectionFactory.initialize(options)

        // Видеокодеки требуют EglBase.Context
        val videoEncoderFactory = DefaultVideoEncoderFactory(
            eglBase.eglBaseContext,
            true /* enableIntelVp8Encoder */,
            true /* enableH264HighProfile */
        )
        val videoDecoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)

        return PeerConnectionFactory.builder()
            .setAudioDeviceModule(JavaAudioDeviceModule.builder(App.instance).createAudioDeviceModule())
            .setVideoEncoderFactory(videoEncoderFactory)
            .setVideoDecoderFactory(videoDecoderFactory)
            .createPeerConnectionFactory()
    }

    private fun createPeerConnection() {
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        peerConnection = peerConnectionFactory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate?.let { onIceCandidate(it) }
            }
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (state == PeerConnection.IceConnectionState.CONNECTED) onConnectionEstablished()
            }
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onAddTrack(p0: RtpReceiver?, p1: Array<out MediaStream>?) {}
        })
    }

    private fun createOffer() {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        peerConnection?.createOffer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                sdp?.let {
                    peerConnection?.setLocalDescription(object : SdpObserver {
                        override fun onCreateSuccess(p0: SessionDescription?) {}
                        override fun onSetSuccess() {
                            onLocalOfferGenerated(it.description)
                        }
                        override fun onCreateFailure(p0: String?) {}
                        override fun onSetFailure(p0: String?) {}
                    }, it)
                }
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String?) { onError("createOffer failed: $p0") }
            override fun onSetFailure(p0: String?) {}
        }, constraints)
    }

    private fun createAnswer() {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        peerConnection?.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                sdp?.let {
                    peerConnection?.setLocalDescription(object : SdpObserver {
                        override fun onCreateSuccess(p0: SessionDescription?) {}
                        override fun onSetSuccess() {
                            onLocalAnswerGenerated(it.description)
                        }
                        override fun onCreateFailure(p0: String?) {}
                        override fun onSetFailure(p0: String?) {}
                    }, it)
                }
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String?) { onError("createAnswer failed: $p0") }
            override fun onSetFailure(p0: String?) {}
        }, constraints)
    }
}