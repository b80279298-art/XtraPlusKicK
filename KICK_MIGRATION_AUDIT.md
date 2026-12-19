# KICK_MIGRATION_AUDIT.md

Auditoria técnica da migração **XtraPlus → XtraPlus for Kick**.

- **Fork de trabalho:** `b80279298-art/XtraPlusKicK`
- **Upstream (referência, nunca modificado):** `razeNFR/XtraPlus`
- **Branch de trabalho:** `feature/kick-migration`
- **Data da auditoria:** 2026-12-18
- **Base analisada:** `master` do fork, commit `6806a1cf` (XtraPlus 1.4.26-tv)

---

## 1. Diagnóstico do projeto

### 1.1 Stack

| Item | Valor |
|---|---|
| Linguagem | Kotlin 2.4.21 (505 arquivos `.kt`) + 4 arquivos Java |
| Build | Gradle + Android Gradle Plugin 9.5.0, Kotlin DSL |
| JDK do build | 21 (`jvmToolchain(21)`) |
| compileSdk / targetSdk | 37 |
| minSdk | 24 (Android 7.0) |
| applicationId | `com.github.razenfr.xtratv` |
| Versão | `1.4.26-tv` (versionCode 201) |
| UI | Android Views + ViewBinding, Jetpack Compose, Leanback/TV Material |
| Player | AndroidX Media3 (ExoPlayer 1.11.1) + HLS |
| Rede | OkHttp 5.5.1, Cronet, `android.net.http.HttpEngine` |
| Dados | Room 2.8.5, Paging 3, kotlinx.serialization, Apollo GraphQL 5.2.0 |
| Imagens | Coil 3, Glide 4 |
| Cast | Google Cast sender + MediaRouter (mobile) |
| Testes existentes | 28 arquivos de teste unitário em `app/src/test`, 0 instrumentados |

O build do APK é feito pelo GitHub Actions (`assembleRelease`), conforme informado pelo usuário. O ambiente local desta sessão não tem JDK nem Android SDK, então a compilação local não é possível; a verificação deve ser feita pela CI.

### 1.2 Arquitetura (resumo)

```
XtraApp / XtraModule (DI manual via lazy)
  └─ repository/
       ├─ GraphQLRepository   → gql.twitch.tv (Apollo + persisted queries)
       ├─ HelixRepository     → api.twitch.tv/helix (REST)
       ├─ AuthRepository      → id.twitch.tv/oauth2 (device code / token / revoke)
       ├─ PlayerRepository    → usher.ttvnw.net (playback access token)
       └─ 18 *DataSource      → PagingSource que traduz Twitch → model/ui/*
  └─ ui/ (TV, mobile, player, chat, settings, login, search, ...)
       └─ ViewModels ganham os datasources via factory
  └─ util/chat/              → IRC, EventSub, PubSub, Hermes (WebSocket), 7TV/BTTV
```

O ponto de corte mais limpo é `repository/datasource/*`: os datasources já convertem respostas da Twitch para modelos neutros em `model/ui` (`Stream`, `Game`, `User`, `Video`, `Clip`, ...). A UI consome esses modelos.

### 1.3 Acoplamento à Twitch

208 arquivos (`.kt`, `.java`, `.xml`, `.toml`, `.kts`) mencionam Twitch.

| Domínio/uso | Arquivos |
|---|---|
| `gql.twitch.tv` | 6 |
| `api.twitch.tv` | 1 |
| `id.twitch.tv` (OAuth) | 2 |
| `twitch.tv` (links, imagens, embed) | 50 |
| `usher` (playback) | 13 |

Referências por área: `ui/tv` 33, `ui/player` 15, `util/chat` 13, `ui/common` 9, `ui/chat` 9, `ui/mobile` 5, `model/chat` 6, `repository` 4, `repository/datasource` 3, `cast` 4, `ui/download` 4.

Componentes Twitch principais:
- **API de dados:** `GraphQLRepository`, `HelixRepository`, `AuthRepository`, `PlayerRepository`.
- **Datasources:** 18 arquivos (streams, games, canais seguidos, busca, clipes, vídeos, times, tags, sugestões).
- **Player:** token de playback (`StreamPlaybackAccessToken`, `VideoPlaybackAccessToken`), qualidade, adblock (`Swap+`, VAFT), DVR.
- **Chat:** IRC de leitura/escrita (`ChatReadIRCSocket`, `ChatWriteIRCSocket`), WebSocket, EventSub, PubSub, Hermes, emotes/badges (7TV, BTTV, FFZ).
- **Imagens:** `TwitchApiHelper` normaliza URLs de CDN (`static-cdn.jtvnw.net`).
- **UI:** telas de login (código e web), contas, categorias, canais, clipes, VODs.

---

## 2. Capacidades oficiais da Kick (verificado em docs.kick.com, 2026-12)

