# Spotify sign-in

The specification for `provider-spotify`'s `io.github.manuelrtsch.sidetrack.auth` package: the
browser sign-in round trip, the token refresh, and the encrypted session store.

## Provenance

This document is the **clean-room specification**. The package it describes used to be written
with reference to a GPLv3 implementation, which made it a derivative work in a project that was
MIT-licensed at the time. Everything below is stated from public sources plus Sidetrack's own
requirements:

- RFC 6749 (OAuth 2.0 authorization code grant), RFC 7636 (PKCE), RFC 8252 (native apps: loopback
  redirect, no client secret).
- Spotify's public authorization and token endpoint documentation.
- The client id and the scope list below are public values: the id is the desktop ("keymaster")
  client id librespot presents at `login5`, and the scopes are Spotify's documented scope names.
- The behaviour Sidetrack needs is fixed by its call sites and its own product decisions, recorded
  here.

An implementation written from this document is an independent work. **Do not** consult a previous
version of the package — not in this repository's git history (`git log`, `git show`, `git diff`,
`git blame`, `git revert`), not in stale build output, not in logs, not in editor history. If
something in this document is ambiguous, ask instead of looking.

The package in the tree was written this way: the previous implementation and the three tests
written beside it were removed, this document was the only input, and the writer had no access to
the repository's history or any other copy. Its open readings are recorded under *Settled in the
first pass* at the end, so the next change knows what was decided and why.

## What the package owns

| Concern | Owned here |
| --- | --- |
| The user's session material | `SpotifyCredentials`, `SpotifyCredentialStore` |
| The PKCE primitives and the callback parse | `SpotifyPkce` |
| The token endpoint | `SpotifyTokenClient`, `HttpSpotifyTokenClient` |
| The browser round trip and the refresh policy | `SpotifyAuth` |
| The encrypted file the session lives in | `EncryptedSpotifyCredentialStore` |

It does not own playback, the Web API, or the UI. It depends on `:core` only, through
`io.github.manuelrtsch.sidetrack.auth.{EncryptedJsonCredentialStore, CredentialPersistenceException}`,
`io.github.manuelrtsch.sidetrack.storage.{GuardedEncryptedStore, JsonStore}` and
`io.github.manuelrtsch.sidetrack.data.httpFetch`. No Android type may appear in `SpotifyPkce` or in
`HttpSpotifyTokenClient`: both must be testable on a plain JVM.

## Public API

These names and signatures are fixed by call sites that are not changing
(`provider-spotify/.../data/SpotifySession.kt`, `app/.../data/AppSession.kt`,
`app/src/test/.../CredentialStoreGuardTest.kt`, `provider-spotify/src/test/.../SpotifySessionTest.kt`).
Read them; they are the contract.

```kotlin
data class SpotifyCredentials(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtMs: Long,
    val scope: String,
    val tokenType: String = "Bearer"
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean
    companion object { const val REFRESH_WINDOW_MS = 60_000L }
}

interface SpotifyCredentialStore {
    fun read(): SpotifyCredentials?   // total: an unreadable store reads as null
    fun save(credentials: SpotifyCredentials)   // may throw CredentialPersistenceException
    fun clear()                       // total
}

object SpotifyPkce {
    fun verifier(random: SecureRandom = SecureRandom()): String
    fun challenge(verifier: String): String
    fun state(random: SecureRandom = SecureRandom()): String
    fun authorizationUrl(
        clientId: String,
        redirectUri: String,
        challenge: String,
        state: String,
        scopes: String
    ): String
    fun isCallback(target: String): Boolean
    fun parseCallback(target: String, expectedState: String): Callback

    sealed interface Callback {
        data class Code(val code: String) : Callback
        data class Failure(val message: String) : Callback
        data object Ignored : Callback
    }
}

interface SpotifyTokenClient {
    suspend fun exchange(
        clientId: String,
        code: String,
        verifier: String,
        redirectUri: String
    ): SpotifyCredentials

    suspend fun refresh(clientId: String, refreshToken: String): SpotifyCredentials
}

class HttpSpotifyTokenClient(tokenUrl: String = TOKEN_URL) : SpotifyTokenClient

class SpotifyAuth(
    store: SpotifyCredentialStore,
    tokens: SpotifyTokenClient = HttpSpotifyTokenClient(),
    nowMs: () -> Long = System::currentTimeMillis,
    authScheme: String = "sidetrack",
    callbackTimeoutMs: Int = CALLBACK_TIMEOUT_MS   // test seam; see below
) {
    fun hasCredentials(): Boolean
    suspend fun signIn(openBrowser: suspend (String) -> Unit): SpotifyCredentials
    suspend fun accessToken(): String?
    fun clear()
}

class EncryptedSpotifyCredentialStore(
    context: Context,
    name: String = "sidetracks_spotify",
    store: JsonStore = GuardedEncryptedStore(context, name)
) : EncryptedJsonCredentialStore<SpotifyCredentials>(store), SpotifyCredentialStore
```

