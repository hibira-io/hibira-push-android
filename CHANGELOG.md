# Changelog
All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](http://keepachangelog.com/en/1.0.0/)
and this project adheres to [Semantic Versioning](http://semver.org/spec/v2.0.0.html).

## [1.5.0] - Unreleased

### Added
- Chat: quoted replies (`send(replyTo =)`, `Message.replyTo` as a `Quote`),
  mentions (`mentions =`, push even to offline members), pins
  (`pin` / `unpin` / `pins`, `ConversationController.pin(seq, on)`),
  forwarding (`forward`, `Message.forwarded`) and link previews
  (`Message.links`, `linkPreview = false` to skip).
- Chat UI kit: quote in the bubble and a "Replying to" bar in the composer,
  link preview cards, forwarded label, pinned bar, Reply / Forward / Pin /
  Unpin in the long-press menu (`onForward`, `pins` on `ConversationView`),
  `MessageSearch`, and 11 new strings in all 7 languages.

## [1.4.0] - 2026-12-10

### Added
- Live Chat module (`com.github.hibira-io.hibira-push-android:livechat`):
  `HibiraLiveChat.open` shows a Hibira Live Chat workspace's chat full screen
  (`LiveChatActivity`), with verified users, guest name and email, the screen
  that opened it, topic, language and colour; file picker, links in the
  browser, edge-to-edge insets; `addListener` for ready / close / message
  events.
- Push: in-app messages (`HibiraInApp.start`, `trigger`, `stop`,
  `resetFrequency`, `actionHandler`, `style`): native modal, full screen and
  top or bottom banners made in the Hibira portal, with per-device frequency,
  translations, dark mode and view, click and dismiss reports.
- Push: `PushNotifications.setTags` and automatic session reports for segments.
- Push: `PushNotifications.track(name)` reports an event that can start a journey.
- Waiting room module (`com.github.hibira-io.hibira-push-android:waitingroom`):
  `WaitingRoom` queues inside the app for a Hibira waiting room, follows the
  line live (edge socket, polling fallback), keeps the ticket in a
  `TicketStore`, and takes the pass on the app's turn. `interceptor()` /
  `PassInterceptor` send it to your API as the room's cookie. Access codes
  and signed invites (`code`) skip the line or open invite-only rooms.
- The `chat-ui` module (`com.github.hibira-io.hibira-push-android:chat-ui`): a
  Jetpack Compose chat UI kit. `ConversationList` (previews, times, unread
  badges) and `ConversationView` (grouped bubbles, day separators, history
  paging, Seen, typing, reactions, images and files, edit/delete/translate/
  report from a long press), plus `ChatComposer`, `TypingIndicator`,
  `ChatAvatar` and `HibiraChatTheme` (light/dark colours, strings in 7 languages).
- `chat`: `conversations(previews = true)` and `conversationList(previews = true)`
  return and keep live each conversation's `lastMessage` (needs the server's
  `include=last_message`).
- The `calls` module (`com.github.hibira-io.hibira-push-android:calls`): voice
  and video calls in Chat API conversations with WebRTC (`CallSession.start` /
  `join`, mute, camera, leave, remote video tracks).
- `chat`: the call routes on `ChatClient` (`startCall`, `activeCall`,
  `joinCall`, `declineCall`, `leaveCall`, `callTracks`, `closeCallTracks`,
  `renegotiate`, `callState`, `callHeartbeat`), `chat.call` events in
  `callEvents`, and `incomingCalls()` for the ringing screen.

## [1.3.0] - 2026-11-24

### Changed
- Push: the default endpoint is now `https://api.hibira.io`, Hibira's API host.
  `https://ws.hibira.io` keeps working, so existing apps need no change.

## [1.2.0] - 2026-11-16

### Added
- The `chat` module (`com.github.hibira-io.hibira-push-android:chat`): a client for
  the Hibira Chat API's user routes, `ChatSocket` for live `chat.*` events after
  `pusher:signin`, and live views of a conversation (`ConversationController`) and of
  the user's conversations with unread counts (`ConversationListController`).
- Translations: `Message.language`, `Message.translations` and `textFor(lang)`,
  `ChatClient.translate`, `setLanguage` and `me`.

## [1.1.1] - 2026-10-29

### Changed
- The POM project URL now points at https://hibira.io; the repository moved to the POM `scm` block. No code changes.

## [1.1.0] - 2026-10-25

### Changed
- The default endpoint is now `https://ws.hibira.io`. `https://ws.hikibi.io` keeps
  working, so apps on 1.0.0 need no change.

### Removed
- The pre-rename manifest meta-data name `io.hikibi.push:endpoint`; use
  `io.hibira.push:endpoint`.

## [1.0.0] - 2026-10-24

First release of the Hibira fork of `pusher/push-notifications-android` 1.10.0.

### Changed
- Package `com.pusher.pushnotifications` is now `io.hibira.push`; the Gradle module is `push`.
- `BeamsTokenProvider` is `PushTokenProvider`, `BeamsCallback` is `PushCallback`.
- The SDK talks to `https://ws.hikibi.io` by default. Set another host with
  `PushNotifications.setEndpoint` or the `io.hibira.push:endpoint` manifest meta-data
  (`io.hikibi.push:endpoint`, from before the Hikibi → Hibira rename, is read too).
- Published through JitPack as `com.github.hibira-io:hibira-push-android` instead of Maven Central.

The entries below are from the upstream project.

## [1.10.0] - 2024-09-24

### Changed
- Removed firebase-installations dependency in favour of firebase-messaging

## [1.9.2] - 2023-02-22

### Changed
- Revert firebase-iid dependency removal

## [1.9.1] - 2022-12-21

### Changed
- Removed firebase-iid dependency in favor of firebase-installations.

## [1.9.0] - 2022-01-04

### Fixed
- Fix issue with calling stop() then calling start() again

## [1.8.0] - 2021-11-11

### Fixed
- Fix issue #126 and #127

## [1.7.0] - 2021-06-07

### Fixed
- Fix issue #112 and #117

### Changed
- Migrate to AndroidX
- Update Firebase dependencies
- Introduce Android WorkManager in place of Firebase JobDispatcher

## [1.6.2] - 2020-01-27

### Fixed
- Make sure proguard does not interfere with offline job persistence

## [1.6.1] - 2020-01-27

### Fixed
- Don't crash on initialisation if the application manifest contains no metadata whatsoever.

## [1.6.0] - 2020-01-08

### Fixed
- Fix #100 by updating our [moshi dependency](https://github.com/square/moshi) to 1.9. If you use moshi you will also need to upgrade to 1.9 before updating beams.

## [1.5.1] - 2019-12-02

### Fixed
- Fix an issue if the instanceId isn't present when reporting a push notification event

## [1.5.0] - 2019-11-13

### Added
- Support for multiple instances in the same application

## [1.4.6] - 2019-11-01

### Changed
- Better error handling when User already has too many devices
- Better error messages for when server rejects requests

## [1.4.5] - 2019-09-05
- Fix issue #86 Prevent Beams files and shared preferences from being auto backed up

## [1.4.4] - 2019-07-30

### Fixed
- Fix issue #85 JsonEncodingException when loading stored pending operations

## [1.4.3] - 2019-06-07

### Changed
- Update persistent storage layer to use JSON

## [1.4.2] - 2019-05-31

### Fixed
- Fix issue #77 Invalid Class Exceptions in Tape

## [1.4.1] - 2019-05-24

### Fixed
- Improved support for future versions of Firebase

## [1.4.0] - 2019-03-26

### Added
 - Added support for open/delivery acknowledgement webhooks for Authenticated
   Users

## [1.3.0] - 2019-02-28

### Added
 - onNewToken method to MessagingService to allow for easier integration with
   other push notification services

## [1.2.1] - 2019-02-20

### Fixed
 - Sometimes notifications were being marked as delivered with the app being in background.

## [1.2.0] - 2019-02-06

### Added
 - Support for [Authenticated Users](https://docs.pusher.com/beams/concepts/authenticated-users):
 `setUserId` and `clearAllState` functions were added

### Changed
 - Renamed interests methods to clarify that they are device interests

## [1.1.0] - 2018-12-20

### Changed
 - Bumped version to 1.1.0 to denote the release of the SDK stop feature

## [1.0.4] - 2018-12-19

### Added
 - Added method to stop the SDK, deleting all interests and the device from the server

### Fixed
 - Reliability improvements when Beams service is unavailable during application start

## [1.0.3] - 2018-12-19

### Changed
 - Performance and reliability improvements

## [1.0.2] - 2018-12-14

### Fixed
 - Set subscriptions didn't sync interests with server correctly (thanks [@julioromano](https://github.com/julioromano))

## [1.0.1] - 2018-08-08

### Changed
 - Updated token refresh process to its latest form


## [1.0.0] - 2018-07-31

### Changed
 - Bumped version to 1.0.0 for General availability (GA) release.


## [0.10.3] - 2018-07-30

### Changed
 - Updated to the latest FCM dependencies

## [0.10.2] - 2018-07-25

### Changed
 - Improve interest set synchronization when booting

## [0.10.1] - 2018-06-25

### Added
 - Support for initial interest set, which enables migration from 3rd-party services
 - Implemented `setOnSubscriptionsChangedListener` which allows user to register a callback when subscriptions change


## [0.10.0] - 2018-04-23

### Added
 - Example project now includes `NotificationsMessagingService` - this service will handle all
 data notifications sent to the application.

### Changed
 - Changed `setOnMessageReceived` to `setOnMessageReceivedListenerForVisibleActivity` to make it
 clear that it will only run when the activity is visible.

## [0.9.14] - 2018-04-19

### Fixed
 - Bug which caused the SDK to "forget" interest subscriptions on app restart

## [0.9.13] - 2018-04-04

### Changed
 - Add more properties to the DELIVERY event

## [0.9.12] - 2018-03-20

### Fixed
 - Send delivery time in seconds rather than milliseconds when tracking delivery
 - Internal Open Activity to forward the intent extras

## [0.9.11] - 2018-03-12

### Changed
 - Update dependencies to target latest Android API (27) and latest Firebase SDK (11.8.0)
 - Allow '-' in the interest name as service now supports it

## [0.9.10] - 2018-02-26

### Changed
 - Keep metadata in sync

### Fixed
 - Improved invalid JSON error handling
