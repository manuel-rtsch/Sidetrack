# Playback

Playback is split between provider engines and the shared `PlaybackController`. This page records
the rules that keep audio settings, sleep fades, seeks and chapters consistent across providers;
what each service can do is in [`providers/README.md`](providers/README.md).

## Audio settings rebuild the player

`PlayerConfig` is consumed at construction and librespot 0.8 exposes no runtime setter for gapless
or normalisation. `SpotifyPlayback.reconfigure()` / `LibrespotPlaybackEngine` therefore build a new
player at the next silent moment — pause, stop or item load — so a toggle reaches the next track and
never steps the gain mid-track. Gapless takes effect at exactly the handover it describes;
normalisation leaves the current track on the gain it started with.

Not taken: vendoring `librespot-playback` for `SetGapless` / `SetNormalisation` commands — a second
crate to keep in step with librespot upgrades.

## The sleep fade is the engine's volume, not the item's gain

`PlaybackEngine.setVolume(multiplier)` is the seam both engines honour: Media3 forwards it to
`ExoPlayer.volume` at the sink, librespot to the native `Volume` atomic (storing `sqrt` because its
getter squares). The ramp multiplies with ReplayGain instead of replacing it, and lives on
`PlaybackController`, whose scope outlives the screen.

- **Fifteen seconds, linear in decibels, with a −40 dB floor and a 2% landing.** Amplitude curves
  read as a five-second fade however long they ran: a raised cosine is already 6 dB down at its
  midpoint. Decibels are what an ear hears as even. The floor is the second correction, from
  listening: a −60 dB ramp spends its last seconds below anything a phone speaker puts in a room,
  so the fade was audibly over well before the pause. Silence is then held for one second so the
  pause itself cannot be heard.
- **End of track** is the same ramp timed by the item: once fifteen seconds or less remain it fades
  over exactly the time left, with no hold, and never pauses itself — the item's own end stays the
  pause point, so the queue parks instead of advancing. A seek re-arms the tail; a pause cancels it
  and does not re-arm, because the pause is a decision to keep hearing that item. Once the queue
  ends, the pause keeps the faded level rather than restoring unity under a buffer nobody will hear.
- **End of chapter** uses the same boundary timer against the current chapter's end for a chaptered
  item; an item without chapters falls back to the track boundary. A chapter end is not a player
  event, so the timer pauses the playback itself.
- Timed by the item's duration, the tail can outlive the audio by a second or two: librespot
  reported the end of a track ~1.7 s before its metadata duration during the device check. By then
  the ramp is near the floor, so the difference is inaudible; the alternative, reading the real
  stream length, is not available before the last buffer.
- Heard on the SP-01 over both librespot and Media3, countdown and end-of-track, including pause and
  clear mid-ramp.

## Device-library loudness and gapless

- `ReplayGainTags` reads ID3v2 `TXXX` and Vorbis comments itself (no platform API, no dependency) and
  `LocalRuntime` reads the tag before preparing the source, so a missing or malformed tag means
  unity rather than an exception. `ReplayGainAudioProcessor` applies track gain with album gain as
  fallback; the preference takes effect from the next item. The Spotify path is deliberately
  untouched — librespot normalises on its own.
- **Gapless is the player's queue, not a re-prepare.** `ExoPlayerMedia3Player` holds the current
  source plus the queue's next head, so at the boundary the player answers the start and the app's
  own start is a no-op path rather than a second preparation. Repeat-track and the last item carry
  no preview.
- A phone library's MP3s are only as gapless as their encoder delay and padding; the device check
  proved the handoff with a FLAC pair (no delay to declare), where the seam is sample-exact. A click
  heard on an MP3 pair is the fixture, not the queue — worth remembering before filing it as a bug.

## Transport state and seeks

- **`Transport` is one state** (`Idle | Starting | Buffering | Playing | Paused | Failed`) with a
  start watchdog longer than the slowest provider connect. `PlaybackDriver` owns commands, the
  queue transition and the transport state; the UI reads that state rather than the player object.
- **A refill is not a pause.** ExoPlayer's `isPlaying` is false while it buffers, so a seek made the
  engine publish `Paused` and the transport button flipped to play for the 2–3 s of every refill.
  The engine asks the player whether it still means to play (`playWhenReady`) and stays quiet when
  it does: `Buffering` is already the state the UI shows for waiting, and a real pause comes from the
  command that asked for it.
- **A run of seeks is bundled into the last one, in the driver.** Every entry point — the keypad, a
  drag on the bar, the notification, another client — ends in `PlaybackDriver.seekTo`, so one
  `SeekBundler` there covers every provider and every input. A player answers a seek by buffering
  again, so ten presses would buy ten refills and the sound would arrive long after the finger
  stopped; the first seek of a quiet spell still goes out at once, and only the ones that follow
  within the window collapse. The offset survives two ways: a pause or a resume flushes it (the
  player would otherwise stop, or start, somewhere the bar is not showing) and an item change
  cancels it (that offset belonged to the item being replaced). The screen keeps only what it needs
  for itself — the offset a run of presses is building from — so the keypad holds no debounce of its
  own.
- **An answer to a seek the user replaced is dropped.** The player works through seeks in order, so
  a target superseded a second ago can be confirmed after the newer one already was — adopting it
  moved the bar back while the audio played on. `PlaybackClock` keeps the replaced targets for the
  confirm window and treats a position that matches one of them as stale; a position that matches
  nothing is news (a clamp to the end of the item, another client's seek) and is adopted. A refill
  that ends on the target also ends the hold, because Media3 sometimes confirms it that way only.

## Chapters

A `Track` may carry `Chapter`s in start order (`MediaItems.kt`); Jellyfin is the only provider that
delivers them today. No capability flag is needed because no control changes shape:

- Previous/Next step one chapter at a time when the current item has chapters, and fall through to
  the usual track skip at the first/last chapter or on an item without chapters.
- The Now Playing seek row shows the current chapter number in its middle slot.
- The sleep timer offers End of chapter only when the current item has chapters; otherwise the mode
  falls back to End of track.
- Chapters are derived metadata and are not part of `MediaKey`; queue persistence keeps them so a
  resumed book can still step chapters after a restart.