API oficial: `https://api.kick.com/public/v1` (OAuth em `https://id.kick.com`). OAuth 2.1 Authorization Code + PKCE. Existe também Client Credentials (app token) para dados públicos.

| Capacidade | Kick oficial | Observação |
|---|---|---|
| OAuth de usuário (PKCE) | Sim | Token endpoint exige `client_id` **e `client_secret`** |
| App token (client credentials) | Sim | Requer segredo do app |
| Perfil do usuário | Sim | `GET /public/v1/users` (`user:read`) |
| Canais (id/slug) | Sim | `GET /public/v1/channels` (até 50 por vez), inclui categoria, título, banner, descrição, `stream` (is_live, viewers, thumbnail, url, idioma, tags, start_time) |
| Categorias | Sim | `GET /public/v2/categories` e busca por nome |
| Livestreams | Sim | `GET /public/v2/livestreams`, paginação por cursor, filtro por categoria/idioma |
| Enviar mensagem no chat | Sim | `POST /public/v1/chat` (`chat:write`) |
| Apagar mensagem | Sim | `DELETE /public/v1/chat/{id}` |
| Receber chat/eventos | **Somente webhooks** | `events:subscribe`; requer servidor público com URL HTTPS e assinatura RSA |
| Seguidores | **Sem endpoint de leitura** | Apenas eventos de webhook |
| VODs | **Não** | Sem API pública de VOD |
| Clipes | **Não** | Sem API pública de clipes |
| Emotes / badges | **Não** | Sem API pública |
| Busca de canais | **Não** | Só por slug/id exatos |
| URL de reprodução (HLS) | **Parcial** | `stream.url` no canal (com token); sem endpoint dedicado de qualidades |
| Chat em tempo real no app | **Não oficial** | Site usa Pusher; a API oficial de leitura é webhook |
| Device Authorization Grant | **Não** | Não documentado; não inventar |

### 2.1 Consequência de segurança do OAuth

O token endpoint da Kick exige `client_secret` na troca do código. Um APK é público e não pode conter segredo. Portanto a troca do código (e o refresh) precisa de um **backend confidencial** ou de um servidor local do usuário. O app deve guardar apenas `client_id`, PKCE verifier e tokens. Isso é documentado e implementado como configuração (`backendBaseUrl`), com o fluxo direto disponível apenas em builds de desenvolvimento.

---

## 3. Classificação das funcionalidades

Legenda: 1 = adaptação direta; 2 = implementação diferente; 3 = depende de API oficial; 4 = depende de servidor externo; 5 = sem suporte oficial confirmado; 6 = investigação adicional.

| Funcionalidade do XtraPlus | Classe | Situação na Kick |
|---|---|---|
| Navegação / menus / telas | 1 | Reutilizável; trocar rótulos e ícones |
| Layouts, tema, tipografia, animações | 1 | Reutilizáveis |
| Lista de canais ao vivo | 3 | `GET /public/v2/livestreams` |
| Página do canal | 3 | `GET /public/v1/channels?slug=` |
| Categorias / jogos | 3 | `GET /public/v2/categories` |
| Busca de categorias | 3 | Endpoint de busca por nome |
| Busca de canais / streams | 5 | Sem busca oficial; só slug exato (fallback) |
| Streamer info (avatar, banner, título, viewers) | 3 | Canais + livestreams |
| Seguidores (seguir/deixar de seguir) | 5 | Sem endpoint; webhook apenas |
| Favoritos locais | 1 | Já locais (Room) — preservados |
| Histórico | 1 | Local — preservado |
| Autenticação | 2+4 | PKCE + backend para o segredo |
| Contas múltiplas | 2 | Reescrever para tokens Kick |
| Player ao vivo | 3+5 | `stream.url`/HLS; qualidades sem API dedicada |
| Adblock / Swap / VAFT / 1440p | 5 | Mecanismos específicos da Twitch; não equivalentes |
| DVR / rewind | 5 | Sem VOD/DVR público |
| VODs | 5 | Sem API pública |
| Clipes | 5 | Sem API pública |
| Chat: receber | 4+5 | Webhooks (servidor) ou Pusher (não oficial) |
| Chat: enviar | 3 | `POST /public/v1/chat` |
| Emotes / badges do chat | 5 | Sem API; pode-se manter 7TV/BTTV se aplicável |
| Chat replay | 5 | Sem histórico público |
| Multistream | 1+3 | Preservável (várias instâncias de player) |
| PiP | 1 | Preservável (Android) |
| Chromecast | 1 | Preservável (envia URL HLS) |
| Downloads | 5 | Sem VOD público; gravação ao vivo é decisão à parte |
| Android TV / D-pad / foco | 1 | Preservável |
| Android Mobile / gestos / orientação | 1 | Preservável |
| Configurações e backup | 1 | Preservável |
| Notificações de canais ao vivo | 4 | Webhooks ou polling |
| Deep links `twitch.tv` | 2 | Mapear para `kick.com` |

