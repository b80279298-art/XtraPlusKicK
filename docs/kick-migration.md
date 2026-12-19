# Kick migration

Technical notes for the Twitch → Kick migration. Scope, risks and the feature
classification live in [`KICK_MIGRATION_AUDIT.md`](../KICK_MIGRATION_AUDIT.md).

## Layer

New code lives in `app/src/main/java/com/github/andreyasadchy/xtra/kick/`:

| File | Responsibility |
|---|---|
| `KickConfig.kt` | Endpoints, scopes, page limits (no secrets) |
| `model/KickModels.kt` | Serializable API models, tokens, chat segments |
| `api/KickApi.kt` | Official public API client (channels, categories, livestreams, users, chat, introspect) |
| `api/KickWebApi.kt` | Public web API used by kick.com (playback URL, chatroom id) — **unofficial** |
| `api/KickApiException.kt` | Error mapping incl. 401/403/404/429/5xx |
| `auth/KickPkce.kt` | RFC 7636 verifier/challenge/state |
| `auth/KickTokenStore.kt` | AES-256-GCM key in Android Keystore, ciphertext in SharedPreferences |
| `auth/KickAuthRepository.kt` | OAuth lifecycle + backend token exchanger |
| `chat/KickChat.kt` | Chat transport (Pusher), official send, deduplication |
| `player/KickPlaybackRepository.kt` | HLS URL resolution for the existing Media3 player |
| `KickUiMapper.kt` | Kick models → existing `model/ui` (`Stream`, `Game`, `User`) |

The UI keeps consuming `model/ui` items, so screens do not need to be redesigned.

## OAuth 2.1 (PKCE)

1. The app generates `code_verifier` + S256 `code_challenge` and opens
   `https://id.kick.com/oauth/authorize?...`.
2. Kick redirects to the registered redirect URI with `code` and `state`.
3. The **backend** exchanges the code: Kick's token endpoint requires the
   `client_secret`, which must never be shipped in the APK.
4. The backend returns the token JSON; the app stores it encrypted.

Registered scopes (`KickConfig.DEFAULT_SCOPES`): `user:read`, `channel:read`,
`chat:write`, `events:subscribe`.

### Backend contract (confidential client)

Base URL is configured at runtime (`KickBackendTokenExchanger(backendBaseUrl)`).
The backend holds `KICK_CLIENT_ID`/`KICK_CLIENT_SECRET` and talks to
`https://id.kick.com/oauth/token`.

| Method | Path | Body | Response |
|---|---|---|---|
| POST | `/kick/oauth/token` | `{"grant_type":"authorization_code","code":"...","code_verifier":"...","redirect_uri":"..."}` | Kick token JSON (`access_token`, `refresh_token`, `expires_in`, `scope`, `token_type`) |
| POST | `/kick/oauth/refresh` | `{"grant_type":"refresh_token","refresh_token":"..."}` | Same token JSON |
| POST | `/kick/oauth/revoke` | `{"token":"..."}` | `200` |

The backend must not log codes, tokens or secrets. Nothing secret is stored in
the repository or the APK.

## Chat

- **Sending** is official: `POST /public/v1/chat` with `chat:write`.
- **Receiving** officially requires the `chat.message.sent` webhook, i.e. a
  public HTTPS backend that verifies `Kick-Event-Signature` (RSA-SHA256 over
  `Kick-Event-Message-Id.Kick-Event-Message-Timestamp.rawBody`, public key from
  `GET /public/v1/public-key`, never hardcoded). The app exposes
  `KickApi.parseChatWebhook` for that payload.
- Without a backend, `KickCentrifugoChatTransport` reads chat from Centrifugo,
  the realtime websocket used by kick.com: the web API mints the connection URL
  and an anonymous token (`/api/v1/realtime/auth/connection`), and the client
  subscribes to `chatrooms.{id}.v2`. The older `KickPusherChatTransport` stays
  as legacy (the Pusher app key no longer resolves). This is **unofficial** and
  may change; it is isolated behind `KickChatTransport`.
- In the app, the chat tab of a channel resolved through Kick (`ChatFragment`
  argument `isKick`) reads through `KickChatClient`. The Twitch-only parts
  (emotes, badges, PubSub, 7TV, recent messages, sending) are skipped: sending
  waits for Kick OAuth in the UI.
- Multistream companion chat uses the same flag from `Stream.source`, so Kick
  streams read their chat on the Kick transport too.

## Following list and links (no login)

- Without Twitch credentials the followed channels are the local follows;
  `FollowedChannelsDataSource` fills their avatar and live status from the
  public web API (4 requests at a time). The TV home keeps its previous rows.
- `kick.com/{slug}` links open the channel screen (manifest host filter in
  `MainActivity`), which resolves the channel through Kick as above.

## Playback

