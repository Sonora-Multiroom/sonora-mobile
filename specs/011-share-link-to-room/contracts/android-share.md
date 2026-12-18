# Contract: what Sonora offers to Android and to other apps

The app's only new external interface. The hub's contract (`api/openapi.json`) is unchanged: a
direct share uses `GET` reads already made for Rooms and `POST /api/v2/play` with `uri`, `targetId`
and `targetType` only (FR-013).

## Manifest (`androidApp/src/main/AndroidManifest.xml`)

`MainActivity`:
- `android:launchMode="singleTask"` ([R1](../research.md#r1-one-activity-singletask-shares-through-onnewintent))
- intent filter: `android.intent.action.SEND`, category `DEFAULT`, `mimeType="text/plain"`
- `<meta-data android:name="android.app.shortcuts" android:resource="@xml/shortcuts" />`

## Share target (`androidApp/src/main/res/xml/shortcuts.xml`)

```xml
<shortcuts xmlns:android="http://schemas.android.com/apk/res/android">
    <share-target android:targetClass="sonora.multiroom.mobile.android.MainActivity">
        <data android:mimeType="text/plain" />
        <category android:name="sonora.multiroom.mobile.category.SHARE_TARGET" />
    </share-target>
</shortcuts>
```

## Published shortcuts (one per offered room or group)

| Field | Value |
|---|---|
| id | `<hubKey>:room:<id>` or `<hubKey>:group:<id>` ([R3](../research.md#r3-shortcut-ids-carry-the-hub-the-kind-and-the-id)) |
| short label | the room's or group's name, as the hub gives it |
| long label | the same name |
| icon | the app's launcher icon (`@mipmap/ic_launcher`), for rooms and groups alike |
| categories | `sonora.multiroom.mobile.category.SHARE_TARGET` |
| long-lived | yes |
| intent | `Intent.ACTION_DEFAULT` (= `ACTION_VIEW`; never `ACTION_SEND`, which keeps the shortcut out of the sheet), component `MainActivity`, extra `sonora.multiroom.mobile.extra.TARGET` = the id ([R4](../research.md#r4-launcher-long-press-shows-the-targets-too-tapping-one-opens-start-playback-for-it)) |
| rank | position in `offeredShareTargets` (a new rank alone does not republish) |

- Set with `ShortcutManagerCompat.setDynamicShortcuts`, at most
  `getMaxShortcutCountPerActivity` entries, the first ones in the list. Beyond that cap a selected
  room or group is not published, though Settings counts it as selected.
- Replaced only when the set of published targets or their names change (FR-007). They are removed (`removeAllDynamicShortcuts`)
  only when no hub address is set (FR-009), and never because the hub could not be read.
- Each direct share, and each start from a Start Playback opened by a share, calls
  `ShortcutManagerCompat.reportShortcutUsed(id)` (FR-020).

## Intents the app accepts

| Intent | How the app reads it | Becomes |
|---|---|---|
| `ACTION_SEND`, `text/plain`, no `EXTRA_SHORTCUT_ID` | `getCharSequenceExtra(EXTRA_TEXT)` (may be missing) | `IncomingShare(text, null, coldStart)` → Start Playback with the link |
| `ACTION_SEND`, `text/plain`, `EXTRA_SHORTCUT_ID` (API 29+) | `EXTRA_TEXT`, `EXTRA_SHORTCUT_ID` | `IncomingShare(text, id, coldStart)` → the direct-share decision |
| `ACTION_VIEW` with `sonora.multiroom.mobile.extra.TARGET` | the extra (the activity checks the action, not only the extra) | `IncomingShare("", id, coldStart, fromLauncher = true)` → Start Playback with the target |
| `ACTION_MAIN` / launcher | nothing | the app as today |

- A share is read once ([R1](../research.md#r1-one-activity-singletask-shares-through-onnewintent)):
  - `onCreate` reads the intent only when `savedInstanceState == null`. A recreated activity
    (rotation, process death) gets back the intent that first started it, and must not start it again.
  - `onCreate` and `onNewIntent` both ignore an intent carrying `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`.
    Recents relaunches the task with its original intent, the share included.
  - The decision is `readIncoming(IntentFields)` in `domain/ShareIntent.kt`. `MainActivity` only
    copies the intent's fields into it.
- `coldStart` is true when the share arrives in `onCreate`.
- Missing or empty `EXTRA_TEXT` is the empty text: Start Playback opens with an empty field.
- Other MIME types are not accepted (no intent filter for them).

## Who can send a direct share

The `SEND` filter is exported, as a share target must be. Any installed app can therefore send
`EXTRA_SHORTCUT_ID` with one of the ids above and have Sonora start a link in that room at once,
without a tap. This matches the previous app. Such a start only happens in an idle room
(the direct-share decision), so it never replaces what is playing
([R14](../research.md#r14-any-app-can-send-a-direct-share)).
