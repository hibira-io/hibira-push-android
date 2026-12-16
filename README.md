# Hibira Push and Chat for Android

Two libraries in one repository:

- `push`: Android client for [Hibira Push](https://hibira.io), the push
  notification service of Hibira.
- `chat`: conversations, message history and live chat events for the
  [Hibira Chat API](https://hibira.io/chat-api). See [Chat](#chat).
- `chat-ui`: ready-made Jetpack Compose chat screens on top of `chat`. See
  [Chat UI kit](#chat-ui-kit).
- `livechat`: your [Hibira Live Chat](https://hibira.io/live-chat) support
  chat inside the app. See [Live Chat in your app](#live-chat-in-your-app).

## Push

Hibira Push is the push notification service of Hibira. Hibira Push speaks a Beams-compatible device API, and this
library is an MIT-licensed fork of `pusher/push-notifications-android` 1.10.0
with the host made configurable.

- Minimum SDK 24, compiled against API 34.
- Written in Kotlin and usable from Java.
- Delivery uses Firebase Cloud Messaging, so your app still needs a Firebase
  project and `google-services.json`. Upload the FCM service account in the
  Hibira portal (app page, Push notifications).

## Installation

Add JitPack to `settings.gradle`:

```groovy
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url 'https://jitpack.io' }
    }
}
```

Then in your app's `build.gradle`:

```groovy
plugins {
    id 'com.android.application'
    id 'com.google.gms.google-services'
}

dependencies {
    implementation 'com.google.firebase:firebase-messaging:23.4.0'
    implementation 'com.github.hibira-io:hibira-push-android:1.5.0'
}
```

## Usage

```kotlin
import io.hibira.push.PushNotifications

PushNotifications.start(applicationContext, "YOUR_INSTANCE_ID")
PushNotifications.addDeviceInterest("hello")
```

The instance ID is shown in the portal on the app's Push notifications card.

### Authenticated users

```kotlin
import io.hibira.push.PushCallback
import io.hibira.push.PushCallbackError
import io.hibira.push.auth.AuthData
import io.hibira.push.auth.AuthDataGetter
import io.hibira.push.auth.PushTokenProvider

val tokenProvider = PushTokenProvider(
    "https://your-backend.example.com/push-auth",
    object : AuthDataGetter {
        override fun getAuthData() = AuthData(
            headers = hashMapOf("Authorization" to "Bearer $sessionToken"),
        )
    },
)

PushNotifications.setUserId("user-1", tokenProvider, object : PushCallback<Void, PushCallbackError> {
    override fun onSuccess(vararg values: Void) {}
    override fun onFailure(error: PushCallbackError) {}
})
```

Your backend returns `{"token": "..."}`, made with `generateToken` from any
Beams-compatible server SDK and your Hibira secret key.

### Host

The SDK uses `https://api.hibira.io`. Self-hosted servers or another region can
set the host in the manifest:

```xml
<application>
    <meta-data
        android:name="io.hibira.push:endpoint"
        android:value="https://push.example.com" />
</application>
```

or in code, before `start`:

```kotlin
PushNotifications.setEndpoint(applicationContext, "https://push.example.com")
```

The value set in code wins over the manifest and is kept across launches.

### Tags and sessions (segments)

Segments in the Hibira portal target devices by tags and activity. After
`start`, the SDK reports a session each time the app comes to the foreground
after 30 minutes or more away (last active, session count, language, app
version). Set tags on the device with:

```kotlin
PushNotifications.setTags(mapOf("plan" to "pro", "trial" to null)) // null deletes
```

### Journeys

A journey in the portal set to "When an event happens" starts when the app
reports that event:

```kotlin
PushNotifications.track("purchase") // 1 to 64 letters, digits, _ . : -
```

### In-app messages

Pop-ups and banners made in the portal (Push → In-app messages) or with the
API, shown inside your app. They don't need the notification permission.

```kotlin
class App : Application() {
  override fun onCreate() {
    super.onCreate()
    PushNotifications.start(this, "YOUR_INSTANCE_ID")
    HibiraInApp.start(this, "YOUR_INSTANCE_ID")
  }
}

// Anywhere, for messages set to trigger("checkout"):
HibiraInApp.trigger("checkout")
```

- Messages load at each session; those set to "When the app opens" show then.
  One message per trigger, the highest priority that may show. How often
  (once, every session, or N times with hours between) is kept on the device;
  `HibiraInApp.resetFrequency(context)` forgets it.
- Before the device is registered, only messages for every device show.
- Buttons: web links and deep links open with `ACTION_VIEW`, tag buttons set a
  tag. Set `HibiraInApp.actionHandler = InAppActionHandler { message, button -> ... true }`
  to route a button yourself (return `true` to skip the default).
- Look: native modal, full screen, or a top or bottom banner that leaves the
  app usable; follows dark mode, or set
  `HibiraInApp.style = InAppStyle(accentColor = 0xFFE11D48.toInt())`. The close
  button has a TalkBack label and a tooltip.
- Views, clicks per button and dismissals show in the portal per message.

#### 中文摘要
`PushNotifications.setTags` 設定裝置 tag；`PushNotifications.track("purchase")` 回報事件，讓裝置進入設成「發生某個事件時」的旅程；SDK 會自動回報使用階段（最近活躍、次數、語言、版本）。`HibiraInApp.start` 後，App 內訊息會在開啟 App 或 `trigger("事件")` 時以原生彈窗、全螢幕或上下橫幅顯示，頻率記在裝置上，按鈕可開網頁、深層連結或設定 tag。

## Moving from the Beams Android SDK

| Before | After |
|---|---|
| `com.pusher:push-notifications-android` | `com.github.hibira-io:hibira-push-android` |
| `com.pusher.pushnotifications.*` | `io.hibira.push.*` |
| `BeamsTokenProvider` | `PushTokenProvider` |
| `BeamsCallback` | `PushCallback` |
| `PusherCallbackError` | `PushCallbackError` |
| `PusherAlreadyRegisteredException` | `AlreadyRegisteredException` |

`PushNotificationsInstance`, `MessagingService` and the listener interfaces
keep their names. Devices register again on first start with the new SDK.

## Chat

`io.hibira.chat` talks to the Chat API's user routes and keeps conversations
live. It is plain Kotlin (OkHttp and coroutines), works from Android API 24
up, and needs no other realtime library: `ChatSocket` connects, signs in as
the user and receives the `chat.*` events on the user's channel.

```groovy
dependencies {
    implementation 'com.github.hibira-io.hibira-push-android:chat:1.5.0'
}
```

(`com.github.hibira-io.hibira-push-android:push-android:1.5.0` is the push
library on its own.)

### Your server

The app needs two things from your backend, both signed with the app
secret, so the secret never ships in the app:

1. A **user token** for the HTTP calls: an HS256 JWT `{"sub": userId, "exp": ...}`
   (or one from the Chat API's `POST /apps/{app_id}/chat/tokens`).
2. A **user authentication endpoint** for the realtime connection, the same
   one `pusher.signin()` uses. With the Node `pusher` library:

```js
app.post('/chat/token', requireLogin, (req, res) => {
  const token = jwt.sign({ sub: req.user.id }, process.env.HIBIRA_SECRET,
    { algorithm: 'HS256', expiresIn: '1h' });
  res.json({ token });
});

app.post('/pusher/user-auth', requireLogin, (req, res) => {
  res.json(pusher.authenticateUser(req.body.socket_id, { id: req.user.id }));
});
```

Your server also creates conversations and adds members (`PUT
/apps/{app_id}/chat/conversations/{id}`); apps cannot.

### Usage

```kotlin
import io.hibira.chat.ChatClient
import io.hibira.chat.ChatSocket

val chat = ChatClient(appId = "YOUR_APP_ID", token = { api.fetchChatToken() })
val socket = ChatSocket(
    key = "YOUR_APP_KEY",
    client = chat,
    authenticator = ChatSocket.endpoint(
        "https://your-backend.example.com/pusher/user-auth",
        headers = mapOf("Authorization" to "Bearer $session"),
    ),
)
socket.connect()

// The conversation list, with unread counts, kept live.
val inbox = chat.conversationList()
inbox.start()
lifecycleScope.launch { inbox.state.collect { render(it.conversations) } }

// One conversation: newest messages, older pages, typing and read receipts.
val room = chat.conversationController("trip-1")
room.start()
lifecycleScope.launch {
    room.state.collect { s -> show(s.messages, s.typing, s.hasOlder) }
}
lifecycleScope.launch {
    room.send("Hello")
    room.markRead()
    room.loadOlder()
}
editText.doAfterTextChanged { room.typing() }

// Later
room.close(); inbox.close(); socket.close()
```

`ConversationController` re-reads the newest messages each time the socket
comes back, so edits, deletes and reactions made while the app was offline
show up. Without a socket it still works, from what it loads.

`ChatClient` has every user route: `conversations`, `conversation`,
`messages` (`after`, `last`, `limit`), `search`, `send`, `edit`, `delete`,
`react`, `unreact`, `report`, `read`, `typing`, `translate`,
`setLanguage`, `me` and `upload` (straight to storage, up to 25 MB; send
the returned `Attachment` in a message). Errors are `ChatException` with
the HTTP status.

**Replies, mentions, pins, forwards and link previews.**
`room.send(text, replyTo = 12, mentions = listOf("bob"))` quotes message 12
(`message.replyTo` is a `Quote` that follows later edits and deletes) and
notifies Bob even when he only gets push. `room.pin(seq)` /
`room.pin(seq, on = false)` pin for everyone (50 per conversation,
`chat.pins(id)` lists them), `chat.forward(target, from, seq)` copies a
message and its files into another conversation (`message.forwarded` names
the original sender), and the server adds a preview of the first link to
`message.links` (`send(..., linkPreview = false)` on `ChatClient` skips it).

**Translations.** Set the user's language once (`chat.setLanguage("ja")`)
and messages from others arrive translated a moment later
(`chat.message_updated`). `message.textFor("ja")` gives the translation
when there is one, else the original text; `room.translate(seq, "ja")`
translates one message on request. Translation needs a Chat add-on on the
hosted service.

If your app already runs a Pusher client that signs in, skip `ChatSocket`
and forward the user's events:

```kotlin
ChatEvent.NAMES.forEach { name ->
    pusher.user().bind(name) { e -> chat.handleEvent(e.eventName, e.data) }
}
// and after each reconnect:
chat.notifyLive()
```

Offline messages arrive as push notifications through the `push` library,
registered under the same user ID.

### 中文摘要

`chat` 模組是 Hibira Chat API 的 Android 用戶端：`ChatClient` 呼叫使用者路由（對話、訊息紀錄、傳送、引用回覆、@提及、編輯、刪除、釘選、轉傳、連結預覽、表情回應、檢舉、已讀、輸入中、翻譯、使用者語言、附件上傳），`ChatSocket` 自己連線並以使用者身分登入，收 `chat.*` 即時事件，不需要其他 Pusher 函式庫。`conversationList()` 提供含未讀數的對話列表，`conversationController(id)` 提供單一對話的訊息、往前翻頁、輸入中與已讀狀態，斷線重連後會自動補齊。App 需要你的後端提供使用者 token（用 app secret 簽的 JWT）和使用者認證端點（`pusher.authenticateUser`）；建立對話、加成員仍由你的後端呼叫。

## Chat UI kit

`io.hibira.chat.ui` (module `chat-ui`) puts ready-made Jetpack Compose
screens on top of the `chat` client, so an app gets a working chat with a
few lines:

- **`ConversationList`**: the user's conversations, latest first, with
  avatar, title, last-message preview, time and unread badge; live, with
  paging as the user scrolls.
- **`ConversationView`**: one conversation: bubbles grouped by sender, day
  separators, older messages as the user scrolls up, "Seen" under your last
  read message, typing indicator, reaction chips, images and files (system
  file picker built in), edited/deleted states, quoted replies, link
  preview cards, forwarded labels, a pinned bar at the top, and a
  long-press menu to react, reply, copy, forward, pin, edit, delete,
  translate or report. The composer follows the keyboard.
- **`MessageSearch`**: searches one conversation; `onSelect` gets the hit.
- **`ChatComposer`**, **`TypingIndicator`**, **`ChatAvatar`** and the
  formatting helpers on their own, for custom layouts.
- **`HibiraChatTheme`**: `lightChatColors()` / `darkChatColors()` (follows
  the system by default) or your own colours, built-in strings in English,
  繁體中文, 简体中文, 日本語, 한국어, ไทย and Tiếng Việt, all replaceable.

Using an AI coding assistant? Add the [Hibira MCP server](https://hibira.io/mcp-server)
and ask: *"Add a chat screen with Hibira's Android chat UI kit, with a
user-token endpoint on my server."*

```groovy
dependencies {
    implementation 'com.github.hibira-io.hibira-push-android:chat-ui:1.5.0'
}
```

```kotlin
val chat = ChatClient(appId = "YOUR_APP_ID", token = { api.fetchChatToken() })
ChatSocket(key = "YOUR_APP_KEY", client = chat, authenticator = ChatSocket.endpoint("https://api.example.com/pusher/user-auth")).connect()

setContent {
    HibiraChatTheme(displayName = { id -> users[id]?.name ?: id }, avatarUrl = { id -> users[id]?.photo }) {
        var open by remember { mutableStateOf<String?>(null) }
        val id = open
        if (id == null) ConversationList(chat, onSelect = { open = it.id })
        else ConversationView(chat, id, language = "zh-TW")
    }
}
```

Pass `colors = lightChatColors().copy(accent = Color(0xFFE5484D))` to
restyle, `strings = ChatStrings.English.copy(placeholder = "Ask us anything")`
to reword, `allowAttachments = false` to hide the file button. The list asks
the server for each conversation's last message (`include=last_message`);
`previews = false` skips it. Forward shows in the menu when you pass
`onForward = { message -> pickTarget(message) }` (then call
`chat.forward(target, id, message.seq)`); `pins = false` hides Pin and the
pinned bar. Images load with Coil.

### 中文摘要

`chat-ui` 模組是現成的 Jetpack Compose 聊天畫面：`ConversationList`（對話列表，含最後一則訊息預覽、時間、未讀數）與 `ConversationView`（訊息泡泡、日期分隔、往上捲載入更早訊息、已讀、輸入中、表情回應、圖片與檔案、引用回覆、連結預覽卡、轉傳標示、頂部釘選列，長按選單可回應／回覆／複製／轉傳／釘選／編輯／刪除／翻譯／檢舉），另有 `MessageSearch` 搜尋單一對話。`HibiraChatTheme` 可設定淺色／深色、7 種語言字串、使用者名稱與頭像。

## Calls

The `calls` module adds voice and video calls of up to 8 people to any Chat
API conversation, on top of `chat` and WebRTC
([webrtc-sdk/android](https://github.com/webrtc-sdk/android)). Hibira keeps
track of who is in the call and runs the media servers, so you need no media
server of your own. Calls are on for every app that uses the Chat API; change them on the app's
Chat API tab in the Hibira console, or with
`PUT https://hibira.io/api/v1/apps/{app_id}/chat/calls/settings` and an API token.

```groovy
dependencies {
    implementation 'com.github.hibira-io.hibira-push-android:calls:1.5.0'
}
```

Ask for `RECORD_AUDIO` (and `CAMERA` for video) at runtime before joining; the
module's manifest declares them.

```kotlin
// Ring the other members and join (video publishes the front camera):
val call = CallSession.start(context, chat, "trip-1", video = true)

// Someone else's call: ringing holds it until it is answered or ends.
val incoming = chat.incomingCalls().apply { start(lifecycleScope) }
incoming.ringing.collect { c -> /* show answer / decline */ }
// Answer:  CallSession.join(context, chat, c.conversationId, c.id)
// Decline: incoming.decline()

// In the call: show others' video in a SurfaceViewRenderer
renderer.init(call.eglBase.eglBaseContext, null)
call.remoteVideoTracks.collect { tracks -> tracks[userId]?.addSink(renderer) }  // audio plays by itself
call.setMuted(true)
call.setCamera(false)
call.leave()                                      // the call ends when fewer than two are left
```

`ChatClient` also has the call routes on their own (`startCall`,
`activeCall`, `joinCall`, `declineCall`, `leaveCall`, `callTracks`,
`renegotiate`, `callState`, `callHeartbeat`) and `chat.call` events in
`callEvents`, for use with another WebRTC library. Members get a push
notification when a call rings while the app is closed. Each plan includes a
number of call minutes a month, counted per participant.

### 中文摘要

`calls` 模組讓 Chat API 的對話直接通話（語音或視訊，最多 8 人），以 `chat` 模組和 WebRTC 為基礎。`CallSession.start` 發起並加入、`CallSession.join` 接聽、`chat.incomingCalls()` 告訴你有誰打來；`remoteVideoTracks` 是其他人的畫面，聲音會自動播放。媒體伺服器由 Hibira 負責，通話預設開啟，可在 Hibira 主控台該 App 的 Chat API 分頁調整，或用 API 權杖呼叫 `PUT /api/v1/apps/{app_id}/chat/calls/settings`。每個方案每月含一定的通話分鐘數（以每位參與者計）。

## Waiting room

`io.hibira.waitingroom` queues inside the app before calling an API that a
[Hibira waiting room](https://hibira.io/guides/waiting-room) protects (a
ticket drop, a launch). It follows the line live, exchanges the ticket for
a pass when it's the app's turn, and sends the pass as the room's cookie
(`hibira_wr_<room>`), so every Hibira waiting room gate (edge templates,
framework middlewares) lets the app through. Plain Kotlin, API 24 up.

```groovy
dependencies {
    implementation 'com.github.hibira-io.hibira-push-android:waitingroom:1.5.0'
}
```

```kotlin
val prefs = getSharedPreferences("hibira", MODE_PRIVATE)
val room = WaitingRoom(
    key = "APP_KEY", room = "presale",
    code = intent.data?.getQueryParameter("code"), // optional access code or signed invite
    store = object : TicketStore {
        override fun load(key: String) = prefs.getString(key, null)
        override fun save(key: String, ticket: String?) = prefs.edit().putString(key, ticket).apply()
    },
)
room.start()

lifecycleScope.launch {
    room.state.collect { s ->
        when (s) {
            is WaitingRoomState.Waiting -> show("${s.position} in line, about ${s.etaMinutes?.let { Math.ceil(it).toInt() } ?: "…"} min")
            is WaitingRoomState.Turn -> openCheckout()
            is WaitingRoomState.Closed -> show("Sold out")
            is WaitingRoomState.Failed -> show(s.message) // s.code: code_required, bad_code, ...
            else -> showSpinner()
        }
    }
}

// Your API client: the pass goes with every request once it's the app's turn.
val api = OkHttpClient.Builder().addInterceptor(room.interceptor()).build()
```

`code` takes a shared access code or an invite your server signed
(`signInvite` in `@hibira-io/waiting-room/server`): a code that skips the
line goes straight to `Turn` with `priority = true`, and a refused code in
an invite-only room ends in `Failed`. Pass `user` for one-place-per-customer
rooms. With a `TicketStore`, the app keeps its place after a restart.

中文摘要：`io.hibira.waitingroom` 讓 App 在呼叫受等候室保護的 API 前先在 App 內排隊，即時顯示順位，輪到時取得 pass，用 `room.interceptor()` 以 `hibira_wr_<room>` cookie 帶到你的 API。`code` 可帶存取碼或伺服器簽的邀請（直接入場或加入僅限受邀的隊伍），`TicketStore` 讓重開 App 後保留位置。

## Live Chat in your app

`livechat` shows your [Hibira Live Chat](https://hibira.io/live-chat)
workspace's chat full screen inside the app: the same AI assistant, team inbox,
business hours, help articles, photos and files, and look as the website widget.
Conversations carry on between launches.

1. In Live Chat › Mobile apps, add the app's package name (`com.example.shop`).
   Each app counts as one site of your plan.
2. Add the module (JitPack, as above):

```groovy
dependencies {
    implementation 'com.github.hibira-io.hibira-push-android:livechat:1.5.0'
}
```

3. Open it:

```kotlin
import io.hibira.livechat.HibiraLiveChat
import io.hibira.livechat.LiveChatEvent
import io.hibira.livechat.LiveChatOptions

HibiraLiveChat.open(context, LiveChatOptions(workspace = "ws_...", screen = "orders"))

// Optional: hear when the team writes or the visitor closes the chat.
val stop = HibiraLiveChat.addListener { e ->
    if (e is LiveChatEvent.Message) Log.d("chat", "${e.name}: ${e.text}")
}
```

| Option | |
| --- | --- |
| `workspace` | The workspace ID (Live Chat › Widget). |
| `appId` | The package name listed in Mobile apps; the app's own by default. |
| `user` | `LiveChatUser(id, hash, name, email)` for a signed-in user. `hash` is HMAC-SHA256 of the ID with the workspace's identity secret, made on your server (Live Chat › Widget › Verified visitors). |
| `name`, `email` | A guest's details, when the app knows them. |
| `screen` | The screen that opened the chat; the team sees `app://<package>/<screen>`. |
| `topic` | `"sales"` marks a new conversation as a sales inquiry. |
| `language`, `color` | Override the device language and the workspace colour. |

The chat closes on Back or its close button. Photos and files use the system
picker; links in messages open in the browser.
Guide: [hibira.io/guides/live-chat-mobile](https://hibira.io/guides/live-chat-mobile).

### 中文摘要

`livechat` 模組在 App 內以全螢幕顯示 Hibira Live Chat，AI 助理、客服收件匣、營業時間和外觀都跟網站小工具一樣，對話會延續到下次開啟。先在 Live Chat › Mobile apps 加入 App 的 package name（每個 App 算方案裡的一個網站），再呼叫 `HibiraLiveChat.open(context, LiveChatOptions(workspace = "ws_..."))`。已登入使用者可帶 `LiveChatUser`，hash 由你的伺服器產生。

## Building

```sh
./gradlew :push:testDebugUnitTest :push:assembleRelease :chat:test
```

## License

MIT. See [LICENSE.md](LICENSE.md). Based on
[pusher/push-notifications-android](https://github.com/pusher/push-notifications-android),
Copyright (c) 2017 Pusher Ltd.
