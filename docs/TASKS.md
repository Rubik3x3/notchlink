# Small tasks

Each task stands on its own and gets its own commit. Read [DEVELOPMENT.md](DEVELOPMENT.md) first. When you finish one, delete it from
this list in the same commit. `Server.kt` and the tests are the ones in `android/` unless it says otherwise.

## 1. Answer 400 to a malformed message on Android

**Goal:** a `register` or `prepare-upload` with broken or incomplete JSON throws `JSONException`. `serve` only catches
`IOException`, so the error reaches the system and closes the app.

**Files:** `android/app/src/main/java/ar/talarico/notchlink/Server.kt`, function `serve`.

**Steps:**
1. On the line that calls `route(req, ip, sender)`, add another `catch` for `JSONException`.
2. Make it return `Reply(400, keepAlive = false)`.

`JSONException` is already imported.

**Don't touch:** the existing `catch` or the certificate check.

**Check:** in `android/`, `./gradlew testDebugUnitTest lintDebug`. Then install it and send a file each way.

**Expected:** it compiles, the tests pass and transfers still work.

## 2. Test that the Mac translations are complete

**Goal:** a key missing in one language fails a test. On Android, lint already checks it.

**Files:** a new one, `Tests/NotchLinkTests/TranslationTests.swift`.

**Steps:**
1. Find `Resources/` from `#filePath`, going up three levels.
2. Read each `Localizable.strings` with `NSDictionary(contentsOf:)`.
3. Compare each language's set of keys with the one in `en.lproj`.
4. Start the file with two lines on what it is for.

**Don't touch:** the files in `Resources/`.

**Check:** `swift test`. Delete a key from one language, see it fail and put it back.

**Expected:** all tests pass, with one more.

## 3. On Android, end a transfer abandoned between two files

**Goal:** if the Mac disappears after finishing one file and before starting the next, the phone leaves the transfer open.
Today only a file cut halfway expires.

**Files:** `Server.kt`, functions `prepare`, `upload` and `expire`.

**Know first:** `watch`, in `Sources/LocalSendKit/Server.swift`, solves the same on the Mac side.

**Steps:**
1. Add to `Session` the time of the last data received, with `SystemClock.elapsedRealtime()`.
2. Update it in `addProgress` and when a file ends.
3. When the session is created, schedule a check with `expiry.postDelayed`. If `RESUME_WINDOW_MS` went by without data, call
   `end(complete = false)` on another thread, holding `lock`. If not, schedule it again for the time left.

**Don't touch:** the waiting time or what `end` does.

**Check:** in `android/`, `./gradlew testDebugUnitTest lintDebug`. On real devices, send several large files from the Mac and
turn off its Wi-Fi. Repeat it until one cut falls between two files.

**Expected:** in a little over a minute the phone says it was cut off and accepts another transfer.