Constructor parameters that appear above as plain names are constructor `val`/`private val`
properties as the implementation needs; only the order, the names and the defaults are fixed.

## Constants

| Name | Value | Why |
| --- | --- | --- |
| client id | `65b708073fc0480ea92a077233ca87bd` | the desktop client librespot presents; a session must carry the same client as the playback connection |
| redirect path | `/login` | the path the loopback listener answers on |
| callback timeout | 5 minutes | a user who wanders off must eventually free the listener |
| token URL | `https://accounts.spotify.com/api/token` | Spotify's token endpoint |
| token request timeout | 15 s | a token request that hangs must fail rather than hold the sign-in |
| refresh window | 60 s | refresh a minute early so no request races the expiry |
| store file name | `sidetracks_spotify` | legacy name, kept so existing installs keep their session |

Scopes, as one space-separated list sent to the authorize endpoint:

```
app-remote-control playlist-modify playlist-modify-private playlist-modify-public
playlist-read playlist-read-collaborative playlist-read-private streaming
ugc-image-upload user-follow-modify user-follow-read user-library-modify
user-library-read user-modify user-modify-playback-state user-modify-private
user-personalized user-read-birthdate user-read-currently-playing user-read-email
user-read-play-history user-read-playback-position user-read-playback-state
user-read-private user-top-read
```

## `SpotifyCredentials`

`isExpired(now)` is true when `expiresAtMs <= now + REFRESH_WINDOW_MS`, so a token that expires
within the next minute counts as expired.

## `SpotifyPkce`

- `verifier(random)` draws **64 random bytes** from `random`, Base64-URL-encodes them without
  padding, and returns that string (86 characters, inside RFC 7636's 43–128 range, alphabet
  `A–Z a–z 0–9 - _`).
- `challenge(verifier)` is Base64-URL (no padding) of `SHA-256(verifier.toByteArray(US_ASCII))`.
  It must reproduce RFC 7636's appendix B vector:
  `dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk` → `E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM`.
- `state(random)` is the same generator as `verifier`; the CSRF token needs the same entropy.
- `authorizationUrl(...)` returns
  `https://accounts.spotify.com/authorize?client_id=…&response_type=code&redirect_uri=…&scope=…&state=…&code_challenge_method=S256&code_challenge=…`
  with every parameter value URL-encoded as `application/x-www-form-urlencoded` (spaces become
  `+`), in that order. `response_type` is the literal `code`; `code_challenge_method` the literal
  `S256`.
- `isCallback(target)` is true when the request target's path — everything before the first `?`
  and before the first `#` — is exactly `/login`. `/favicon.ico`, `/`, `/login-x` and `/loginx` are
  not callbacks.
- `parseCallback(target, expectedState)` classifies one loopback request target:
  1. Not a callback → `Ignored`.
  2. Parse the query (after `?`, before `#`) as `&`-separated `key=value` pairs, URL-decoding both
     sides; an empty segment is skipped; a pair without `=` has an empty value.
  3. If `error` is present → `Failure`, and this is checked **before** the state. `access_denied`
     reads `Sign-in was cancelled`; any other value reads `Spotify rejected the sign-in: <error>`.
     Presence of the *key* is what counts, so an empty `?error=` is still a failure (Spotify never
     sends one).
  4. If `state` differs from `expectedState` → `Failure("Sign-in could not be verified — please try again")`.
  5. If `code` is missing or empty → `Failure("Spotify did not return an authorization code")`.
  6. Otherwise → `Code(code)`.

