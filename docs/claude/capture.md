# Quick capture

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Quick capture (prompt 18, 2026-10-28)
- **What it is:** park a stray thought in two taps — the **"Capture" Quick Settings tile**, the app icon's **long-press
  shortcut** (both open a one-field dialog over the app in front; Enter or Save stores it), **by voice** (next point) or
  **"Save to Inbox" in the share sheet** (`ACTION_SEND`, `text/plain`; stored at once, no dialog). It becomes a to-do on the
  user's capture list, "Inbox" until they point it elsewhere. No notification and no channel: a toast says it is saved. The
  status screen's "Quick capture" card shows what is waiting, opens the field, and on Android 13+ asks the system to add
  either tile (`StatusBarManager.requestAddTileService`).
- **Voice (prompt 44, 2026-12-29):** the field's mic, the **"Speak a thought" tile** and a launcher shortcut open **Android's own
  speech window** (`RecognizerIntent.ACTION_RECOGNIZE_SPEECH`). No microphone permission; the audio may go to the phone's speech
  service, usually Google's (accepted, TG-Q2). What must hold:
  - **What was heard goes into the field and is never saved by itself**, after what is already there (`CaptureRules.joined`).
  - The tile and the shortcut use `ACTION_VOICE`, an action and not an extra (the tiles' `PendingIntent`s share request code 0).
    The window opens **on the first creation only**: an activity recreated behind it still gets its result.
  - **The language is the window's SK / EN switch**, kept on the phone (`CapturePreferences`, so an account switch leaves it) and
    sent as `EXTRA_LANGUAGE`. Until it is used: the phone's language if it is one of the two, else Slovak. The phone's is read
    from `Resources.getSystem()`, because an app's own locale is narrowed to the languages it has strings for.
  - **The keyboard** is down in voice mode and after a result, up again after a cancel, an error or nothing heard. The dialog
    window's soft input mode does it, since the window gets its focus back only after the result arrives.
  - **The field grows to 5 lines in code, not with a multi-line `inputType`**: that one turns Enter from Save into a new line.
  - **No speech app:** no mic and no switch (needs the manifest's `<queries>` entry), and the tile opens the typed field with a
    line saying why. Only an error's code is ever logged.
  - The speech window is another app's, so 5 s or more of it counts as time in that app. Left so on purpose (decision 44-2).
  - A voice capture opened while a typed one is still open behind other apps comes up on top of it; the typed one stays under it.
  - The speech window can't be unit-tested. It works on the Xiaomi (owner, 2026-12-29); not tried on the S23 yet.
- **The server does all of it** (`POST tracker/capture`, `{ text, url? }`, shared with the desktop tracker since 2026-11-08 —
  decision 18-2): which activity the text names (reused, an archived one restored, or made), the list, the priority, the name cut and
  the note. The phone sends words and a link and decides nothing else, as with mapping.
- **A share (`CaptureRules.shared`):** a browser sends the link as the text and the page title as the subject, so a bare
  link takes the subject as its words; otherwise the text is the thought and its first link also goes as `url` (the server
  keeps one copy in the note). Text is cut to the server's 10 000 characters, never through a surrogate pair.
- **Never lost.** Stored in `capture.db` (its own Room database, like `loops.db`) before anything else, then sent: by
  `CaptureSendWorker` (unique work, `KEEP`, needs a network — at once when online) and after every sync run. Oldest first,
  one request each. **Only a 2xx removes a row** (`added`, `alreadyOpen`, `reopened` all mean it is on the list; a resend is
  `alreadyOpen`). 400 / 413 / 422 marks it refused, keeps it, and goes on to the next; 401 and everything else (offline,
  5xx, 404, 429, 409 `noPriority`) keep it and end the pass. Signed out, nothing is sent; signing in sends it. **An account
  switch drops the queue** (`SyncEngine.onSignedIn`): those thoughts were for the other account's to-dos.
- **The text is the user's own words**: kept only until the server has it, never logged.
- **Stop notes share the queue (prompt 33):** the heads-up's "Note where I stopped" goes to `capture.db`'s own
  `pending_stop_note` table (version 2, `MIGRATION_1_2`) and is sent by the same worker and after-sync pass, after the captures
  (`CaptureSender.stopNote` / `sendAll`). 204 removes it; **400 / 413 / 422 and a 404 with `{ "reason": "noBlock" }`** (the block
  is gone or not the user's) mark it refused, and a refused note is **never sent again** (unlike a capture, whose refusal may be
  passing); a bare 404 (a server from before the route), 409, 5xx and offline wait. An account switch drops them with the
  captures.
