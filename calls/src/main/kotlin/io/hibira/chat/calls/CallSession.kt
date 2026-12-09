package io.hibira.chat.calls

import android.content.Context
import android.media.AudioManager
import io.hibira.chat.CallTrackRequest
import io.hibira.chat.ChatCall
import io.hibira.chat.ChatClient
import io.hibira.chat.ChatException
import io.hibira.chat.IceServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoTrack
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import io.hibira.chat.SessionDescription as ChatSdp
import org.webrtc.SessionDescription as RtcSdp

/**
 * The user in a voice or video call of a Hibira Chat API conversation.
 *
 * The Chat API keeps who is in the call and relays every request to the
 * media servers; a session publishes the microphone and (with video) the
 * front camera, and receives the other participants' tracks as they come and
 * go. Show their video with [remoteVideoTracks] in a `SurfaceViewRenderer`
 * initialised with [eglBase]; their audio plays by itself.
 *
 * Ask for `RECORD_AUDIO` (and `CAMERA` for video) before joining.
 *
 * ```kotlin
 * val call = CallSession.start(context, chat, "trip-1", video = true)
 * call.setMuted(true)
 * call.leave()
 * ```
 */
class CallSession private constructor(
    context: Context,
    private val client: ChatClient,
    val conversationId: String,
    initial: ChatCall,
    private val me: String,
    private val iceServers: List<IceServer>,
    private val heartbeatSeconds: Int,
    private val wantAudio: Boolean,
    private val wantVideo: Boolean,
) {
    val callId: String = initial.id
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val negotiation = Mutex()

    private val _call = MutableStateFlow(initial)
    private val _ended = MutableStateFlow(false)
    private val _audioMuted = MutableStateFlow(false)
    private val _videoMuted = MutableStateFlow(!wantVideo)
    private val _remoteVideo = MutableStateFlow<Map<String, VideoTrack>>(emptyMap())
    private val _remoteAudio = MutableStateFlow<Map<String, AudioTrack>>(emptyMap())

    /** The call as last heard: its participants, their tracks and mute state. */
    val call: StateFlow<ChatCall> = _call.asStateFlow()
    /** True once the call ended or the user left. */
    val ended: StateFlow<Boolean> = _ended.asStateFlow()
    val audioMuted: StateFlow<Boolean> = _audioMuted.asStateFlow()
    val videoMuted: StateFlow<Boolean> = _videoMuted.asStateFlow()
    /** The other participants' video, by user ID. */
    val remoteVideoTracks: StateFlow<Map<String, VideoTrack>> = _remoteVideo.asStateFlow()
    /** The other participants' audio, by user ID (it plays by itself). */
    val remoteAudioTracks: StateFlow<Map<String, AudioTrack>> = _remoteAudio.asStateFlow()

    /** For `SurfaceViewRenderer.init(eglBase.eglBaseContext, null)`. */
    val eglBase: EglBase get() = egl

    /** The camera, to show the user's own picture. */
    var localVideoTrack: VideoTrack? = null
        private set
    var localAudioTrack: AudioTrack? = null
        private set

    private var pc: PeerConnection? = null
    private var capturer: CameraVideoCapturer? = null
    private var textures: SurfaceTextureHelper? = null
    private val subscribed = mutableMapOf<String, String>() // "user/track" → mid
    private val byMid = mutableMapOf<String, Pair<String, String>>()
    private val constraints = MediaConstraints()
    private var savedAudioMode: Int? = null

    // ---- controls -----------------------------------------------------------

    /** Mutes or unmutes the microphone, and shows it to the others. */
    fun setMuted(muted: Boolean) {
        _audioMuted.value = muted
        localAudioTrack?.setEnabled(!muted)
        scope.launch { sendState(audio = muted, video = null) }
    }

    /** Turns the camera picture on or off, and shows it to the others. */
    fun setCamera(on: Boolean) {
        _videoMuted.value = !on
        localVideoTrack?.setEnabled(on)
        scope.launch { sendState(audio = null, video = !on) }
    }

    /** Leaves the call; it ends when fewer than two are left. */
    suspend fun leave() {
        if (_ended.value) return
        finish(null)
        runCatching { client.leaveCall(conversationId, callId) }
    }

    // ---- setup --------------------------------------------------------------

    private suspend fun begin() {
        val config = PeerConnection.RTCConfiguration(iceServers.map {
            PeerConnection.IceServer.builder(it.urls).apply {
                it.username?.let { u -> setUsername(u) }
                it.credential?.let { c -> setPassword(c) }
            }.createIceServer()
        }).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        }
        val pc = factory().createPeerConnection(config, Observer) ?: throw ChatException(0, "could not create a peer connection")
        this.pc = pc
        useCallAudio()
        negotiation.withLock {
            publish(pc)
            subscribe(pc)
        }
        listen()
    }

    private suspend fun publish(pc: PeerConnection) {
        val tracks = mutableListOf<Triple<MediaStreamTrack, String, String>>()
        if (wantAudio) {
            val t = factory().createAudioTrack("mic", factory().createAudioSource(constraints))
            localAudioTrack = t
            tracks += Triple(t, "mic", "audio")
        }
        if (wantVideo) {
            startCamera()?.let {
                localVideoTrack = it
                tracks += Triple(it, "cam", "video")
            }
        }
        if (tracks.isEmpty()) return
        val init = RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY)
        val added = tracks.map { (track, name, kind) -> Triple(pc.addTransceiver(track, init), name, kind) }
        val offer = createOffer(pc)
        setLocal(pc, offer)
        val answer = client.callTracks(
            conversationId, callId,
            added.map { (tr, name, kind) -> CallTrackRequest.local(tr.mid, name, kind) },
            offer = ChatSdp("offer", offer.description),
        )
        val sd = answer.sessionDescription ?: throw ChatException(0, "the media server sent no answer")
        setRemote(pc, RtcSdp(RtcSdp.Type.ANSWER, sd.sdp))
    }

    private fun startCamera(): VideoTrack? {
        val enumerator = Camera2Enumerator(appContext)
        val names = enumerator.deviceNames
        val name = names.firstOrNull { enumerator.isFrontFacing(it) } ?: names.firstOrNull() ?: return null
        val cam = enumerator.createCapturer(name, null) ?: return null
        val source = factory().createVideoSource(false)
        val helper = SurfaceTextureHelper.create("hibira-call-camera", egl.eglBaseContext)
        cam.initialize(helper, appContext, source.capturerObserver)
        cam.startCapture(1280, 720, 30)
        capturer = cam
        textures = helper
        return factory().createVideoTrack("cam", source)
    }

    @Suppress("DEPRECATION")
    private fun useCallAudio() {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        savedAudioMode = am.mode
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        if (wantVideo) am.isSpeakerphoneOn = true
    }

    // ---- following the call -------------------------------------------------

    private fun listen() {
        scope.launch {
            client.callEvents.collect { e ->
                if (e.call.id != callId) return@collect
                if (e.action == "ended" || e.call.isEnded) finish(e.call) else update(e.call)
            }
        }
        scope.launch {
            while (!_ended.value) {
                delay(heartbeatSeconds * 1000L)
                if (_ended.value) break
                try {
                    client.callHeartbeat(conversationId, callId)?.let { update(it) }
                } catch (e: ChatException) {
                    if (e.status == 404 || e.status == 409) finish(null)
                }
            }
        }
    }

    private fun update(next: ChatCall) {
        if (next.id != callId || _ended.value) return
        _call.value = next
        scope.launch {
            negotiation.withLock {
                val pc = pc ?: return@withLock
                if (_ended.value) return@withLock
                dropGone(pc)
                runCatching { subscribe(pc) }
            }
        }
    }

    private suspend fun subscribe(pc: PeerConnection) {
        val want = mutableListOf<CallTrackRequest>()
        for (p in _call.value.participants) {
            if (p.userId == me) continue
            for (t in p.tracks) if ("${p.userId}/${t.name}" !in subscribed) want += CallTrackRequest.remote(p.userId, t.name)
        }
        if (want.isEmpty()) return
        val res = client.callTracks(conversationId, callId, want)
        for (t in res.tracks) {
            val mid = t.mid ?: continue
            val user = t.publisher ?: continue
            val name = t.name ?: continue
            if (t.errorCode != null) continue
            subscribed["$user/$name"] = mid
            byMid[mid] = user to name
        }
        val sd = res.sessionDescription
        if (res.requiresImmediateRenegotiation && sd != null) {
            setRemote(pc, RtcSdp(RtcSdp.Type.OFFER, sd.sdp))
            val answer = createAnswer(pc)
            setLocal(pc, answer)
            client.renegotiate(conversationId, callId, ChatSdp("answer", answer.description))
        }
        collectTracks(pc)
    }

    private fun collectTracks(pc: PeerConnection) {
        val video = mutableMapOf<String, VideoTrack>()
        val audio = mutableMapOf<String, AudioTrack>()
        for (tr in pc.transceivers) {
            val who = byMid[tr.mid ?: continue] ?: continue
            when (val track = tr.receiver.track()) {
                is VideoTrack -> video[who.first] = track
                is AudioTrack -> audio[who.first] = track
                else -> {}
            }
        }
        _remoteVideo.value = video
        _remoteAudio.value = audio
    }

    private suspend fun dropGone(pc: PeerConnection) {
        val present = _call.value.participants.associate { p -> p.userId to p.tracks.map { it.name }.toSet() }
        val mids = mutableListOf<String>()
        val it = subscribed.entries.iterator()
        while (it.hasNext()) {
            val (key, mid) = it.next()
            val user = key.substringBefore('/')
            val name = key.substringAfter('/')
            if (present[user]?.contains(name) != true) {
                mids += mid
                byMid.remove(mid)
                it.remove()
            }
        }
        if (mids.isEmpty()) return
        collectTracks(pc)
        runCatching { client.closeCallTracks(conversationId, callId, mids, force = true) }
    }

    private suspend fun sendState(audio: Boolean?, video: Boolean?) {
        if (_ended.value) return
        runCatching { client.callState(conversationId, callId, audioMuted = audio, videoMuted = video) }
            .getOrNull()?.let { update(it) }
    }

    @Suppress("DEPRECATION")
    private fun finish(final: ChatCall?) {
        if (_ended.value) return
        _ended.value = true
        if (final != null) _call.value = final
        runCatching { capturer?.stopCapture() }
        capturer?.dispose()
        capturer = null
        textures?.dispose()
        textures = null
        localAudioTrack?.setEnabled(false)
        localVideoTrack?.setEnabled(false)
        pc?.close()
        pc = null
        _remoteVideo.value = emptyMap()
        _remoteAudio.value = emptyMap()
        (appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.let { am ->
            savedAudioMode?.let { am.mode = it }
            am.isSpeakerphoneOn = false
        }
        scope.cancel()
    }

    // ---- WebRTC helpers -----------------------------------------------------

    private suspend fun createOffer(pc: PeerConnection): RtcSdp = suspendCancellableCoroutine { cont ->
        pc.createOffer(sdpObserver(onCreate = { cont.resume(it) }, onError = { cont.resumeWithException(ChatException(0, it)) }), constraints)
    }

    private suspend fun createAnswer(pc: PeerConnection): RtcSdp = suspendCancellableCoroutine { cont ->
        pc.createAnswer(sdpObserver(onCreate = { cont.resume(it) }, onError = { cont.resumeWithException(ChatException(0, it)) }), constraints)
    }

    private suspend fun setLocal(pc: PeerConnection, sdp: RtcSdp) = suspendCancellableCoroutine<Unit> { cont ->
        pc.setLocalDescription(sdpObserver(onSet = { cont.resume(Unit) }, onError = { cont.resumeWithException(ChatException(0, it)) }), sdp)
    }

    private suspend fun setRemote(pc: PeerConnection, sdp: RtcSdp) = suspendCancellableCoroutine<Unit> { cont ->
        pc.setRemoteDescription(sdpObserver(onSet = { cont.resume(Unit) }, onError = { cont.resumeWithException(ChatException(0, it)) }), sdp)
    }

    private fun sdpObserver(
        onCreate: (RtcSdp) -> Unit = {},
        onSet: () -> Unit = {},
        onError: (String) -> Unit,
    ) = object : SdpObserver {
        override fun onCreateSuccess(sdp: RtcSdp) = onCreate(sdp)
        override fun onSetSuccess() = onSet()
        override fun onCreateFailure(error: String?) = onError(error ?: "could not create a session description")
        override fun onSetFailure(error: String?) = onError(error ?: "could not set a session description")
    }

    private object Observer : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidate(candidate: IceCandidate?) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: MediaStream?) {}
        override fun onRemoveStream(stream: MediaStream?) {}
        override fun onDataChannel(channel: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
    }

    companion object {
        private val lock = Any()
        private var sharedFactory: PeerConnectionFactory? = null
        private val egl: EglBase by lazy { EglBase.create() }

        private fun factory(): PeerConnectionFactory = synchronized(lock) {
            sharedFactory ?: error("call CallSession.join or start first")
        }

        private fun init(context: Context) = synchronized(lock) {
            if (sharedFactory != null) return
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions(),
            )
            sharedFactory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
                .createPeerConnectionFactory()
        }

        /**
         * Joins a call (the user must be a member of the conversation) and
         * publishes the microphone and, with video, the camera. [video] null
         * follows the call's own setting.
         */
        @JvmStatic
        @JvmOverloads
        suspend fun join(
            context: Context,
            client: ChatClient,
            conversationId: String,
            callId: String,
            video: Boolean? = null,
            audio: Boolean = true,
        ): CallSession {
            init(context)
            val me = client.currentUser()
            val joined = client.joinCall(conversationId, callId)
            val session = CallSession(
                context, client, conversationId, joined.call, me, joined.iceServers,
                maxOf(5, joined.heartbeatSeconds), audio, (video ?: joined.call.video) && joined.video,
            )
            try {
                session.begin()
            } catch (e: Exception) {
                session.leave()
                throw e
            }
            return session
        }

        /** Starts a call in a conversation (it rings the other members), or joins the one in progress. */
        @JvmStatic
        @JvmOverloads
        suspend fun start(
            context: Context,
            client: ChatClient,
            conversationId: String,
            video: Boolean = false,
            metadata: Map<String, Any?>? = null,
        ): CallSession {
            val (call, _) = client.startCall(conversationId, video, metadata)
            return join(context, client, conversationId, call.id, video)
        }
    }
}