## `HttpSpotifyTokenClient`

Both grants are an `application/x-www-form-urlencoded` `POST` to `tokenUrl` with
`Accept: application/json` and the 15 s timeout, through `:core`'s `httpFetch`. Fields, in the order
they are listed here:

| Grant | Fields |
| --- | --- |
| `exchange` | `grant_type=authorization_code`, `code`, `redirect_uri`, `client_id`, `code_verifier` |
| `refresh` | `grant_type=refresh_token`, `refresh_token`, `client_id` |

Response handling, in this order:

1. Body is not valid JSON → `IOException("Spotify returned an unreadable token response (HTTP <status>)")`.
2. Status is not 2xx → `IOException("<error_description>")`, or
   `"Spotify token request failed (HTTP <status>)"` when `error_description` is missing or empty.
3. `access_token` missing or empty → `IOException("Spotify did not return an access token")`.
4. Otherwise build `SpotifyCredentials`:
   - `expiresAtMs = System.currentTimeMillis() + expires_in * 1000`, with a missing or negative
     `expires_in` counting as `0`.
   - `refreshToken` = `refresh_token` when it is present and non-empty; otherwise the token the
     caller already had (`previousRefresh`), which is `null` for an exchange. A rotated refresh
     token therefore replaces the old one, and a refresh that does not rotate keeps it.
   - `scope` = `scope`, or `""` when absent.
   - `tokenType` = `token_type`, or `Bearer` when absent.

Both timeout and transport failures may surface as `IOException` from `httpFetch`; do not swallow
them.

## `SpotifyAuth`

### Construction

Holds the store, the token client, a clock (`nowMs`) and the app's URL scheme. Nothing in the
constructor touches disk, the network or the clock.

### `hasCredentials()`

`true` when the store yields a session. Never throws: a throwing store reads as signed out, because
this is called while the UI composes.

### `clear()`

Clears the store. Never throws.

### `signIn(openBrowser)`

1. Generate a verifier and a state.
2. Open a `ServerSocket` bound to `127.0.0.1` on port `0` (the OS picks), backlog 1, with
   `soTimeout` set to the callback timeout. `redirectUri` is `http://127.0.0.1:<port>/login`.
3. Build the authorize URL with the client id, that `redirectUri`, the S256 challenge of the
   verifier, the state and the scope list.
4. Call `openBrowser(url)` — the app owns launching the browser.
5. Read the callback (below) until a code arrives, then exchange it with the token client
   (`code`, `verifier`, `redirectUri`, client id), persist the result, and return it.
6. Close the socket on every exit path, including cancellation and failure.

The listener is created **before** the browser is opened, because the redirect URI carries its port.

Persisting: `store.save` is called and its `CredentialPersistenceException` propagates unchanged.
Any other exception from `save` is wrapped in a `CredentialPersistenceException` with `:core`'s
`EncryptedJsonCredentialStore.SAVE_FAILED` text, so the caller can tell "signed in for this run,
lost for the next launch" from "sign-in failed".

Failures are `IOException`s whose message goes straight into the app's notice bar:

| Situation | Message |
| --- | --- |
| no callback within the timeout | `Sign-in timed out — please try again` |
| `Callback.Failure` from `parseCallback` | that failure's message |
| cancellation | rethrow `CancellationException`, do not wrap |

Reading the callback: accept a socket; read the request line (`<method> <target> <version>`); take
the second space-separated token as the target; classify it with `parseCallback`; answer the
socket with a page describing that result; then act — `Code` returns the code, `Failure` throws, and
`Ignored` (a favicon request, a probe, a reload of the waiting page) loops back to `accept()` and
keeps waiting. A malformed request line is an `Ignored` request.

Listening work happens off the caller's thread (`Dispatchers.IO`); `accept()` throwing
`SocketTimeoutException` becomes the timeout message; any other `IOException` is rethrown only if
the coroutine is still active (a cancelled sign-in closes the socket, and that `IOException` must
not be reported to the user). When the coroutine is cancelled, register a completion handler that
closes the accepted socket so `accept()` cannot outlive it, and dispose that handler in `finally`.

### The landing page

Serving the browser tab is part of the sign-in UX: it is the last thing the user sees on the way
back to the app, and it must say what happened.