- Official source: `stream.url` from `GET /public/v1/channels`.
- Fallback (unofficial, opt-in): the `playback_url` of
  `https://kick.com/api/v2/channels/{slug}/livestream` (the running session).
  The channel level `playback_url` can be a stale token that never plays, so it
  is only used when the livestream request itself fails.
- Existing ExoPlayer + HLS reads the variants from the master playlist; Kick
  exposes no quality list. No DRM or access control is bypassed.
- In the player, `ExoPlayerService.loadStreamPlaylistUrl` tries Kick when
  Twitch issues no playback token for the login (the channel does not exist
  there), and `PlaybackState.source` ("kick", DB version 42) makes the player
  resolve a Kick stream directly: Kick's HLS URL is public and a same-named
  Twitch channel is never played instead. The stream-ended check of the
  recovery also asks Kick for Kick streams. `Stream.source = "kick"` marks the
  streams mapped from Kick and drives the chat of the player for them.

## Limitations (official Kick API)

No public API for VODs, clips, emotes, badges, follows, chat history or DVR.
Features that depend on them must be hidden or marked unavailable, never faked.

## Environment probes (2026-12-18)

| Probe | Result |
|---|---|
| `GET https://api.kick.com/public/v1/channels?slug=...` without token | `401 Unauthorized` |
| `GET https://api.kick.com/public/v2/livestreams` without token | `401 Unauthorized` |
| `GET https://kick.com/api/v2/channels/{slug}` | `200`, includes `playback_url`, `chatroom`, `livestream` |
| Pusher websocket host | reachable (`426 Upgrade Required` on plain HTTPS, as expected) |

So the official API always needs an app or user token; without Kick credentials
only the unofficial web channel lookup works.

## Redirect URI

Suggested redirect for the Kick app: custom scheme `xtrakick://oauth`
(intent filter to be added to the manifest when the client id is wired).
The client id is public and may be stored in preferences; the client secret
must only live in the backend environment.

## Build and test

The APK is built by GitHub Actions. Locally:

```bash
./gradlew assembleRelease
./gradlew testDebugUnitTest
```

Unit tests of the Kick layer: `KickPkceTest`, `KickModelsTest`
(`app/src/test/java/com/github/andreyasadchy/xtra/kick/`). They cover PKCE
(RFC vector), JSON parsing, chat segmentation and deduplication; they do not
cover Android UI.

## Public directory (no token)

The official API has no directory without a token, but the kick.com website
itself serves two unauthenticated endpoints (unofficial, may change):

- `GET https://web.kick.com/api/v1/livestreams?limit=&sort=viewer_count_desc[&language=en][&category_id=8][&after=cursor]`:
  live streams with cursor pagination (`data.pagination.next_cursor`).
  `limit` and `sort` are required together and only `viewer_count_desc` is
  accepted; `language` (ISO code) and `category_id` filter the list.
- `GET https://kick.com/api/v1/subcategories?page=&limit=`: the category list
  (Laravel paginator with `last_page`), the same one the kick.com directory uses.
- `GET https://kick.com/api/search?searched_word=`: the website search, which
  returns `channels` (full channel objects, `isLive` flag) and `categories`
  (subcategory objects). Queries shorter than 3 characters return nothing.

The app uses them for the top streams list, the games list, the streams of a
game and the search tabs (channels, streams, categories; the videos tab is
hidden because Kick has no VOD search). Search and account features still need
OAuth.

## Próximos passos (quando houver client ID / backend)

Os pontos de extensão já estão no código; nada precisa ser reestruturado:

- **Login**: `KickPkce` + `KickAuthRepository` (troca do código pelo backend); a UI entraria nos Ajustes.
- **Token**: `KickTokenStore` (keystore) já é lido por `XtraModule.kickApi`, então a API oficial passa a autenticar sozinha; um refresh pode entrar no mesmo lambda.
- **Listas**: `KickStreamsDataSource` e `KickGamesDataSource` prontos para as telas de diretório e categorias.
- **Envio de chat**: `KickApi.sendChatMessage` já implementado; falta habilitar a caixa quando houver token.
- **Leitura oficial de chat**: webhook `chat.message.sent` num backend público.

## Status

| Area | Status |
|---|---|
| Kick API client | Implemented (wired to the channel screen) |
| OAuth PKCE + secure storage | Implemented (backend required for token exchange) |
| Chat send | Implemented in the layer (UI waits for Kick OAuth) |
| Chat read | Centrifugo (web realtime) wired into the channel, player and multistream chat tabs |
| Playback resolution | Implemented (official first, web fallback); player falls back to Kick when Twitch has no token |
| UI models mapping | Implemented |
| Screens rewiring | In progress: channel screen, player, followed channels, top streams, games, category streams, search |
| TV / mobile validation | Pending (no device in this environment) |
| APK verification | Via GitHub Actions |
