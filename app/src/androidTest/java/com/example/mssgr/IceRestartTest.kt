package com.example.mssgr

import android.os.Handler
import android.os.Looper
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class IceRestartTest {
    @Test fun renegotiateWithoutReplacingVideoReceivers() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val main = Handler(Looper.getMainLooper())
        val errors = LinkedBlockingQueue<String>()
        val offers = LinkedBlockingQueue<String>()
        val answers = LinkedBlockingQueue<String>()
        val connected = List(2) { CountDownLatch(1) }
        val failedOffer = CountDownLatch(1)
        val receivers = IntArray(2)
        val peers = mutableListOf<WebRTCManager>()

        try {
            instrumentation.runOnMainSync {
                repeat(2) { i ->
                    val other = 1 - i
                    peers += WebRTCManager(
                        localUsername = "test$i",
                        remoteUsername = "test$other",
                        turnCredentials = TurnServerCredentials(emptyList(), "", "", Long.MAX_VALUE),
                        onLocalOfferGenerated = { sdp ->
                            offers.offer(sdp)
                            peers[other].onRemoteOffer(sdp)
                        },
                        onLocalAnswerGenerated = { sdp ->
                            peers[other].onRemoteAnswer(sdp)
                            answers.offer(sdp)
                        },
                        onLocalIceCandidate = { candidate -> main.post { peers[other].addIceCandidate(candidate) } },
                        onConnectionInterrupted = { failed ->
                            if (i == 1 && failed) failedOffer.countDown()
                        },
                        onConnectionEstablished = { connected[i].countDown() },
                        onRemoteVideoTrackChanged = { if (it != null) receivers[i]++ },
                        onLocalScreenShareChanged = {},
                        onScreenShareError = { errors.offer(it) },
                        onError = { errors.offer(it) }
                    )
                }
                peers.asReversed().forEach {
                    it.startCall()
                    it.setMicrophoneMuted(true)
                }
            }
            connected.forEach { assertTrue("Local ICE failed: $errors", it.await(15, TimeUnit.SECONDS)) }
            // A rejected offer must release the answering flag so a later
            // restart can reuse the same media and receiver wrappers.
            instrumentation.runOnMainSync {
                peers.forEach { it.setRecovering(true) }
                peers[1].onRemoteOffer("invalid SDP")
            }
            assertTrue("No negotiation recovery: $errors", failedOffer.await(5, TimeUnit.SECONDS))
            instrumentation.runOnMainSync { peers.forEach { it.restartIce() } }
            repeat(2) { assertNotNull("Missing SDP answer: $errors", answers.poll(10, TimeUnit.SECONDS)) }
            val fragments = offers.map { sdp -> sdp.lineSequence().first { it.startsWith("a=ice-ufrag:") } }
            assertEquals(2, fragments.size)
            assertNotEquals(fragments.first(), fragments.last())
            assertArrayEquals(intArrayOf(1, 1), receivers)
            assertTrue(errors.toString(), errors.isEmpty())
        } finally {
            instrumentation.runOnMainSync { peers.forEach { it.dispose() } }
        }
    }
}