Response: exactly one `HTTP/1.1 200 OK`, `Content-Type: text/html; charset=utf-8`,
`Content-Length` in bytes, `Connection: close`, then a complete HTML document. One response per
request, one document per response; write failures are swallowed (the browser may already be gone).

Content, per classification:

| Result | Title (also `<title>`, as `<title> · Sidetrack`) | Hint |
| --- | --- | --- |
| `Code` | `Welcome to Sidetrack` | `Signed in successfully.<br>You can now close this page.` |
| `Failure` | `Sign-in did not finish` | `Return to Sidetrack and try again.` |
| `Ignored` | `Waiting for Spotify…` | `Complete sign-in in the browser.` |

The hint is HTML (note the `<br>`), so it is inserted as markup, not escaped. The title is
inserted as text.

The document also carries one prominent link, labelled `Open Sidetrack`, whose `href` is
`<authScheme>://auth`. That is why `SpotifyAuth` takes the scheme: the app's build type decides it.

Presentation requirements — the page should look like the app's settled status screens, not like a
browser default:

- Self-contained: no external stylesheet, font, script or image; it is served once, offline.
- Dark, and honest about it: `color-scheme: dark`, a near-black page on the app's dark surface
  colour, white text.
- Centred single column, `max-width` around 360 px, `lang="en"`, `charset` and a
  `width=device-width,initial-scale=1` viewport.
- The record mark from the app's status screens, drawn inline as SVG with
  `role="img"` and an `aria-label` equal to the title. The accent colour is runtime theme state
  and unreachable from a served page, so a neutral near-black/white palette stands in for it.
- A title, a quieter hint, then one full-width, rounded, 48 px-minimum link with a visible
  `:focus-visible` outline; sizes may scale with viewport height but must stay legible.
- No motion beyond a short colour transition on the link, and none of it under
  `prefers-reduced-motion: reduce`.

### `accessToken()`

Returns a usable access token, or `null` when there is none. Serialised by a `Mutex` so concurrent
callers share one refresh.

1. Read the store; a throwing read means `null`.
2. Not expired by `nowMs()` → return its `accessToken`.
3. No `refreshToken` → `null`.
4. `tokens.refresh(CLIENT_ID, refreshToken)`; any failure → `null` and the store is **not** written
   (the next call retries the same refresh token).
5. On success: if the refreshed `scope` is empty, keep the scope already stored, since a refresh
   response need not repeat it.
6. Save the refreshed session; a `save` that throws is ignored — the token is still returned,
   because it is valid for this run.
7. Return the new `accessToken`.

## `EncryptedSpotifyCredentialStore`

A `SpotifyCredentialStore` over `EncryptedJsonCredentialStore`, which already provides the total
`read()`/`clear()` and the `save()` that raises `CredentialPersistenceException`. This class only
maps the fields.

JSON keys and their encoding:

| Key | Field | Encoding |
| --- | --- | --- |
| `access_token` | `accessToken` | required; empty or absent → `decode` returns `null` |
| `refresh_token` | `refreshToken` | empty string ↔ `null` |
| `expires_at_ms` | `expiresAtMs` | absent → `0` |
| `scope` | `scope` | absent → `""` |
| `token_type` | `tokenType` | absent → `Bearer` |

The name parameter defaults to `sidetracks_spotify`; do not rename it, and do not change the key
names — both are what existing installs already hold.

## Tests to write

Put them in `provider-spotify/src/test/java/io/github/manuelrtsch/sidetrack/`, in the style of the
module's other tests (JUnit 4, `runTest`/`runBlocking`, Robolectric where Android or a real
`HttpServer` is involved, names in backticks). The module's Kover floors are 77 % line / 61 %
branch and must not be lowered.

PKCE — `SpotifyPkceTest`:

- the RFC 7636 appendix B challenge vector;
- a generated verifier is 43–128 characters of `A-Za-z0-9-_`, and two draws differ;
- `state()` is URL-safe and non-empty;
- `authorizationUrl` starts with the authorize endpoint and carries `response_type=code`,
  `code_challenge_method=S256`, the challenge, the state and the encoded scope
  (`streaming+user-read-private`), with `client_id`/`redirect_uri` encoded;