---

## 4. Riscos e dependências

1. **Segredo OAuth (bloqueante):** exige backend. Sem ele, login de usuário não funciona em produção.
2. **Reprodução:** a API oficial não documenta endpoint de qualidades; `stream.url` pode bastar para HLS. Fontes alternativas (API web pública) são não oficiais e podem mudar.
3. **Chat em tempo real:** oficialmente só webhooks com servidor. Pusher é o mecanismo do site, não documentado; deve ser tratado como não oficial e substituível.
4. **Escala da reescrita:** 208 arquivos acoplados; a UI de TV (33), player (15) e chat (13) concentram o esforço.
5. **Paridade impossível:** VODs, clipes, emotes, follows, DVR e adblock não têm equivalente oficial. A UI correspondente deve ser ocultada ou marcada como indisponível, nunca simulada.
6. **Sem verificação local:** não há JDK/Android SDK nesta sessão; a validação é pela CI do GitHub Actions.
7. **Tokens:** guardar com Keystore (AES-GCM) e nunca em texto puro; nenhum segredo no APK.

---

## 5. Arquitetura proposta

```
kick/
  KickConfig.kt            endpoints, escopos, limites
  model/KickModels.kt      User, Channel, Category, Livestream, ChatMessage, Token
  api/KickApi.kt           cliente OkHttp + tratamento de erro/limite/cache
  api/KickApiException.kt
  auth/KickPkce.kt         verifier/challenge S256, state
  auth/KickTokenStore.kt   Keystore AES-GCM + SharedPreferences
  auth/KickAuthRepository.kt  authorize / troca via backend / refresh / revogar
  chat/KickChatClient.kt   leitura (transporte plugável) + envio oficial
  player/KickPlaybackRepository.kt  resolução de HLS
```

A integração não altera os modelos de UI existentes: datasources Kick traduzem para `model/ui/*`, permitindo trocar a fonte sem redesenhar as telas.

---

## 6. Plano de execução

1. **Preparação** (feito): clone do fork, upstream, branch `feature/kick-migration`.
2. **Auditoria** (este documento).
3. **Núcleo Kick:** modelos, API, erros, limites, cache.
4. **Autenticação:** PKCE, armazenamento seguro, refresh, logout; backend documentado.
5. **Dados:** canais, categorias, busca por slug, livestreams → modelos de UI.
6. **Player:** HLS via `stream.url`; preservar controles; sem DVR/VOD.
7. **Chat:** envio oficial; leitura por transporte plugável + backend de webhooks documentado.
8. **TV / Mobile:** validar foco, D-pad, layouts; ocultar recursos sem suporte.
9. **Recursos avançados:** multistream, PiP, favoritos, histórico, Cast.
10. **Validação:** testes unitários, build CI, documentação.

Cada etapa é um commit pequeno na branch; nenhum push para o upstream.

---

## 7. Estado de verificação

| Item | Estado |
|---|---|
| Acesso ao fork | OK (autenticado como `b80279298-art`) |
| Clone / upstream / branch | OK |
| Compilação local | **Impossível nesta sessão** (sem JDK/Android SDK) |
| Compilação na CI | A executar após o primeiro push |
| Testes visuais em dispositivo | **Não realizados** (sem dispositivo/emulador) |

---

## 8. Tabela comparativa final (a manter atualizada)

| Funcionalidade | Situação na versão Kick |
|---|---|
| Navegação | Deep links `kick.com` e `twitch.tv`; telas religadas onde há API pública |
| Canais | Tela de canal religada: cabeçalho (canal, usuário, stream ao vivo), abas sem suporte ocultas e chat lido via Pusher quando o canal é Kick |
| Categorias | Lista e streams por categoria pela API web pública (não oficial) |
| Busca | Canais e categorias pela busca do site (não oficial); aba de vídeos oculta (sem VODs) |
| Autenticação | Fora de escopo por decisão do usuário (sem login); a API oficial da Kick exige token |
| Player | HLS da Kick usado quando a Twitch não emite token; chat do player desligado para streams Kick |
| Chat | Leitura via Pusher ligada na tela de canal, no player e no multistream; envio oficial depende de auth Kick na UI |
| Seguidos | Lista local enriquecida com avatar/ao vivo pela API web da Kick quando não há credenciais Twitch |
| Multistream | Preservável |
| PiP | Preservável |
| Histórico | Preservado (local) |
| Favoritos | Preservado (local) |
| Android TV | Preservável |
| Android Mobile | Preservável |
| Chromecast | Preservável |
| VODs / Clipes / DVR / Emotes / Follows | **Sem suporte oficial na Kick** |