- a `Code` callback for the matching state; a `Failure` for a mismatched state; a `Failure` for
  `error=access_denied` with the cancelled wording; a `Failure` for any other error naming it;
- a callback without a code is a `Failure`;
- `/favicon.ico` and `/` are not callbacks and parse as `Ignored`;
- a callback with a fragment and with percent-encoded values is parsed correctly.

Token client — `SpotifyTokenClientTest`, driving `HttpSpotifyTokenClient` against a local
`com.sun.net.httpserver.HttpServer`:

- the code exchange sends all five fields, form-encoded (`code/with+chars`, `verifier-=`),
  with the form content type, and maps `expires_in` to an `expiresAtMs` in the future;
- a refresh sends the three fields;
- a rotated `refresh_token` replaces the old one, and an absent one keeps it;
- a missing `token_type` falls back to `Bearer`, a missing `scope` is empty, no `refresh_token`
  on an exchange is `null`;
- a 400 carries Spotify's `error_description`;
- a non-2xx without `error_description` names the status;
- an HTML body is reported as unreadable, naming the status;
- a 2xx without `access_token` is a failure with the documented message.

Auth — `SpotifyAuthTest`:

- a valid stored token is returned without calling `refresh`;
- a token inside the refresh window is refreshed, saved, and the new token returned;
- a failed refresh returns `null` and leaves the store untouched;
- a refresh whose save throws still returns the new token;
- an unreadable store means no token and `hasCredentials() == false`;
- `signIn` completes against a real loopback listener: parse the authorize URL the fake
  `openBrowser` receives, hit `redirect_uri?code=…&state=…` from another thread, and assert the
  returned credentials, that they were saved, and that the page the browser got contains
  `Welcome to Sidetrack` and `sidetrack://auth`, exactly one `<!doctype html>` and one `</html>`
  (the listener must not answer twice);
- `signIn` reports a timeout as `Sign-in timed out — please try again` (use a short timeout path or
  a cancelled clock rather than a five-minute wait);
- `signIn` surfaces `Callback.Failure` messages, and a mismatched state never exchanges a code;
- a `save` that fails with a non-`CredentialPersistenceException` surfaces a
  `CredentialPersistenceException` with the `SAVE_FAILED` text;
- `clear()` empties the store.

Store — `EncryptedSpotifyCredentialStoreTest` (Robolectric): a session round-trips through a
`JsonStore` fake; a document without `access_token` decodes as `null`; missing optional keys take
their defaults; the keys written are exactly `access_token`, `refresh_token`, `expires_at_ms`,
`scope`, `token_type`.

## Gates before handing back

```sh
./gradlew :provider-spotify:testDebugUnitTest
./gradlew testDebugUnitTest
./gradlew spotlessApply
./gradlew :provider-spotify:koverVerifyDebug
```

`./gradlew testDebugUnitTest` covers the call sites that are already in the tree
(`SpotifySessionTest`, `CredentialStoreGuardTest`, the `:app` sign-in surfaces); a change that only
passes the module's own tests is not finished.

The whole-app gates run against the published Sidekit unless it lacks an API the tree uses, in
which case `-PsidetrackLocalSidekit=true` builds against the sibling checkout.

## Settled in the first pass

Readings the specification left open, decided by the implementation and kept here so they are
choices rather than accidents:

- **`callbackTimeoutMs`** is a fifth constructor parameter, last and defaulted to the five-minute
  constant. The timeout test needs it and no call site names it.
- **`?error=` with an empty value** is a failure, not an absent error — the key's presence decides.
- **An absent `state`** differs from the expected one and fails as unverified, which is what RFC
  6749 §10.12 wants.
- **A cancelled refresh** in `accessToken()` is rethrown, not folded into `null`: a cancelled
  coroutine must not look like a dead token.
- **Duplicate query keys**: the last occurrence wins.
- **Malformed percent escapes** decode to the raw text instead of throwing, so a stray probe cannot
  fail a sign-in; a request line that cannot be read at all (peer hung up) is treated as a
  non-redirect and the listener keeps waiting. Only a *read timeout* becomes the timeout message.
- **The landing page palette** is neutral near-black and white, since Sidekit's accent is runtime
  theme state; the record geometry, the copy and the link are the specified ones.
