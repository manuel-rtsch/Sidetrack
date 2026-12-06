//! Catalog reads over librespot's authenticated session (spclient + pathfinder).
//!
//! The public Web API has a shared quota that is exhausted by ordinary desktop-client
//! credentials. The first-party endpoints used by the Spotify clients do not share that quota, so
//! Sidetrack reads its library, search, artist and collection data through them instead.

use std::collections::{HashMap, HashSet};
use std::future::Future;
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use bytes::Bytes;
use futures_util::future::join_all;
use http::header::{HeaderValue, ACCEPT, AUTHORIZATION, CONTENT_TYPE};
use http::Method;
use librespot_core::spclient::SpClientError;
use librespot_core::Session;
use librespot_core::SpotifyUri;
use librespot_metadata::image::Images;
use librespot_metadata::restriction::Restrictions;
use librespot_metadata::{Album, Artist, Episode, Metadata, Playlist, Show, Track};
use librespot_protocol::context::Context;
use librespot_protocol::extended_metadata::{
    BatchedEntityRequest, BatchedExtensionResponse, EntityRequest, ExtensionQuery,
};
use librespot_protocol::extension_kind::ExtensionKind;
use librespot_protocol::playlist4_external::{
    Add, Delta, Item as PlaylistItem, ItemAttributes, ListAttributes, ListAttributesPartialState,
    ListChanges, Op, Rem, SelectedListContent, UpdateListAttributes,
};
use protobuf::{EnumOrUnknown, Message, MessageField};
use serde::Serialize;
use serde_json::{json, Value};
use std::time::{SystemTime, UNIX_EPOCH};

const PATHFINDER_BASE: &str = "https://api-partner.spotify.com";
const SEARCH_QUERY_HASH: &str = "d9f785900f0710b31c07818d617f4f7600c1e21217e80f5b043d1e78d74e6026";
const COLLECTION_PAGE: i32 = 500;
const COLLECTION_PAGES: usize = 100;
const MAX_PAGE: usize = 200;
/// Library collections are small enough to read in full, but re-reading them on every screen
/// would be wasteful. Entries expire so changes made on another device still show up.
const COLLECTION_CACHE_TTL: Duration = Duration::from_secs(120);

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
struct TrackJson {
    id: String,
    title: String,
    artist: String,
    artist_id: String,
    album_id: String,
    art_res: i32,
    duration_ms: i64,
    explicit: bool,
    playable: bool,
    uri: String,
    art_url: Option<String>,
}

/// A station's tracks plus the playlist that backs it. The playlist id lets the app save the
/// station to the user's library with the same rootlist write it uses for any other playlist.
#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct StationJson {
    playlist_id: Option<String>,
    tracks: Vec<TrackJson>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct AlbumJson {
    id: String,
    title: String,
    artist: String,
    artist_id: String,
    year: i32,
    art_res: i32,
    tracks: Vec<TrackJson>,
    art_url: Option<String>,
    track_count: i32,
}

/// What the signed-in user may do to one playlist. Add and remove are separate so a future
/// transport can report one without the other; Spotify currently grants them together.
#[derive(Debug, Clone, Copy, Serialize)]
#[serde(rename_all = "camelCase")]
struct PlaylistEditJson {
    can_add_items: bool,
    can_remove_items: bool,
    can_rename: bool,
    can_delete: bool,
}

fn playlist_edit(can_edit_items: bool, owned: bool) -> PlaylistEditJson {
    // `can_edit_items` is the service's own permission bit. A playlist the user owns is editable
    // even when the decorated metadata omitted capabilities. Renaming and deleting are owner-only:
    // a collaborator may edit items without being allowed to change the playlist itself.
    let editable = can_edit_items || owned;
    PlaylistEditJson {
        can_add_items: editable,
        can_remove_items: editable,
        can_rename: owned,
        can_delete: owned,
    }
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct PlaylistJson {
    id: String,
    name: String,
    owner: String,
    owner_id: Option<String>,
    art_res: i32,
    tracks: Vec<TrackJson>,
    art_url: Option<String>,
    track_count: i32,
    /// Whether the signed-in user may add or remove items. The add-to-playlist picker only
    /// offers playlists that report `true`, so a followed playlist cannot be chosen and then
    /// rejected by the service. Kept for older readers; [actions] breaks it into add/remove.
    editable: bool,
    actions: PlaylistEditJson,
    #[serde(skip_serializing_if = "Option::is_none")]
    folder: Option<String>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct ArtistJson {
    id: String,
    name: String,
    art_res: i32,
    album_ids: Vec<String>,
    art_url: Option<String>,
    album_count: i32,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct EpisodeJson {
    id: String,
    title: String,
    show: String,
    show_id: String,
    published: String,
    art_res: i32,
    duration_ms: i64,
    video: bool,
    uri: String,
    art_url: Option<String>,
    description: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    number: Option<i32>,
    explicit: bool,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct ShowJson {
    id: String,
    name: String,
    publisher: String,
    art_res: i32,
    episodes: Vec<EpisodeJson>,
    art_url: Option<String>,
    episode_count: i32,
    description: String,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct CollectionJson {
    #[serde(rename = "type")]
    kind: String,
    id: String,
    title: String,
    subtitle: String,
    /// Who the page credits above its rows; the Kotlin side renders this, not `subtitle`.
    credit: String,
    /// One of `Artist`, `Owner`, `Publisher`; stations are Kotlin-side and never cross here.
    credit_kind: String,
    /// An album's release year; absent for playlists and shows.
    #[serde(skip_serializing_if = "Option::is_none")]
    year: Option<i32>,
    art_res: i32,
    items: Vec<Value>,
    artist_id: Option<String>,
    art_url: Option<String>,
    total_items: i32,
    has_more: bool,
    /// Present for a playlist only; albums and shows have no edit actions.
    #[serde(skip_serializing_if = "Option::is_none")]
    actions: Option<PlaylistEditJson>,
    #[serde(skip_serializing_if = "Option::is_none")]
    description: Option<String>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
struct SearchJson {
    tracks: Vec<TrackJson>,
    artists: Vec<ArtistJson>,
    albums: Vec<AlbumJson>,
    playlists: Vec<PlaylistJson>,
    shows: Vec<ShowJson>,
}

fn id_of(uri: &SpotifyUri) -> String {
    uri.to_id().unwrap_or_default()
}

fn uri_of(id: &str, kind: &str) -> String {
    if id.starts_with("spotify:") {
        id.to_string()
    } else {
        format!("spotify:{kind}:{id}")
    }
}

fn spotify_uri(id: &str, kind: &str) -> Result<SpotifyUri, String> {
    SpotifyUri::from_uri(&uri_of(id, kind)).map_err(|e| format!("invalid URI: {e}"))
}

fn image_url(images: &Images) -> Option<String> {
    let preferred = [
        librespot_metadata::image::ImageSize::DEFAULT,
        librespot_metadata::image::ImageSize::SMALL,
        librespot_metadata::image::ImageSize::LARGE,
    ];
    for size in preferred {
        if let Some(image) = images.iter().find(|image| image.size == size) {
            return image
                .id
                .to_base16()
                .ok()
                .map(|id| format!("https://i.scdn.co/image/{id}"));
        }
    }
    images
        .first()
        .and_then(|image| image.id.to_base16().ok())
        .map(|id| format!("https://i.scdn.co/image/{id}"))
}

fn artist_name_and_id(artist: Option<&librespot_metadata::Artist>) -> (String, String) {
    match artist {
        Some(artist) => (artist.name.clone(), id_of(&artist.id)),
        None => ("Unknown artist".to_string(), String::new()),
    }
}

/// Where a row's audio comes from, and whether it can start at all.
#[derive(Debug, PartialEq)]
struct AudioTarget {
    playable: bool,
    uri: String,
}

/// Pick the URI the transport should load for a catalogue row.
///
/// A normal record plays itself. Spotify keeps a metadata record for a catalogue entry it has
/// replaced with a new gid: that record has no `file` list and a `STREAMING` restriction whose
/// allow-list is empty, while `canonical_uri` (and usually an `alternative`) names the live release
/// the official clients play. Such a record plays its canonical replacement; librespot 0.8 never
/// reads `canonical_uri`, so the redirect has to happen here. A dead record with neither audio nor
/// a replacement cannot start, and `playable` says so.
fn audio_target(
    id: &str,
    files: usize,
    alternatives: usize,
    canonical: Option<&str>,
) -> AudioTarget {
    let canonical = canonical.filter(|_| files == 0);
    AudioTarget {
        playable: files > 0 || alternatives > 0 || canonical.is_some(),
        uri: canonical
            .map(|canonical| uri_of(canonical, "track"))
            .unwrap_or_else(|| uri_of(id, "track")),
    }
}

/// Logged whenever [audio_target] turns a row dark: the raw entries are the only way to tell which
/// market or catalogue Spotify excluded, and an empty allow-list reads like absence at a glance.
fn describe_restrictions(restrictions: &Restrictions) -> String {
    restrictions
        .iter()
        .map(|restriction| {
            let catalogues = if restriction.catalogue_strs.is_empty() {
                "none".to_string()
            } else {
                restriction.catalogue_strs.join(",")
            };
            let countries = match (
                &restriction.countries_allowed,
                &restriction.countries_forbidden,
            ) {
                (Some(allowed), _) if allowed.is_empty() => "allowed=[]".to_string(),
                (Some(allowed), _) => format!("allowed={}", allowed.join(",")),
                (_, Some(forbidden)) if forbidden.is_empty() => "forbidden=[]".to_string(),
                (_, Some(forbidden)) => format!("forbidden={}", forbidden.join(",")),
                _ => "countries=any".to_string(),
            };
            // The enum list and the raw allow/forbid vectors are kept beside the tokens above:
            // an empty allow-list and an absent one both read as "no countries" unless presence
            // is spelled out, and Spotify may set the catalogue enum without the string list.
            format!(
                "{{catalogue=[{catalogues}] enums={:?} strs={:?} type={:?} {countries} \
                 allowed={:?} forbidden={:?}}}",
                restriction.catalogues,
                restriction.catalogue_strs,
                restriction.restriction_type,
                restriction.countries_allowed,
                restriction.countries_forbidden
            )
        })
        .collect::<Vec<_>>()
        .join("; ")
}

fn track_json(track: &Track, canonical: Option<&str>) -> TrackJson {
    let (artist, artist_id) = artist_name_and_id(track.artists.first());
    let id = id_of(&track.id);
    let target = audio_target(&id, track.files.len(), track.alternatives.len(), canonical);
    if track.files.is_empty() {
        if let Some(canonical) = canonical {
            log::info!(
                "catalog: dead entry {id} redirected to canonical {canonical} (alternatives={})",
                track.alternatives.len()
            );
        } else if !target.playable {
            // Nothing names audio, so this really cannot start. Keep the restriction detail: it is
            // the only record of what Spotify excluded for this catalogue entry.
            log::warn!(
                "catalog: track {id} flagged unplayable, files={} alternatives={} duration={}ms restrictions: {}",
                track.files.len(),
                track.alternatives.len(),
                track.duration,
                describe_restrictions(&track.restrictions)
            );
        }
    }
    TrackJson {
        id,
        title: track.name.clone(),
        artist,
        artist_id,
        album_id: id_of(&track.album.id),
        art_res: 0,
        duration_ms: track.duration as i64,
        explicit: track.is_explicit,
        playable: target.playable,
        uri: target.uri,
        art_url: image_url(&track.album.covers),
    }
}

fn album_json(album: &Album, tracks: Vec<TrackJson>) -> AlbumJson {
    let (artist, artist_id) = artist_name_and_id(album.artists.first());
    AlbumJson {
        id: id_of(&album.id),
        title: album.name.clone(),
        artist,
        artist_id,
        year: album.date.year() as i32,
        art_res: 0,
        track_count: album.tracks().count() as i32,
        tracks,
        art_url: image_url(&album.covers),
    }
}

fn playlist_owner(playlist: &Playlist) -> (String, Option<String>) {
    match &playlist.id {
        SpotifyUri::Playlist { user, .. } => {
            let owner = user.clone().unwrap_or_default();
            let id = if owner.is_empty() {
                None
            } else {
                Some(owner.clone())
            };
            (
                if owner.is_empty() {
                    "Spotify".to_string()
                } else {
                    owner
                },
                id,
            )
        }
        _ => ("Spotify".to_string(), None),
    }
}

fn owner_display(owner: &str, current_user: &str) -> String {
    if owner.is_empty() || owner.eq_ignore_ascii_case("spotify") {
        "Spotify".to_string()
    } else if owner == current_user {
        "You".to_string()
    } else {
        owner.to_string()
    }
}

fn playlist_art(playlist: &Playlist) -> Option<String> {
    playlist
        .attributes
        .picture_sizes
        .iter()
        .find(|size| !size.url.is_empty())
        .map(|size| size.url.clone())
}

/// The playlist's own cover, or the album cover of its first track.
///
/// Spotify leaves a self-owned playlist's cover empty and draws it as a mosaic of its first
/// tracks everywhere else, so the single-image fallback is that first track. The rootlist rows
/// already resolve it this way; without the same rule the playlist's own page fell back to the
/// generic placeholder while its row showed art.
fn playlist_cover(art_url: Option<String>, tracks: &[TrackJson]) -> Option<String> {
    art_url.or_else(|| tracks.iter().find_map(|track| track.art_url.clone()))
}

fn playlist_json(playlist: &Playlist, tracks: Vec<TrackJson>, current_user: &str) -> PlaylistJson {
    let (owner, owner_id) = playlist_owner(playlist);
    let actions = playlist_edit(playlist.capabilities.can_edit_items, owner == current_user);
    PlaylistJson {
        id: id_of(&playlist.id),
        name: playlist.name().to_string(),
        owner: owner_display(&owner, current_user),
        owner_id,
        art_res: 0,
        tracks,
        art_url: playlist_art(playlist),
        track_count: playlist.length.max(0),
        editable: actions.can_add_items || actions.can_remove_items,
        actions,
        folder: None,
    }
}

fn artist_json(artist: &Artist, album_ids: Vec<String>) -> ArtistJson {
    ArtistJson {
        id: id_of(&artist.id),
        name: artist.name.clone(),
        art_res: 0,
        album_count: album_ids.len() as i32,
        album_ids,
        art_url: image_url(&artist.portraits).or_else(|| image_url(&artist.portrait_group)),
    }
}

fn episode_json_with(
    episode: &Episode,
    show_name: &str,
    show_id: &str,
    show_art_url: Option<String>,
) -> EpisodeJson {
    EpisodeJson {
        id: id_of(&episode.id),
        title: episode.name.clone(),
        show: if episode.show_name.is_empty() {
            show_name.to_string()
        } else {
            episode.show_name.clone()
        },
        show_id: show_id.to_string(),
        published: {
            let date = episode.publish_time.as_utc();
            format!(
                "{:04}-{:02}-{:02}",
                date.year(),
                u8::from(date.month()),
                date.day()
            )
        },
        art_res: 0,
        duration_ms: episode.duration as i64,
        video: !episode.videos.is_empty(),
        uri: uri_of(&id_of(&episode.id), "episode"),
        art_url: image_url(&episode.covers).or(show_art_url),
        description: episode.description.clone(),
        number: Some(episode.number).filter(|number| *number > 0),
        explicit: episode.is_explicit,
    }
}

fn show_json(show: &Show, episodes: Vec<EpisodeJson>) -> ShowJson {
    ShowJson {
        id: id_of(&show.id),
        name: show.name.clone(),
        publisher: if show.publisher.is_empty() {
            "Podcast".to_string()
        } else {
            show.publisher.clone()
        },
        art_res: 0,
        episode_count: show.episodes.len() as i32,
        episodes,
        art_url: image_url(&show.covers),
        description: show.description.clone(),
    }
}

async fn http_request(
    session: &Session,
    token: &str,
    method: Method,
    url: &str,
    content_type: Option<&str>,
    body: &[u8],
) -> Result<Bytes, String> {
    let mut builder = http::Request::builder()
        .method(method)
        .uri(url)
        .header(AUTHORIZATION, format!("Bearer {token}"));
    if let Some(content_type) = content_type {
        builder = builder.header(CONTENT_TYPE, content_type);
    }
    let request = builder
        .body(Bytes::copy_from_slice(body))
        .map_err(|e| e.to_string())?;
    session
        .http_client()
        .request_body(request)
        .await
        .map_err(|e| e.to_string())
}

async fn sp_request(
    session: &Session,
    token: &str,
    method: Method,
    endpoint: &str,
    content_type: Option<&str>,
    body: &[u8],
) -> Result<Bytes, String> {
    let (host, port) = session
        .spclient()
        .get_accesspoint()
        .await
        .map_err(|e| e.to_string())?;
    let url = if port == 443 {
        format!("https://{host}{endpoint}")
    } else {
        format!("https://{host}:{port}{endpoint}")
    };
    http_request(session, token, method, &url, content_type, body).await
}

async fn metadata_bytes_retry(
    session: &Session,
    token: &str,
    kind: ExtensionKind,
    uri: &SpotifyUri,
) -> Result<Bytes, String> {
    match metadata_bytes(session, token, kind, uri).await {
        Ok(bytes) => Ok(bytes),
        Err(first) => {
            // Spotify's extended-metadata endpoint occasionally answers the first request for a
            // podcast show with a 502. A second request for the same entity succeeds.
            log::warn!("metadata request failed, retrying: {first}");
            metadata_bytes(session, token, kind, uri).await
        }
    }
}

async fn metadata_bytes(
    session: &Session,
    token: &str,
    kind: ExtensionKind,
    uri: &SpotifyUri,
) -> Result<Bytes, String> {
    let request = BatchedEntityRequest {
        entity_request: vec![EntityRequest {
            entity_uri: uri.to_uri().map_err(|e| e.to_string())?,
            query: vec![ExtensionQuery {
                extension_kind: EnumOrUnknown::new(kind),
                ..Default::default()
            }],
            ..Default::default()
        }],
        ..Default::default()
    };
    let body = request.write_to_bytes().map_err(|e| e.to_string())?;
    let bytes = sp_request(
        session,
        token,
        Method::POST,
        "/extended-metadata/v0/extended-metadata",
        Some("application/x-protobuf"),
        &body,
    )
    .await?;
    let mut response =
        BatchedExtensionResponse::parse_from_bytes(&bytes).map_err(|e| e.to_string())?;
    let mut metadata = response
        .extended_metadata
        .pop()
        .ok_or_else(|| SpClientError::ExpectedEntry("extended_metadata").to_string())?;
    let mut data = metadata
        .extension_data
        .pop()
        .ok_or_else(|| SpClientError::ExpectedEntry("extension_data").to_string())?;
    data.extension_data
        .take()
        .map(|data| Bytes::from(data.value))
        .ok_or_else(|| SpClientError::ExpectedEntry("data").to_string())
}

/// One extended-metadata POST for several entities. The endpoint is batched even though every
/// caller used to send a single entity; the response repeats each entity's URI, so map it back
/// by URI instead of trusting response order.
async fn metadata_map_chunk(
    session: &Session,
    token: &str,
    kind: ExtensionKind,
    uris: &[SpotifyUri],
) -> Result<HashMap<String, Bytes>, String> {
    let mut entity_request = Vec::with_capacity(uris.len());
    for uri in uris {
        entity_request.push(EntityRequest {
            entity_uri: uri.to_uri().map_err(|e| e.to_string())?,
            query: vec![ExtensionQuery {
                extension_kind: EnumOrUnknown::new(kind),
                ..Default::default()
            }],
            ..Default::default()
        });
    }
    let request = BatchedEntityRequest {
        entity_request,
        ..Default::default()
    };
    let body = request.write_to_bytes().map_err(|e| e.to_string())?;
    let bytes = sp_request(
        session,
        token,
        Method::POST,
        "/extended-metadata/v0/extended-metadata",
        Some("application/x-protobuf"),
        &body,
    )
    .await?;
    let response =
        BatchedExtensionResponse::parse_from_bytes(&bytes).map_err(|e| e.to_string())?;
    let mut found = HashMap::new();
    for metadata in response.extended_metadata {
        for mut data in metadata.extension_data {
            if let Some(extension) = data.extension_data.take() {
                found.insert(data.entity_uri, Bytes::from(extension.value));
            }
        }
    }
    Ok(found)
}

/// Keep requests modest: a failed chunk only costs one individual retry per missing row, and a
/// successful chunk is still far cheaper than one POST per entity.
const METADATA_BATCH: usize = 50;

async fn metadata_map(
    session: &Session,
    token: &str,
    kind: ExtensionKind,
    uris: &[SpotifyUri],
) -> Result<HashMap<String, Bytes>, String> {
    if uris.is_empty() {
        return Ok(HashMap::new());
    }
    let mut found = HashMap::new();
    let mut last_error = None;
    for chunk in uris.chunks(METADATA_BATCH) {
        match metadata_map_chunk(session, token, kind, chunk).await {
            Ok(metadata) => found.extend(metadata),
            Err(error) => {
                log::warn!("extended metadata batch failed: {error}");
                last_error = Some(error);
            }
        }
    }
    if found.is_empty() {
        if let Some(error) = last_error {
            return Err(error);
        }
    }
    Ok(found)
}

async fn metadata_map_retry(
    session: &Session,
    token: &str,
    kind: ExtensionKind,
    uris: &[SpotifyUri],
) -> Result<HashMap<String, Bytes>, String> {
    match metadata_map(session, token, kind, uris).await {
        Ok(metadata) => Ok(metadata),
        Err(first) => {
            // Podcast endpoints occasionally answer the first request with a 502.
            log::warn!("metadata batch failed, retrying: {first}");
            metadata_map(session, token, kind, uris).await
        }
    }
}

/// Resolve as many entities as possible from batched metadata, then fetch only the rows the
/// batch did not return. Both paths are ordered like `uris` and drop entities that fail to parse.
async fn batched_entities<T, P, F, Fut>(
    session: &Session,
    token: &str,
    kind: ExtensionKind,
    retry: bool,
    uris: &[SpotifyUri],
    parse: P,
    fetch_one: F,
) -> Vec<T>
where
    P: Fn(&[u8], &SpotifyUri) -> Option<T>,
    F: Fn(Session, String, SpotifyUri) -> Fut,
    Fut: Future<Output = Option<T>>,
{
    let metadata = if retry {
        metadata_map_retry(session, token, kind, uris).await
    } else {
        metadata_map(session, token, kind, uris).await
    };
    let mut values: Vec<Option<T>> = match metadata {
        Ok(metadata) => uris
            .iter()
            .map(|uri| {
                let key = uri.to_uri().ok()?;
                metadata.get(&key).and_then(|bytes| parse(bytes, uri))
            })
            .collect(),
        Err(error) => {
            log::warn!("batched metadata request failed, falling back: {error}");
            (0..uris.len()).map(|_| None).collect()
        }
    };
    let missing: Vec<usize> = values
        .iter()
        .enumerate()
        .filter_map(|(index, value)| value.is_none().then_some(index))
        .collect();
    if !missing.is_empty() {
        let fetched = {
            let futures = missing.iter().map(|&index| {
                fetch_one(session.clone(), token.to_string(), uris[index].clone())
            });
            join_all(futures).await
        };
        for (index, value) in missing.into_iter().zip(fetched) {
            values[index] = value;
        }
    }
    values.into_iter().flatten().collect()
}

fn artist_from_bytes(bytes: &[u8], uri: &SpotifyUri) -> Option<Artist> {
    let message = librespot_protocol::metadata::Artist::parse_from_bytes(bytes).ok()?;
    Artist::parse(&message, uri).ok()
}

/// The count an artist row shows, kept in step with the artist page's album list.
fn artist_album_count(artist: &Artist) -> i32 {
    (artist.albums_current().count() + artist.singles_current().count()) as i32
}

fn artist_json_for_list(artist: &Artist) -> ArtistJson {
    let mut json = artist_json(artist, Vec::new());
    json.album_count = artist_album_count(artist);
    json
}

async fn artist_jsons(session: &Session, token: &str, uris: &[SpotifyUri]) -> Vec<ArtistJson> {
    batched_entities(
        session,
        token,
        ExtensionKind::ARTIST_V4,
        false,
        uris,
        |bytes, uri| artist_from_bytes(bytes, uri).map(|artist| artist_json_for_list(&artist)),
        |session, token, uri| async move {
            artist_get(&session, &token, &uri)
                .await
                .ok()
                .map(|artist| artist_json_for_list(&artist))
        },
    )
    .await
}

fn track_from_bytes(bytes: &[u8], uri: &SpotifyUri) -> Option<(Track, Option<String>)> {
    let message = librespot_protocol::metadata::Track::parse_from_bytes(bytes).ok()?;
    // A track whose `file` list is empty is a dead catalogue entry: Spotify keeps the metadata
    // for playlist items that point at a released-and-replaced gid. `canonical_uri` is the
    // playable replacement, and librespot 0.8 never reads it, so carry it to [track_json].
    let canonical = if message.file.is_empty() && !message.canonical_uri().is_empty() {
        Some(message.canonical_uri().to_string())
    } else {
        None
    };
    let track = Track::parse(&message, uri).ok()?;
    Some((track, canonical))
}

async fn track_get(
    session: &Session,
    token: &str,
    uri: &SpotifyUri,
) -> Result<(Track, Option<String>), String> {
    let bytes = metadata_bytes(session, token, ExtensionKind::TRACK_V4, uri).await?;
    track_from_bytes(&bytes, uri).ok_or_else(|| "track metadata parse failed".to_string())
}

fn album_from_bytes(bytes: &[u8], uri: &SpotifyUri) -> Option<Album> {
    let message = librespot_protocol::metadata::Album::parse_from_bytes(bytes).ok()?;
    Album::parse(&message, uri).ok()
}

async fn album_get(session: &Session, token: &str, uri: &SpotifyUri) -> Result<Album, String> {
    let bytes = metadata_bytes(session, token, ExtensionKind::ALBUM_V4, uri).await?;
    album_from_bytes(&bytes, uri).ok_or_else(|| "album metadata parse failed".to_string())
}

async fn artist_get(session: &Session, token: &str, uri: &SpotifyUri) -> Result<Artist, String> {
    let bytes = metadata_bytes(session, token, ExtensionKind::ARTIST_V4, uri).await?;
    artist_from_bytes(&bytes, uri).ok_or_else(|| "artist metadata parse failed".to_string())
}

fn show_from_bytes(bytes: &[u8], uri: &SpotifyUri) -> Option<Show> {
    let message = librespot_protocol::metadata::Show::parse_from_bytes(bytes).ok()?;
    Show::parse(&message, uri).ok()
}

async fn show_get(session: &Session, token: &str, uri: &SpotifyUri) -> Result<Show, String> {
    let bytes = metadata_bytes_retry(session, token, ExtensionKind::SHOW_V4, uri).await?;
    show_from_bytes(&bytes, uri).ok_or_else(|| "show metadata parse failed".to_string())
}

fn episode_from_bytes(bytes: &[u8], uri: &SpotifyUri) -> Option<Episode> {
    let message = librespot_protocol::metadata::Episode::parse_from_bytes(bytes).ok()?;
    Episode::parse(&message, uri).ok()
}

async fn episode_get(session: &Session, token: &str, uri: &SpotifyUri) -> Result<Episode, String> {
    let bytes = metadata_bytes_retry(session, token, ExtensionKind::EPISODE_V4, uri).await?;
    episode_from_bytes(&bytes, uri).ok_or_else(|| "episode metadata parse failed".to_string())
}

async fn show_jsons(session: &Session, token: &str, uris: &[SpotifyUri]) -> Vec<ShowJson> {
    batched_entities(
        session,
        token,
        ExtensionKind::SHOW_V4,
        true,
        uris,
        |bytes, uri| show_from_bytes(bytes, uri).map(|show| show_json(&show, Vec::new())),
        |session, token, uri| async move {
            show_get(&session, &token, &uri)
                .await
                .ok()
                .map(|show| show_json(&show, Vec::new()))
        },
    )
    .await
}

async fn episode_jsons(
    session: &Session,
    token: &str,
    uris: &[SpotifyUri],
    show_name: &str,
    show_id: &str,
    show_art_url: &Option<String>,
) -> Vec<EpisodeJson> {
    batched_entities(
        session,
        token,
        ExtensionKind::EPISODE_V4,
        true,
        uris,
        |bytes, uri| {
            episode_from_bytes(bytes, uri).map(|episode| {
                episode_json_with(&episode, show_name, show_id, show_art_url.clone())
            })
        },
        |session, token, uri| async move {
            episode_get(&session, &token, &uri)
                .await
                .ok()
                .map(|episode| {
                    episode_json_with(&episode, show_name, show_id, show_art_url.clone())
                })
        },
    )
    .await
}

async fn playlist_get(
    session: &Session,
    token: &str,
    uri: &SpotifyUri,
) -> Result<Playlist, String> {
    let id = uri.to_id().map_err(|e| e.to_string())?;
    let bytes = sp_request(
        session,
        token,
        Method::GET,
        &format!("/playlist/v2/playlist/{id}"),
        None,
        &[],
    )
    .await?;
    let content = SelectedListContent::parse_from_bytes(&bytes).map_err(|e| e.to_string())?;
    Playlist::parse(&content, uri).map_err(|e| e.to_string())
}

async fn context_get(session: &Session, token: &str, uri: &str) -> Result<Context, String> {
    let bytes = sp_request(
        session,
        token,
        Method::GET,
        &format!("/context-resolve/v1/{uri}"),
        None,
        &[],
    )
    .await?;
    let text = String::from_utf8(bytes.to_vec()).map_err(|e| e.to_string())?;
    protobuf_json_mapping::parse_from_str::<Context>(&text).map_err(|e| e.to_string())
}

fn context_episode_uris(context: &Context) -> Vec<SpotifyUri> {
    let mut seen = HashSet::new();
    let mut uris = Vec::new();
    for page in context.pages.iter() {
        for track in page.tracks.iter() {
            let Some(uri) = track.uri.as_deref() else {
                continue;
            };
            if !uri.starts_with("spotify:episode:") || !seen.insert(uri.to_string()) {
                continue;
            }
            if let Ok(uri) = SpotifyUri::from_uri(uri) {
                uris.push(uri);
            }
        }
    }
    uris
}

async fn fetch_tracks(
    session: &Session,
    token: &str,
    uris: &[SpotifyUri],
    limit: usize,
) -> Vec<TrackJson> {
    let uris: Vec<SpotifyUri> = uris.iter().take(limit).cloned().collect();
    batched_entities(
        session,
        token,
        ExtensionKind::TRACK_V4,
        false,
        &uris,
        |bytes, uri| {
            track_from_bytes(bytes, uri)
                .map(|(track, canonical)| track_json(&track, canonical.as_deref()))
        },
        |session, token, uri| async move {
            track_get(&session, &token, &uri)
                .await
                .ok()
                .map(|(track, canonical)| track_json(&track, canonical.as_deref()))
        },
    )
    .await
}

/// The inspired-by endpoint returns a media list of radio playlists, not tracks. Pick the first
/// playlist URI; the station's tracks come from that playlist.
fn radio_playlist_uri(json: &Value) -> Option<String> {
    json.get("mediaItems")
        .and_then(Value::as_array)?
        .iter()
        .filter_map(|item| item.get("uri").and_then(Value::as_str))
        .find(|uri| matches!(SpotifyUri::from_uri(uri), Ok(SpotifyUri::Playlist { .. })))
        .map(str::to_string)
}

/// Keep only real tracks, drop the seed itself, and preserve Spotify's order while removing
/// duplicates.
fn radio_track_uris<'a>(
    seed_uri: &str,
    tracks: impl IntoIterator<Item = &'a SpotifyUri>,
    limit: usize,
) -> Vec<SpotifyUri> {
    let mut seen = HashSet::new();
    let mut uris = Vec::new();
    for uri in tracks {
        if !matches!(uri, SpotifyUri::Track { .. }) {
            continue;
        }
        let Ok(text) = uri.to_uri() else {
            continue;
        };
        if text == seed_uri || !seen.insert(text) {
            continue;
        }
        uris.push(uri.clone());
        if uris.len() >= limit {
            break;
        }
    }
    uris
}

async fn fetch_albums(
    session: &Session,
    token: &str,
    uris: &[SpotifyUri],
    with_tracks: bool,
) -> Vec<AlbumJson> {
    let albums = batched_entities(
        session,
        token,
        ExtensionKind::ALBUM_V4,
        false,
        uris,
        album_from_bytes,
        |session, token, uri| async move { album_get(&session, &token, &uri).await.ok() },
    )
    .await;
    let mut result = Vec::new();
    for album in albums {
        let tracks = if with_tracks {
            let uris: Vec<SpotifyUri> = album.tracks().cloned().collect();
            fetch_tracks(session, token, &uris, 100).await
        } else {
            Vec::new()
        };
        result.push(album_json(&album, tracks));
    }
    result
}

fn encode(input: &str) -> String {
    let mut out = String::with_capacity(input.len() * 2);
    for byte in input.bytes() {
        match byte {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(byte as char)
            }
            _ => {
                out.push('%');
                out.push(char::from(b"0123456789ABCDEF"[(byte >> 4) as usize]));
                out.push(char::from(b"0123456789ABCDEF"[(byte & 0x0F) as usize]));
            }
        }
    }
    out
}

fn pf_str(node: &Value, pointer: &str) -> String {
    node.pointer(pointer)
        .and_then(Value::as_str)
        .unwrap_or_default()
        .to_string()
}

fn pf_image(node: Option<&Value>) -> Option<String> {
    let sources = node?.as_array()?;
    let mut best: Option<(i64, String)> = None;
    for source in sources {
        let Some(url) = source.get("url").and_then(Value::as_str) else {
            continue;
        };
        let width = source.get("width").and_then(Value::as_i64).unwrap_or(0);
        if width >= 200
            && best
                .as_ref()
                .is_none_or(|(best_width, _)| width < *best_width)
        {
            best = Some((width, url.to_string()));
        }
    }
    best.map(|(_, url)| url).or_else(|| {
        sources.iter().find_map(|source| {
            source
                .get("url")
                .and_then(Value::as_str)
                .map(str::to_string)
        })
    })
}

fn pf_artists(data: &Value) -> (String, String) {
    let artist = data.pointer("/artists/items/0");
    let name = artist
        .map(|a| pf_str(a, "/profile/name"))
        .unwrap_or_default();
    let id = artist.map(|a| pf_str(a, "/uri")).unwrap_or_default();
    (
        name,
        if id.is_empty() {
            String::new()
        } else {
            id.rsplit(':').next().unwrap_or_default().to_string()
        },
    )
}

fn pf_track(data: &Value) -> Option<TrackJson> {
    let uri = data.get("uri")?.as_str()?.to_string();
    let id = uri.rsplit(':').next().unwrap_or_default().to_string();
    let (artist, artist_id) = pf_artists(data);
    let album_uri = pf_str(data, "/albumOfTrack/uri");
    Some(TrackJson {
        id,
        title: pf_str(data, "/name"),
        artist: if artist.is_empty() {
            "Unknown artist".to_string()
        } else {
            artist
        },
        artist_id,
        album_id: album_uri.rsplit(':').next().unwrap_or_default().to_string(),
        art_res: 0,
        duration_ms: data
            .pointer("/duration/totalMilliseconds")
            .and_then(Value::as_i64)
            .unwrap_or(0),
        explicit: pf_str(data, "/contentRating/label") == "EXPLICIT",
        playable: true,
        uri,
        art_url: pf_image(data.pointer("/albumOfTrack/coverArt/sources")),
    })
}

fn pf_album(data: &Value) -> Option<AlbumJson> {
    let uri = data.get("uri")?.as_str()?;
    let (artist, artist_id) = pf_artists(data);
    Some(AlbumJson {
        id: uri.rsplit(':').next().unwrap_or_default().to_string(),
        title: pf_str(data, "/name"),
        artist: if artist.is_empty() {
            "Unknown artist".to_string()
        } else {
            artist
        },
        artist_id,
        year: pf_str(data, "/date/year").parse().unwrap_or(0),
        art_res: 0,
        tracks: Vec::new(),
        art_url: pf_image(data.pointer("/coverArt/sources")),
        track_count: data
            .pointer("/tracks/totalCount")
            .and_then(Value::as_i64)
            .unwrap_or(0) as i32,
    })
}

fn pf_artist(data: &Value) -> Option<ArtistJson> {
    let uri = data.get("uri")?.as_str()?;
    Some(ArtistJson {
        id: uri.rsplit(':').next().unwrap_or_default().to_string(),
        name: pf_str(data, "/profile/name"),
        art_res: 0,
        album_ids: Vec::new(),
        album_count: 0,
        art_url: pf_image(data.pointer("/visuals/avatarImage/sources")),
    })
}

fn pf_playlist(data: &Value, current_user: &str) -> Option<PlaylistJson> {
    let uri = data.get("uri")?.as_str()?;
    let owner = data.pointer("/ownerV2/data");
    let owner_name = owner.map(|o| pf_str(o, "/name")).unwrap_or_default();
    Some(PlaylistJson {
        id: uri.rsplit(':').next().unwrap_or_default().to_string(),
        name: pf_str(data, "/name"),
        owner: owner_display(&owner_name, current_user),
        owner_id: owner
            .and_then(|o| o.get("uri"))
            .and_then(Value::as_str)
            .map(|u| u.rsplit(':').next().unwrap_or_default().to_string()),
        art_res: 0,
        tracks: Vec::new(),
        art_url: pf_image(data.pointer("/images/items/0/sources")),
        track_count: data
            .pointer("/tracks/totalCount")
            .and_then(Value::as_i64)
            .unwrap_or(0) as i32,
        // The search payload carries no capabilities. Ownership is the one case that is always
        // editable, so report that and leave collaborative playlists to the rootlist, which does
        // decorate capabilities.
        editable: owner_name == current_user,
        actions: playlist_edit(false, owner_name == current_user),
        folder: None,
    })
}

fn pf_show(data: &Value) -> Option<ShowJson> {
    let uri = data.get("uri")?.as_str()?;
    Some(ShowJson {
        id: uri.rsplit(':').next().unwrap_or_default().to_string(),
        name: pf_str(data, "/name"),
        publisher: if pf_str(data, "/publisher/name").is_empty() {
            "Podcast".to_string()
        } else {
            pf_str(data, "/publisher/name")
        },
        art_res: 0,
        episodes: Vec::new(),
        art_url: pf_image(data.pointer("/coverArt/sources")),
        episode_count: data
            .pointer("/episodes/totalCount")
            .and_then(Value::as_i64)
            .unwrap_or(0) as i32,
        description: String::new(),
    })
}

fn section_items<'a>(root: &'a Value, name: &str) -> &'a [Value] {
    root.pointer(&format!("/data/searchV2/{name}/items"))
        .and_then(Value::as_array)
        .map(Vec::as_slice)
        .unwrap_or(&[])
}

/// Whether a search section was asked for. An empty scope list means no section, never "all".
fn wants_scope(scopes: &[String], scope: &str) -> bool {
    scopes.iter().any(|value| value.eq_ignore_ascii_case(scope))
}

async fn pathfinder_search(
    session: &Session,
    token: &str,
    query: &str,
    offset: i32,
    limit: i32,
) -> Result<Value, String> {
    let variables = json!({
        "searchTerm": query,
        "offset": offset,
        "limit": limit,
        "numberOfTopResults": 5,
        "includeAudiobooks": false,
    });
    let extensions = json!({
        "persistedQuery": {"version": 1, "sha256Hash": SEARCH_QUERY_HASH},
    });
    let url = format!(
        "{PATHFINDER_BASE}/pathfinder/v1/query?operationName=searchDesktop&variables={}&extensions={}",
        encode(&variables.to_string()),
        encode(&extensions.to_string())
    );
    let request = http::Request::builder()
        .method(Method::GET)
        .uri(url)
        .header(AUTHORIZATION, format!("Bearer {token}"))
        .header(ACCEPT, HeaderValue::from_static("application/json"))
        .header("app-platform", HeaderValue::from_static("WebPlayer"))
        .body(Bytes::new())
        .map_err(|e| format!("request: {e}"))?;
    let body = session
        .http_client()
        .request_body(request)
        .await
        .map_err(|e| format!("pathfinder: {e}"))?;
    let value: Value = serde_json::from_slice(&body).map_err(|e| format!("json: {e}"))?;
    if let Some(errors) = value.get("errors") {
        return Err(format!("pathfinder error: {errors}"));
    }
    if value.pointer("/data/searchV2").is_none() {
        return Err("pathfinder returned no searchV2".to_string());
    }
    Ok(value)
}

pub async fn search(
    session: &Session,
    token: &str,
    query: &str,
    offset: i32,
    limit: i32,
    scopes: &[String],
) -> Result<String, String> {
    let want = |scope: &str| wants_scope(scopes, scope);
    match pathfinder_search(session, token, query, offset.max(0), limit.clamp(1, 50)).await {
        Ok(value) => {
            let tracks = if want("Tracks") {
                section_items(&value, "tracksV2")
                    .iter()
                    .filter_map(|item| item.pointer("/item/data"))
                    .filter_map(pf_track)
                    .collect()
            } else {
                Vec::new()
            };
            let artists = if want("Artists") {
                section_items(&value, "artists")
                    .iter()
                    .filter_map(|item| item.get("data"))
                    .filter_map(pf_artist)
                    .collect()
            } else {
                Vec::new()
            };
            let albums = if want("Albums") {
                section_items(&value, "albumsV2")
                    .iter()
                    .filter_map(|item| item.get("data"))
                    .filter_map(pf_album)
                    .collect()
            } else {
                Vec::new()
            };
            let playlists = if want("Playlists") {
                section_items(&value, "playlists")
                    .iter()
                    .filter_map(|item| item.get("data"))
                    .filter_map(|data| pf_playlist(data, &session.username()))
                    .collect()
            } else {
                Vec::new()
            };
            let shows = if want("Shows") {
                section_items(&value, "podcasts")
                    .iter()
                    .filter_map(|item| item.get("data"))
                    .filter_map(pf_show)
                    .collect()
            } else {
                Vec::new()
            };
            let results = SearchJson {
                tracks,
                artists,
                albums,
                playlists,
                shows,
            };
            Ok(serde_json::to_string(&results).map_err(|e| e.to_string())?)
        }
        Err(error) => {
            log::warn!("Pathfinder search failed, using context fallback: {error}");
            let context_uri = format!("spotify:search:{}", query.replace(' ', "+"));
            let context = context_get(session, token, &context_uri)
                .await
                .map_err(|e| format!("search fallback: {e}"))?;
            let mut uris = Vec::new();
            let mut seen = HashSet::new();
            for page in context.pages.iter() {
                for track in page.tracks.iter() {
                    let uri = track.uri();
                    if uri.starts_with("spotify:track:") && seen.insert(uri.to_string()) {
                        uris.push(SpotifyUri::from_uri(uri).map_err(|e| e.to_string())?);
                    }
                }
            }
            let page: Vec<SpotifyUri> = uris
                .into_iter()
                .skip(offset.max(0) as usize)
                .take(limit.clamp(1, 50) as usize)
                .collect();
            let tracks = fetch_tracks(session, token, &page, page.len()).await;
            let results = SearchJson {
                tracks,
                artists: Vec::new(),
                albums: Vec::new(),
                playlists: Vec::new(),
                shows: Vec::new(),
            };
            Ok(serde_json::to_string(&results).map_err(|e| e.to_string())?)
        }
    }
}

#[derive(Debug, Clone)]
struct CollectionItem {
    uri: String,
    added_at: i64,
    is_removed: bool,
}

fn put_varint(out: &mut Vec<u8>, mut value: u64) {
    while value >= 0x80 {
        out.push((value as u8) | 0x80);
        value >>= 7;
    }
    out.push(value as u8);
}

fn put_string(out: &mut Vec<u8>, field: u32, value: &str) {
    put_varint(out, ((field << 3) | 2) as u64);
    put_varint(out, value.len() as u64);
    out.extend_from_slice(value.as_bytes());
}

fn read_varint(bytes: &[u8], index: &mut usize) -> Option<u64> {
    let mut value = 0u64;
    let mut shift = 0;
    while *index < bytes.len() {
        let byte = bytes[*index];
        *index += 1;
        value |= ((byte & 0x7f) as u64) << shift;
        if byte & 0x80 == 0 {
            return Some(value);
        }
        shift += 7;
    }
    None
}

/// Reads a length-delimited field's payload. `None` when the length runs past the end of the
/// buffer, which the callers treat as a truncated message.
fn read_bytes<'a>(bytes: &'a [u8], index: &mut usize) -> Option<&'a [u8]> {
    let len = read_varint(bytes, index)? as usize;
    let end = index.checked_add(len)?;
    let payload = bytes.get(*index..end)?;
    *index = end;
    Some(payload)
}

/// Advances past a field the parser does not read. Returns false on an unknown or truncated
/// field so the caller stops instead of misreading the rest of the message.
fn skip_field(bytes: &[u8], index: &mut usize, wire: u8) -> bool {
    match wire {
        0 => {
            let _ = read_varint(bytes, index);
            true
        }
        1 => {
            *index += 8;
            true
        }
        2 => read_bytes(bytes, index).is_some(),
        5 => {
            *index += 4;
            true
        }
        _ => false,
    }
}

fn parse_collection_item(bytes: &[u8]) -> CollectionItem {
    let mut item = CollectionItem {
        uri: String::new(),
        added_at: 0,
        is_removed: false,
    };
    let mut index = 0;
    while index < bytes.len() {
        let Some(key) = read_varint(bytes, &mut index) else {
            break;
        };
        let field = (key >> 3) as u32;
        let wire = (key & 7) as u8;
        match (field, wire) {
            (1, 2) => {
                let Some(uri) = read_bytes(bytes, &mut index) else {
                    break;
                };
                item.uri = String::from_utf8_lossy(uri).into_owned();
            }
            (2, 0) => {
                let Some(value) = read_varint(bytes, &mut index) else {
                    break;
                };
                item.added_at = value as i64;
            }
            (3, 0) => {
                let Some(value) = read_varint(bytes, &mut index) else {
                    break;
                };
                item.is_removed = value != 0;
            }
            _ => {
                if !skip_field(bytes, &mut index, wire) {
                    break;
                }
            }
        }
    }
    item
}

/// The official clients list a collection newest first, while the endpoint's own order is
/// unspecified. `sort_by` is stable, so equal timestamps keep the server's order.
fn sort_newest_first(items: &mut [CollectionItem]) {
    items.sort_by(|a, b| b.added_at.cmp(&a.added_at));
}

fn parse_collection_page(bytes: &[u8]) -> (Vec<CollectionItem>, String) {
    let mut items = Vec::new();
    let mut next_page_token = String::new();
    let mut index = 0;
    while index < bytes.len() {
        let Some(key) = read_varint(bytes, &mut index) else {
            break;
        };
        let field = (key >> 3) as u32;
        let wire = (key & 7) as u8;
        match (field, wire) {
            (1, 2) => {
                let Some(entry) = read_bytes(bytes, &mut index) else {
                    break;
                };
                items.push(parse_collection_item(entry));
            }
            (2, 2) => {
                let Some(token) = read_bytes(bytes, &mut index) else {
                    break;
                };
                next_page_token = String::from_utf8_lossy(token).into_owned();
            }
            _ => {
                if !skip_field(bytes, &mut index, wire) {
                    break;
                }
            }
        }
    }
    (items, next_page_token)
}

struct CachedCollection {
    fetched_at: Instant,
    items: Vec<CollectionItem>,
}

fn collection_cache() -> &'static Mutex<HashMap<(String, String), CachedCollection>> {
    static CACHE: OnceLock<Mutex<HashMap<(String, String), CachedCollection>>> = OnceLock::new();
    CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

fn cached_collection(username: &str, set: &str) -> Option<Vec<CollectionItem>> {
    let cache = collection_cache().lock().ok()?;
    let cached = cache.get(&(username.to_string(), set.to_string()))?;
    (cached.fetched_at.elapsed() < COLLECTION_CACHE_TTL).then(|| cached.items.clone())
}

fn store_collection(username: &str, set: &str, items: &[CollectionItem]) {
    if let Ok(mut cache) = collection_cache().lock() {
        cache.insert(
            (username.to_string(), set.to_string()),
            CachedCollection {
                fetched_at: Instant::now(),
                items: items.to_vec(),
            },
        );
    }
}

fn invalidate_collection(username: &str, set: &str) {
    if let Ok(mut cache) = collection_cache().lock() {
        cache.remove(&(username.to_string(), set.to_string()));
    }
}

/// Reads a whole collection set, drops removed entries and sorts it the way the official
/// clients do: most recently added first. The endpoint itself returns an unspecified order, so
/// sorting a single page is not enough; the full set has to be read.
async fn fetch_collection_items(
    session: &Session,
    token: &str,
    username: &str,
    set: &str,
) -> Result<Vec<CollectionItem>, String> {
    let mut items = Vec::new();
    let mut page_token = String::new();
    let mut seen = HashSet::new();
    for _ in 0..COLLECTION_PAGES {
        let mut body = Vec::new();
        put_string(&mut body, 1, username);
        put_string(&mut body, 2, set);
        put_string(&mut body, 3, &page_token);
        put_varint(&mut body, (4 << 3) as u64);
        put_varint(&mut body, COLLECTION_PAGE as u64);
        let bytes = sp_request(
            session,
            token,
            Method::POST,
            "/collection/v2/paging",
            Some("application/vnd.collection-v2.spotify.proto"),
            &body,
        )
        .await
        .map_err(|e| format!("collection {set}: {e}"))?;
        let (page_items, next) = parse_collection_page(&bytes);
        let got = page_items.len();
        items.extend(page_items.into_iter().filter(|item| !item.is_removed));
        if next.is_empty() || got == 0 || !seen.insert(next.clone()) {
            break;
        }
        page_token = next;
    }
    sort_newest_first(&mut items);
    Ok(items)
}

async fn collection_items(
    session: &Session,
    token: &str,
    set: &str,
) -> Result<Vec<CollectionItem>, String> {
    let username = session.username();
    if let Some(items) = cached_collection(&username, set) {
        return Ok(items);
    }
    let items = fetch_collection_items(session, token, &username, set).await?;
    store_collection(&username, set, &items);
    Ok(items)
}

/// Returns the requested slice plus the size of the whole category, so callers can tell whether
/// more rows exist without guessing from the delivered page.
async fn collection_page(
    session: &Session,
    token: &str,
    set: &str,
    prefix: &str,
    offset: usize,
    limit: usize,
) -> Result<(Vec<CollectionItem>, usize), String> {
    let items = collection_items(session, token, set).await?;
    let matching: Vec<CollectionItem> = items
        .into_iter()
        .filter(|item| item.uri.starts_with(prefix))
        .collect();
    let total = matching.len();
    let page = matching.into_iter().skip(offset).take(limit).collect();
    Ok((page, total))
}

/// Library payload: the requested rows plus the category total. `total` is omitted when the
/// endpoint does not cheaply know it, and the client then falls back to the delivered row count.
fn library_page<T: Serialize>(items: Vec<T>, total: Option<usize>) -> Result<String, String> {
    let mut body = serde_json::Map::new();
    body.insert("items".to_string(), json!(items));
    if let Some(total) = total {
        body.insert("total".to_string(), json!(total));
    }
    serde_json::to_string(&Value::Object(body)).map_err(|e| e.to_string())
}

fn collection_uris(items: &[CollectionItem], prefix: &str) -> Vec<SpotifyUri> {
    items
        .iter()
        .filter(|item| item.uri.starts_with(prefix))
        .filter_map(|item| SpotifyUri::from_uri(&item.uri).ok())
        .collect()
}

async fn rootlist_playlists(
    session: &Session,
    token: &str,
    offset: usize,
    limit: usize,
) -> Result<Vec<PlaylistJson>, String> {
    let mut seen = 0usize;
    let mut skipped = 0usize;
    let mut playlists = Vec::new();
    let mut folders: Vec<String> = Vec::new();
    let mut seen_uris = HashSet::new();
    for _ in 0..COLLECTION_PAGES {
        let user = session.username();
        let endpoint = format!(
            "/playlist/v2/user/{user}/rootlist?decorate=revision,attributes,length,owner,capabilities,status_code&from={seen}&length=500"
        );
        let bytes = sp_request(session, token, Method::GET, &endpoint, None, &[])
            .await
            .map_err(|e| format!("rootlist: {e}"))?;
        let content = SelectedListContent::parse_from_bytes(&bytes).map_err(|e| e.to_string())?;
        let items = &content.contents.items;
        let meta = &content.contents.meta_items;
        if items.is_empty() {
            break;
        }
        if meta.len() != items.len() {
            // The two slices are parallel. A mismatch means we cannot trust the names, but the
            // URIs are still usable; keep going rather than returning a silently short list.
            log::warn!(
                "rootlist page has {} items but {} meta items",
                items.len(),
                meta.len()
            );
        }
        for (index, item) in items.iter().enumerate() {
            let uri = item.uri();
            if let Some(folder) = uri.strip_prefix("spotify:start-group:") {
                folders.push(rootlist_folder_name(folder));
                continue;
            }
            if uri.starts_with("spotify:end-group:") {
                folders.pop();
                continue;
            }
            if !uri.starts_with("spotify:playlist:") {
                continue;
            }
            if !seen_uris.insert(uri.to_string()) {
                continue;
            }
            let metadata = meta.get(index);
            let attributes = metadata.and_then(|m| m.attributes.as_ref());
            let name = attributes.map(|a| a.name().to_string()).unwrap_or_default();
            if name.trim().is_empty() {
                // Unnamed entries are placeholders the service keeps for removed playlists;
                // skipping them before applying the offset keeps paging consistent.
                continue;
            }
            if skipped < offset {
                skipped += 1;
                continue;
            }
            let owner = metadata
                .map(|m| m.owner_username().to_string())
                .unwrap_or_default();
            let mut art_url = attributes
                .and_then(|a| a.picture_size.iter().find(|size| !size.url().is_empty()))
                .map(|size| size.url().to_string());
            if art_url.is_none() {
                // The rootlist can omit the cover for a playlist even though its full record
                // has one. Fetch that one playlist rather than leaving the row with the generic
                // album placeholder.
                if let Ok(playlist_uri) = SpotifyUri::from_uri(uri) {
                    match playlist_get(session, token, &playlist_uri).await {
                        Ok(playlist) => {
                            art_url = playlist_art(&playlist);
                            if art_url.is_none() {
                                // A playlist without a custom cover is shown as a mosaic of its
                                // first tracks. The rootlist has no tracks, so use the first
                                // track's album cover as the single-image fallback.
                                if let Some(track_uri) = playlist.tracks().next().cloned() {
                                    if let Ok((track, _)) =
                                        track_get(session, token, &track_uri).await
                                    {
                                        art_url = image_url(&track.album.covers);
                                    }
                                }
                            }
                        }
                        Err(error) => log::warn!(
                            "rootlist art fallback failed: name={name:?} uri={uri} error={error}"
                        ),
                    }
                }
            }
            let owner_id = if owner.is_empty() {
                None
            } else {
                Some(owner.clone())
            };
            let actions = playlist_edit(
                metadata
                    .and_then(|m| m.capabilities.as_ref())
                    .is_some_and(|capabilities| capabilities.can_edit_items()),
                owner == user,
            );
            playlists.push(PlaylistJson {
                id: uri.rsplit(':').next().unwrap_or_default().to_string(),
                name,
                owner: owner_display(&owner, &user),
                owner_id,
                art_res: 0,
                tracks: Vec::new(),
                art_url,
                track_count: metadata.map(|m| m.length()).unwrap_or(0),
                editable: actions.can_add_items || actions.can_remove_items,
                actions,
                folder: (!folders.is_empty()).then(|| folders.join(" / ")),
            });
            if playlists.len() >= limit {
                return Ok(playlists);
            }
        }
        let got = items.len();
        seen += got;
        if got == 0 || seen >= content.length().max(0) as usize {
            break;
        }
    }
    Ok(playlists)
}

/// Extracts the display name from a folder marker of the form
/// `spotify:start-group:<id>:<form-encoded name>`.
fn rootlist_folder_name(marker: &str) -> String {
    let rest = marker
        .split_once(':')
        .map(|(_, name)| name)
        .unwrap_or(marker);
    percent_decode(rest)
}

fn percent_decode(value: &str) -> String {
    fn hex(byte: u8) -> Option<u8> {
        match byte {
            b'0'..=b'9' => Some(byte - b'0'),
            b'a'..=b'f' => Some(byte - b'a' + 10),
            b'A'..=b'F' => Some(byte - b'A' + 10),
            _ => None,
        }
    }

    let bytes = value.as_bytes();
    let mut decoded = Vec::with_capacity(bytes.len());
    let mut index = 0;
    while index < bytes.len() {
        match bytes[index] {
            b'%' if index + 2 < bytes.len() => {
                match (hex(bytes[index + 1]), hex(bytes[index + 2])) {
                    (Some(high), Some(low)) => {
                        decoded.push(high * 16 + low);
                        index += 3;
                    }
                    _ => {
                        decoded.push(bytes[index]);
                        index += 1;
                    }
                }
            }
            b'+' => {
                decoded.push(b' ');
                index += 1;
            }
            byte => {
                decoded.push(byte);
                index += 1;
            }
        }
    }
    String::from_utf8_lossy(&decoded).into_owned()
}

fn collection_item_bytes(uri: &str, added_at: i32, removed: bool) -> Vec<u8> {
    let mut item = Vec::new();
    put_string(&mut item, 1, uri);
    if added_at > 0 {
        put_varint(&mut item, (2 << 3) as u64);
        put_varint(&mut item, added_at as u64);
    }
    if removed {
        put_varint(&mut item, (3 << 3) as u64);
        put_varint(&mut item, 1);
    }
    item
}

fn collection_body(username: &str, set: &str, uris: &[String], removed: bool) -> Vec<u8> {
    let mut body = Vec::new();
    put_string(&mut body, 1, username);
    put_string(&mut body, 2, set);
    let added_at = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_secs() as i32)
        .unwrap_or(0);
    for uri in uris {
        let item = collection_item_bytes(uri, if removed { 0 } else { added_at }, removed);
        put_varint(&mut body, ((3 << 3) | 2) as u64);
        put_varint(&mut body, item.len() as u64);
        body.extend_from_slice(&item);
    }
    body
}

fn parse_contains(bytes: &[u8]) -> Vec<bool> {
    let mut found = Vec::new();
    let mut index = 0;
    while index < bytes.len() {
        let Some(key) = read_varint(bytes, &mut index) else {
            break;
        };
        let field = (key >> 3) as u32;
        let wire = (key & 7) as u8;
        match (field, wire) {
            (1, 0) => {
                let Some(value) = read_varint(bytes, &mut index) else {
                    break;
                };
                found.push(value != 0);
            }
            // proto3 encodes `repeated bool` packed by default.
            (1, 2) => {
                let Some(len) = read_varint(bytes, &mut index) else {
                    break;
                };
                let end = index.saturating_add(len as usize).min(bytes.len());
                while index < end {
                    let Some(value) = read_varint(bytes, &mut index) else {
                        break;
                    };
                    found.push(value != 0);
                }
            }
            (_, 0) => {
                let _ = read_varint(bytes, &mut index);
            }
            (_, 1) => index += 8,
            (_, 2) => {
                let Some(len) = read_varint(bytes, &mut index) else {
                    break;
                };
                index += len as usize;
            }
            (_, 5) => index += 4,
            _ => break,
        }
    }
    found
}

/// Answers in the order of `uris`; used to seed the optimistic save state before a toggle.
pub async fn collection_contains(
    session: &Session,
    token: &str,
    set: &str,
    uris: &[String],
) -> Result<String, String> {
    let body = collection_body(&session.username(), set, uris, false);
    let bytes = sp_request(
        session,
        token,
        Method::POST,
        "/collection/v2/contains",
        Some("application/vnd.collection-v2.spotify.proto"),
        &body,
    )
    .await?;
    let found = parse_contains(&bytes);
    if found.len() != uris.len() {
        log::warn!(
            "collection contains returned {} results for {} uris ({} bytes)",
            found.len(),
            uris.len(),
            bytes.len()
        );
        return Err("collection contains returned the wrong number of results".to_string());
    }
    serde_json::to_string(&found).map_err(|e| e.to_string())
}

/// Adds or removes items from a collection set. `is_removed` marks a removal.
pub async fn collection_write(
    session: &Session,
    token: &str,
    set: &str,
    uris: &[String],
    removed: bool,
) -> Result<(), String> {
    let body = collection_body(&session.username(), set, uris, removed);
    sp_request(
        session,
        token,
        Method::POST,
        "/collection/v2/write",
        Some("application/vnd.collection-v2.spotify.proto"),
        &body,
    )
    .await?;
    invalidate_collection(&session.username(), set);
    Ok(())
}

async fn rootlist_content(session: &Session, token: &str) -> Result<SelectedListContent, String> {
    let user = session.username();
    let endpoint = format!(
        "/playlist/v2/user/{user}/rootlist?decorate=revision,attributes,length,owner,capabilities,status_code&from=0&length=500"
    );
    let bytes = sp_request(session, token, Method::GET, &endpoint, None, &[])
        .await
        .map_err(|e| format!("rootlist: {e}"))?;
    SelectedListContent::parse_from_bytes(&bytes).map_err(|e| e.to_string())
}

/// Whether the playlist already holds `uri`, the question the add-to-playlist picker asks before
/// it writes. One playlist metadata fetch, no track hydration: the item list carries the URIs.
pub async fn playlist_contains(session: &Session, token: &str, id: &str, uri: &str) -> Result<bool, String> {
    let playlist = playlist_get(session, token, &spotify_uri(id, "playlist")?).await?;
    let target = SpotifyUri::from_uri(&uri_of(uri, "track")).map_err(|e| format!("invalid URI: {e}"))?;
    let found = playlist.tracks().any(|item| *item == target);
    Ok(found)
}

pub async fn playlist_saved(session: &Session, token: &str, id: &str) -> Result<bool, String> {
    let uri = uri_of(id, "playlist");
    let content = rootlist_content(session, token).await?;
    Ok(content
        .contents
        .as_ref()
        .is_some_and(|items| items.items.iter().any(|item| item.uri() == uri)))
}

/// Adds or removes a playlist from the user's rootlist (the "Your Library" playlist list).
pub async fn playlist_save(
    session: &Session,
    token: &str,
    id: &str,
    save: bool,
) -> Result<(), String> {
    let uri = uri_of(id, "playlist");
    let content = rootlist_content(session, token).await?;
    let index = content
        .contents
        .as_ref()
        .and_then(|items| items.items.iter().position(|item| item.uri() == uri));
    if save == index.is_some() {
        return Ok(());
    }

    let mut changes = ListChanges::new();
    changes.base_revision = content.revision.clone();
    let mut delta = Delta::new();
    if save {
        let item = PlaylistItem {
            uri: Some(uri),
            ..Default::default()
        };
        let add = Add {
            items: vec![item],
            add_last: Some(true),
            ..Default::default()
        };
        delta.ops.push(Op {
            kind: Some(EnumOrUnknown::new(
                librespot_protocol::playlist4_external::op::Kind::ADD,
            )),
            add: MessageField::some(add),
            ..Default::default()
        });
    } else {
        let rem = Rem {
            from_index: Some(index.unwrap_or(0) as i32),
            length: Some(1),
            ..Default::default()
        };
        delta.ops.push(Op {
            kind: Some(EnumOrUnknown::new(
                librespot_protocol::playlist4_external::op::Kind::REM,
            )),
            rem: MessageField::some(rem),
            ..Default::default()
        });
    }
    changes.deltas.push(delta);
    let body = changes.write_to_bytes().map_err(|e| e.to_string())?;
    let user = session.username();
    sp_request(
        session,
        token,
        Method::POST,
        &format!("/playlist/v2/user/{user}/rootlist/changes"),
        Some("application/x-www-form-urlencoded"),
        &body,
    )
    .await?;
    Ok(())
}

/// Reads a playlist with the decorations the write path needs: the revision to base a delta on,
/// the current item list, and the capabilities that say whether this user may edit it.
async fn playlist_content(
    session: &Session,
    token: &str,
    id: &str,
) -> Result<SelectedListContent, String> {
    let id = id_of(&spotify_uri(id, "playlist")?);
    let endpoint = format!(
        "/playlist/v2/playlist/{id}?decorate=revision,length,attributes,owner,capabilities"
    );
    let bytes = sp_request(session, token, Method::GET, &endpoint, None, &[])
        .await
        .map_err(|e| format!("playlist: {e}"))?;
    SelectedListContent::parse_from_bytes(&bytes).map_err(|e| e.to_string())
}

/// The service answers a stale `base_revision` with 409. librespot flattens the status into the
/// error string, so the retry has to recognise it there.
fn is_revision_conflict(error: &str) -> bool {
    error.contains("409") || error.contains("Conflict")
}

fn now_micros() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_micros() as i64)
        .unwrap_or(0)
}

/// Builds the delta that appends [uris] to a playlist. Kept pure so the wire shape is testable
/// without a session.
fn playlist_add_changes(
    base_revision: &[u8],
    uris: &[String],
    added_by: &str,
    timestamp: i64,
) -> ListChanges {
    let mut changes = ListChanges::new();
    changes.base_revision = Some(base_revision.to_vec());
    let mut delta = Delta::new();
    let items = uris
        .iter()
        .map(|uri| PlaylistItem {
            uri: Some(uri.clone()),
            attributes: MessageField::some(ItemAttributes {
                added_by: Some(added_by.to_string()),
                timestamp: Some(timestamp),
                ..Default::default()
            }),
            ..Default::default()
        })
        .collect();
    delta.ops.push(Op {
        kind: Some(EnumOrUnknown::new(
            librespot_protocol::playlist4_external::op::Kind::ADD,
        )),
        add: MessageField::some(Add {
            items,
            add_last: Some(true),
            ..Default::default()
        }),
        ..Default::default()
    });
    changes.deltas.push(delta);
    changes
}

/// Builds the delta that removes [indices]. Removals are emitted highest index first so each
/// index still refers to the same item after the previous removal shifted the list.
fn playlist_remove_changes(base_revision: &[u8], indices: &[i32]) -> ListChanges {
    let mut changes = ListChanges::new();
    changes.base_revision = Some(base_revision.to_vec());
    let mut delta = Delta::new();
    let mut indices = indices.to_vec();
    indices.sort_unstable_by(|a, b| b.cmp(a));
    indices.dedup();
    for index in indices {
        delta.ops.push(Op {
            kind: Some(EnumOrUnknown::new(
                librespot_protocol::playlist4_external::op::Kind::REM,
            )),
            rem: MessageField::some(Rem {
                from_index: Some(index),
                length: Some(1),
                ..Default::default()
            }),
            ..Default::default()
        });
    }
    changes.deltas.push(delta);
    changes
}

/// Builds the delta that renames a playlist. The new name is a list-attribute update, so the
/// caller sends it with the current revision like any other playlist change.
fn playlist_rename_changes(base_revision: &[u8], name: &str) -> ListChanges {
    let mut changes = ListChanges::new();
    changes.base_revision = Some(base_revision.to_vec());
    let mut delta = Delta::new();
    delta.ops.push(Op {
        kind: Some(EnumOrUnknown::new(
            librespot_protocol::playlist4_external::op::Kind::UPDATE_LIST_ATTRIBUTES,
        )),
        update_list_attributes: MessageField::some(UpdateListAttributes {
            new_attributes: MessageField::some(ListAttributesPartialState {
                values: MessageField::some(ListAttributes {
                    name: Some(name.to_string()),
                    ..Default::default()
                }),
                ..Default::default()
            }),
            ..Default::default()
        }),
        ..Default::default()
    });
    changes.deltas.push(delta);
    changes
}

/// Indices of the last occurrence of each URI, in the order the URIs were given. Undo removes
/// the copy that was just added, not an older duplicate.
fn playlist_item_indices(items: &[PlaylistItem], uris: &[String]) -> Vec<i32> {
    uris.iter()
        .filter_map(|uri| {
            items
                .iter()
                .rposition(|item| item.uri() == uri)
                .map(|index| index as i32)
        })
        .collect()
}

/// A followed, non-collaborative playlist is read-only. Ask the capability question the item
/// writes need so the app can report a refusal, not a network failure.
fn ensure_editable(session: &Session, content: &SelectedListContent) -> Result<(), String> {
    let editable = content
        .capabilities
        .as_ref()
        .is_some_and(|capabilities| capabilities.can_edit_items())
        || content.owner_username() == session.username();
    if editable {
        Ok(())
    } else {
        Err("forbidden: this playlist is not yours to edit".to_string())
    }
}

/// Posts one playlist delta, re-reading the playlist first so the change is based on its current
/// revision. A stale `base_revision` makes the service answer 409; another client wrote in
/// between, so read once more and retry with the new revision instead of dropping the user's
/// action.
///
/// `build` turns the freshly read playlist into the change to send. It returns `None` when there
/// is nothing left to do (the Undo path found the items already gone) and `Err` to refuse the
/// edit before anything is written.
async fn playlist_change<F>(
    session: &Session,
    token: &str,
    playlist_id: &str,
    action: &str,
    mut build: F,
) -> Result<(), String>
where
    F: FnMut(&SelectedListContent) -> Result<Option<ListChanges>, String>,
{
    let mut last_error = String::new();
    for attempt in 0..2 {
        let content = playlist_content(session, token, playlist_id).await?;
        let Some(changes) = build(&content)? else {
            return Ok(());
        };
        let body = changes.write_to_bytes().map_err(|e| e.to_string())?;
        match sp_request(
            session,
            token,
            Method::POST,
            &format!("/playlist/v2/playlist/{playlist_id}/changes"),
            Some("application/x-www-form-urlencoded"),
            &body,
        )
        .await
        {
            Ok(_) => {
                invalidate_collection(&session.username(), playlist_id);
                return Ok(());
            }
            Err(error) if attempt == 0 && is_revision_conflict(&error) => {
                log::warn!("playlist {action} hit a revision conflict, retrying: {error}");
                last_error = error;
            }
            Err(error) => return Err(error),
        }
    }
    Err(last_error)
}

/// Renames a playlist the signed-in user owns. Re-reads the playlist for the current revision,
/// like the item writes, so a concurrent edit cannot make the change apply to the wrong state.
pub async fn playlist_rename(
    session: &Session,
    token: &str,
    id: &str,
    name: &str,
) -> Result<(), String> {
    if name.trim().is_empty() {
        return Err("a playlist needs a name".to_string());
    }
    let playlist_id = id_of(&spotify_uri(id, "playlist")?);
    let name = name.trim();
    playlist_change(session, token, &playlist_id, "rename", |content| {
        if content.owner_username() != session.username() {
            return Err("forbidden: only the owner can rename this playlist".to_string());
        }
        let changes =
            playlist_rename_changes(content.revision.as_deref().unwrap_or_default(), name);
        Ok(Some(changes))
    })
    .await
}

/// Appends [uris] to a playlist the user can edit. Returns the index the first item landed at,
/// which is what the caller needs to offer Undo.
pub async fn playlist_items_add(
    session: &Session,
    token: &str,
    id: &str,
    uris: &[String],
) -> Result<i32, String> {
    if uris.is_empty() {
        return Ok(0);
    }
    let playlist_id = id_of(&spotify_uri(id, "playlist")?);
    let mut index = 0;
    playlist_change(session, token, &playlist_id, "add", |content| {
        ensure_editable(session, content)?;
        index = content
            .contents
            .as_ref()
            .map(|contents| contents.items.len())
            .unwrap_or(0) as i32;
        let changes = playlist_add_changes(
            content.revision.as_deref().unwrap_or_default(),
            uris,
            &session.username(),
            now_micros(),
        );
        Ok(Some(changes))
    })
    .await?;
    Ok(index)
}

/// Removes the last occurrence of each URI from a playlist. This is the Undo path for
/// [playlist_items_add]; it re-reads the playlist so a concurrent edit cannot make it remove the
/// wrong item.
pub async fn playlist_items_remove(
    session: &Session,
    token: &str,
    id: &str,
    uris: &[String],
) -> Result<(), String> {
    if uris.is_empty() {
        return Ok(());
    }
    let playlist_id = id_of(&spotify_uri(id, "playlist")?);
    playlist_change(session, token, &playlist_id, "remove", |content| {
        ensure_editable(session, content)?;
        let items = content
            .contents
            .as_ref()
            .map(|contents| contents.items.as_slice())
            .unwrap_or_default();
        let indices = playlist_item_indices(items, uris);
        if indices.is_empty() {
            // Already gone: another client removed it, or Undo ran twice. Nothing to do.
            return Ok(None);
        }
        let changes =
            playlist_remove_changes(content.revision.as_deref().unwrap_or_default(), &indices);
        Ok(Some(changes))
    })
    .await
}

pub async fn library(
    session: &Session,
    token: &str,
    filter: &str,
    offset: usize,
    limit: usize,
) -> Result<String, String> {
    let limit = limit.clamp(1, MAX_PAGE);
    match filter {
        "LikedSongs" => {
            let (items, total) = collection_page(
                session,
                token,
                "collection",
                "spotify:track:",
                offset,
                limit,
            )
            .await?;
            let uris = collection_uris(&items, "spotify:track:");
            let tracks = fetch_tracks(session, token, &uris, uris.len()).await;
            library_page(tracks, Some(total))
        }
        "Playlists" => {
            let playlists = rootlist_playlists(session, token, offset, limit).await?;
            // The rootlist paging API does not expose how many playlists lie behind the current
            // window, so leave the total unknown and let the client infer from the page size.
            library_page(playlists, None)
        }
        "Albums" => {
            let (items, total) = collection_page(
                session,
                token,
                "collection",
                "spotify:album:",
                offset,
                limit,
            )
            .await?;
            let uris = collection_uris(&items, "spotify:album:");
            let albums = fetch_albums(session, token, &uris, false).await;
            library_page(albums, Some(total))
        }
        "Artists" => {
            let (mut items, mut total) =
                collection_page(session, token, "artist", "spotify:artist:", offset, limit).await?;
            // Only fall back for the first page. An empty page past the end is not a reason to
            // switch to the shared collection set.
            if items.is_empty() && offset == 0 {
                let fallback = collection_page(
                    session,
                    token,
                    "collection",
                    "spotify:artist:",
                    offset,
                    limit,
                )
                .await?;
                items = fallback.0;
                total = fallback.1;
            }
            let uris = collection_uris(&items, "spotify:artist:");
            let artists = artist_jsons(session, token, &uris).await;
            library_page(artists, Some(total))
        }
        "Shows" => {
            let (items, total) =
                collection_page(session, token, "show", "spotify:show:", offset, limit).await?;
            let uris = collection_uris(&items, "spotify:show:");
            let shows = show_jsons(session, token, &uris).await;
            library_page(shows, Some(total))
        }
        other => Err(format!("unknown library filter: {other}")),
    }
}

pub async fn collection(
    session: &Session,
    token: &str,
    kind: &str,
    id: &str,
    offset: usize,
    limit: usize,
) -> Result<String, String> {
    let limit = limit.clamp(1, MAX_PAGE);
    match kind {
        "Album" => {
            let album = album_get(session, token, &spotify_uri(id, "album")?)
                .await
                .map_err(|e| e.to_string())?;
            let all_uris: Vec<SpotifyUri> = album.tracks().cloned().collect();
            let total = all_uris.len();
            let uris: Vec<SpotifyUri> = all_uris.into_iter().skip(offset).take(limit).collect();
            let tracks = fetch_tracks(session, token, &uris, uris.len()).await;
            let album_json = album_json(&album, tracks);
            let subtitle = format!(
                "{} · {} · {} tracks",
                album_json.artist, album_json.year, album_json.track_count
            );
            let collection = CollectionJson {
                kind: "Album".to_string(),
                id: album_json.id.clone(),
                title: album_json.title.clone(),
                subtitle,
                credit: album_json.artist.clone(),
                credit_kind: "Artist".to_string(),
                year: Some(album_json.year),
                art_res: 0,
                items: album_json
                    .tracks
                    .iter()
                    .map(|track| serde_json::to_value(track).unwrap_or(Value::Null))
                    .collect(),
                artist_id: Some(album_json.artist_id.clone()).filter(|value| !value.is_empty()),
                art_url: album_json.art_url.clone(),
                total_items: total as i32,
                has_more: offset + album_json.tracks.len() < total,
                actions: None,
                description: None,
            };
            Ok(serde_json::to_string(&collection).map_err(|e| e.to_string())?)
        }
        "Playlist" => {
            let playlist = playlist_get(session, token, &spotify_uri(id, "playlist")?)
                .await
                .map_err(|e| e.to_string())?;
            let all_uris: Vec<SpotifyUri> = playlist.tracks().cloned().collect();
            let total = (playlist.length.max(0) as usize).max(all_uris.len());
            let uris: Vec<SpotifyUri> = all_uris.into_iter().skip(offset).take(limit).collect();
            let tracks = fetch_tracks(session, token, &uris, uris.len()).await;
            let playlist_json = playlist_json(&playlist, tracks, &session.username());
            let art_url = playlist_cover(playlist_json.art_url.clone(), &playlist_json.tracks);
            let subtitle = format!(
                "{} · {} tracks",
                playlist_json.owner, playlist_json.track_count
            );
            let collection = CollectionJson {
                kind: "Playlist".to_string(),
                id: playlist_json.id.clone(),
                title: playlist_json.name.clone(),
                subtitle,
                credit: playlist_json.owner.clone(),
                credit_kind: "Owner".to_string(),
                year: None,
                art_res: 0,
                items: playlist_json
                    .tracks
                    .iter()
                    .map(|track| serde_json::to_value(track).unwrap_or(Value::Null))
                    .collect(),
                // A playlist owner is not an artist; the owner belongs in the subtitle, not
                // behind an Artist tile that cannot resolve.
                artist_id: None,
                art_url,
                total_items: total as i32,
                has_more: offset + playlist_json.tracks.len() < total,
                actions: Some(playlist_json.actions),
                description: None,
            };
            Ok(serde_json::to_string(&collection).map_err(|e| e.to_string())?)
        }
        "Show" => {
            let show_uri = spotify_uri(id, "show")?;
            let show = show_get(session, token, &show_uri).await;
            let (title, publisher, art_url, description, all_uris) = match show {
                Ok(show) => {
                    let mut uris: Vec<SpotifyUri> = show.episodes.iter().cloned().collect();
                    if uris.is_empty() {
                        // Some shows return no episode list in their metadata. The context
                        // resolver still knows the full episode order.
                        uris = context_get(session, token, &uri_of(id, "show"))
                            .await
                            .map(|context| context_episode_uris(&context))
                            .unwrap_or_default();
                    }
                    (
                        show.name.clone(),
                        if show.publisher.is_empty() {
                            "Podcast".to_string()
                        } else {
                            show.publisher.clone()
                        },
                        image_url(&show.covers),
                        show.description.clone(),
                        uris,
                    )
                }
                Err(error) => {
                    log::warn!("show metadata failed, using context: {error}");
                    let context = context_get(session, token, &uri_of(id, "show")).await?;
                    let uris = context_episode_uris(&context);
                    let title = context
                        .metadata
                        .get("title")
                        .cloned()
                        .filter(|value| !value.is_empty())
                        .unwrap_or_else(|| "Show".to_string());
                    let publisher = context
                        .metadata
                        .get("publisher")
                        .cloned()
                        .filter(|value| !value.is_empty())
                        .unwrap_or_else(|| "Podcast".to_string());
                    let art_url = context
                        .metadata
                        .get("image_url")
                        .cloned()
                        .filter(|value| !value.is_empty());
                    (title, publisher, art_url, String::new(), uris)
                }
            };
            let total = all_uris.len();
            let uris: Vec<SpotifyUri> = all_uris.into_iter().skip(offset).take(limit).collect();
            let episodes = episode_jsons(session, token, &uris, &title, id, &art_url).await;
            let subtitle = format!("{publisher} · {total} episodes");
            let collection = CollectionJson {
                kind: "Show".to_string(),
                id: id.to_string(),
                title,
                subtitle,
                credit: publisher.clone(),
                credit_kind: "Publisher".to_string(),
                year: None,
                art_res: 0,
                items: episodes
                    .iter()
                    .map(|episode| serde_json::to_value(episode).unwrap_or(Value::Null))
                    .collect(),
                artist_id: None,
                art_url,
                total_items: total as i32,
                has_more: offset + episodes.len() < total,
                actions: None,
                description: Some(description),
            };
            Ok(serde_json::to_string(&collection).map_err(|e| e.to_string())?)
        }
        other => Err(format!("unknown collection type: {other}")),
    }
}

/// Reads a track-seeded station through librespot's first-party radio endpoint, then resolves
/// each returned track to the metadata rows the UI already consumes.
pub async fn radio(
    session: &Session,
    token: &str,
    id: &str,
    limit: usize,
) -> Result<String, String> {
    station(session, token, spotify_uri(id, "track")?, limit).await
}

/// Reads an artist-seeded station. The first-party seed endpoint takes a Spotify URI of any type
/// (librespot's wrapper is only named after tracks), so an artist URI yields the same playlist
/// envelope a track seed does. The seed artist itself is dropped from the resolved station.
pub async fn artist_radio(
    session: &Session,
    token: &str,
    id: &str,
    limit: usize,
) -> Result<String, String> {
    station(session, token, spotify_uri(id, "artist")?, limit).await
}

/// Resolves a seed URI to the station's playlist tracks, shared by song and artist radio.
async fn station(
    session: &Session,
    token: &str,
    seed: SpotifyUri,
    limit: usize,
) -> Result<String, String> {
    let seed_uri = seed.to_uri().map_err(|e| e.to_string())?;
    let response = session
        .spclient()
        .get_radio_for_track(&seed)
        .await
        .map_err(|e| format!("RADIO_FAILED: {e}"))?;
    let json: Value = serde_json::from_slice(&response).map_err(|e| e.to_string())?;
    let Some(playlist_uri) = radio_playlist_uri(&json) else {
        log::warn!("radio for {seed_uri} returned no playlist");
        return station_json(None, Vec::new());
    };
    let playlist_id = playlist_id_of(&playlist_uri);
    let playlist = playlist_get(
        session,
        token,
        &SpotifyUri::from_uri(&playlist_uri).map_err(|e| e.to_string())?,
    )
    .await?;
    let uris = radio_track_uris(&seed_uri, playlist.tracks(), limit.clamp(1, MAX_PAGE));
    log::info!(
        "radio for {seed_uri} resolved playlist {playlist_uri} to {} tracks",
        uris.len()
    );
    if uris.is_empty() {
        return station_json(playlist_id, Vec::new());
    }
    let tracks = fetch_tracks(session, token, &uris, uris.len()).await;
    station_json(playlist_id, tracks)
}

fn station_json(playlist_id: Option<String>, tracks: Vec<TrackJson>) -> Result<String, String> {
    serde_json::to_string(&StationJson {
        playlist_id,
        tracks,
    })
    .map_err(|e| e.to_string())
}

/// The base62 id of a playlist URI, which is what the rootlist write expects.
fn playlist_id_of(uri: &str) -> Option<String> {
    match SpotifyUri::from_uri(uri).ok()? {
        SpotifyUri::Playlist { id, .. } => id.to_base62().ok(),
        _ => None,
    }
}

pub async fn artist(session: &Session, token: &str, id: &str) -> Result<String, String> {
    let artist = artist_get(session, token, &spotify_uri(id, "artist")?)
        .await
        .map_err(|e| e.to_string())?;
    let album_ids: Vec<String> = artist
        .albums_current()
        .chain(artist.singles_current())
        .map(|uri| uri_of(&id_of(uri), "album"))
        .collect();
    Ok(serde_json::to_string(&artist_json(&artist, album_ids)).map_err(|e| e.to_string())?)
}

pub async fn albums_by(
    session: &Session,
    token: &str,
    id: &str,
    offset: usize,
    limit: usize,
) -> Result<String, String> {
    let artist = artist_get(session, token, &spotify_uri(id, "artist")?)
        .await
        .map_err(|e| e.to_string())?;
    let uris: Vec<SpotifyUri> = artist
        .albums_current()
        .chain(artist.singles_current())
        .skip(offset)
        .take(limit.clamp(1, MAX_PAGE))
        .cloned()
        .collect();
    let mut albums = fetch_albums(session, token, &uris, false).await;
    albums.sort_by(|a, b| b.year.cmp(&a.year).then_with(|| a.title.cmp(&b.title)));
    Ok(serde_json::to_string(&albums).map_err(|e| e.to_string())?)
}

pub async fn top_tracks(
    session: &Session,
    token: &str,
    id: &str,
    offset: usize,
    limit: usize,
) -> Result<String, String> {
    let artist = artist_get(session, token, &spotify_uri(id, "artist")?)
        .await
        .map_err(|e| e.to_string())?;
    let country = session.country();
    let uris: Vec<SpotifyUri> = artist
        .top_tracks
        .for_country(&country)
        .iter()
        .skip(offset)
        .take(limit.clamp(1, MAX_PAGE))
        .cloned()
        .collect();
    let tracks = fetch_tracks(session, token, &uris, uris.len()).await;
    Ok(serde_json::to_string(&tracks).map_err(|e| e.to_string())?)
}

#[cfg(test)]
mod tests {
    use super::{
        audio_target, collection_item_bytes, describe_restrictions, library_page, owner_display,
        parse_collection_page, percent_decode, playlist_add_changes, playlist_cover,
        playlist_id_of, playlist_item_indices, playlist_remove_changes, put_string, put_varint,
        radio_playlist_uri, radio_track_uris, rootlist_folder_name, sort_newest_first, wants_scope,
        AudioTarget, CollectionItem, TrackJson,
    };
    use librespot_core::SpotifyUri;
    use librespot_metadata::restriction::{
        Restriction, RestrictionCatalogues, RestrictionType, Restrictions,
    };
    use librespot_protocol::playlist4_external::Item as PlaylistItem;
    use protobuf::Message;
    use serde_json::json;

    fn restriction(
        catalogue_strs: &[&str],
        countries_allowed: Option<&[&str]>,
        countries_forbidden: Option<&[&str]>,
    ) -> Restriction {
        Restriction {
            catalogues: RestrictionCatalogues(Vec::new()),
            restriction_type: RestrictionType::STREAMING,
            catalogue_strs: catalogue_strs
                .iter()
                .map(|value| value.to_string())
                .collect(),
            countries_allowed: countries_allowed
                .map(|list| list.iter().map(|value| value.to_string()).collect()),
            countries_forbidden: countries_forbidden
                .map(|list| list.iter().map(|value| value.to_string()).collect()),
        }
    }

    /// The shape Spotify sent for "Temperature x Memories": an empty `countries_allowed` reads like
    /// "no country excluded", so the log has to spell the difference out.
    #[test]
    fn an_empty_allow_list_reads_as_empty_not_absent() {
        let restrictions = Restrictions(vec![restriction(&[], Some(&[]), None)]);
        let described = describe_restrictions(&restrictions);
        assert!(described.contains("catalogue=[none]"), "{described}");
        assert!(described.contains("allowed=[]"), "{described}");
        assert!(!described.contains("countries=any"), "{described}");
    }

    #[test]
    fn a_named_restriction_reads_as_its_countries_and_catalogues() {
        let restricted = Restrictions(vec![restriction(&["premium"], None, Some(&["US", "CA"]))]);
        let described = describe_restrictions(&restricted);
        assert!(described.contains("catalogue=[premium]"), "{described}");
        assert!(described.contains("forbidden=US,CA"), "{described}");

        let unrestricted = Restrictions(vec![restriction(&[], None, None)]);
        assert!(describe_restrictions(&unrestricted).contains("countries=any"));
    }

    /// A live record plays itself, whatever its restriction list says: Spotify's restrictions are
    /// evaluated against the account's catalogue, and a `premium` restriction is not a reason to
    /// refuse a row that carries audio.
    #[test]
    fn a_record_with_audio_plays_itself() {
        let target = audio_target("abc", 3, 0, None);
        assert_eq!(
            target,
            AudioTarget {
                playable: true,
                uri: "spotify:track:abc".to_string()
            }
        );
    }

    /// The shape behind the silent playlist rows: Spotify retired the gid, dropped the audio and
    /// left an empty-allow-list `STREAMING` restriction, but named the live release in
    /// `canonical_uri`. Refusing it made the song unreachable although it exists.
    #[test]
    fn a_dead_record_plays_its_canonical_replacement() {
        let target = audio_target("old", 0, 1, Some("spotify:track:new"));
        assert_eq!(
            target,
            AudioTarget {
                playable: true,
                uri: "spotify:track:new".to_string()
            }
        );
    }

    /// librespot resolves `alternatives` itself, so a dead record that has one may start even
    /// without a canonical URI.
    #[test]
    fn a_dead_record_with_an_alternative_stays_playable() {
        let target = audio_target("old", 0, 2, None);
        assert_eq!(
            target,
            AudioTarget {
                playable: true,
                uri: "spotify:track:old".to_string()
            }
        );
    }

    #[test]
    fn a_dead_record_with_nothing_to_play_stays_refused() {
        let target = audio_target("dead", 0, 0, None);
        assert!(!target.playable);
        assert_eq!(target.uri, "spotify:track:dead");
    }

    #[test]
    fn wants_scope_never_treats_an_empty_list_as_everything() {
        assert!(!wants_scope(&[], "Tracks"));
        assert!(wants_scope(&["Tracks".to_string()], "tracks"));
        assert!(!wants_scope(&["Artists".to_string()], "Tracks"));
    }

    #[test]
    fn radio_playlist_uri_skips_non_playlists() {
        let response = json!({
            "mediaItems": [
                {"uri": "spotify:track:4uLU6hMCjMI75M1A2tKUQC"},
                {"uri": "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"}
            ]
        });

        assert_eq!(
            radio_playlist_uri(&response).as_deref(),
            Some("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M")
        );
    }

    #[test]
    fn playlist_id_of_extracts_the_base62_id() {
        assert_eq!(
            playlist_id_of("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M").as_deref(),
            Some("37i9dQZF1DXcBWIGoYBM5M")
        );
        assert_eq!(playlist_id_of("spotify:track:4uLU6hMCjMI75M1A2tKUQC"), None);
    }

    #[test]
    fn radio_uris_drop_seed_non_tracks_and_duplicates() {
        let tracks: Vec<SpotifyUri> = [
            "spotify:track:4uLU6hMCjMI75M1A2tKUQC",
            "spotify:track:0VjIjW4GlUZAMYd2vXMi3b",
            "spotify:track:0VjIjW4GlUZAMYd2vXMi3b",
            "spotify:episode:4rOoJ6Egrf8K2IrywzwOMk",
            "spotify:track:1ZbT7TBIuOCjXePHVaqCWx",
        ]
        .into_iter()
        .filter_map(|uri| SpotifyUri::from_uri(uri).ok())
        .collect();

        let uris: Vec<String> =
            radio_track_uris("spotify:track:4uLU6hMCjMI75M1A2tKUQC", &tracks, 50)
                .iter()
                .filter_map(|uri| uri.to_uri().ok())
                .collect();
        assert_eq!(
            uris,
            vec![
                "spotify:track:0VjIjW4GlUZAMYd2vXMi3b",
                "spotify:track:1ZbT7TBIuOCjXePHVaqCWx"
            ]
        );
    }

    #[test]
    fn library_page_reports_the_category_total() {
        let body = library_page(vec![json!({"id": "show1"})], Some(12)).unwrap();
        let value: serde_json::Value = serde_json::from_str(&body).unwrap();
        assert_eq!(value["items"][0]["id"], json!("show1"));
        assert_eq!(value["total"], json!(12));
    }

    #[test]
    fn library_page_omits_an_unknown_total() {
        let body = library_page(vec![json!({"id": "playlist1"})], None).unwrap();
        let value: serde_json::Value = serde_json::from_str(&body).unwrap();
        assert_eq!(value["items"][0]["id"], json!("playlist1"));
        assert!(value.get("total").is_none());
    }

    #[test]
    fn collection_items_are_newest_first() {
        let mut items = vec![
            CollectionItem {
                uri: "spotify:track:old".into(),
                added_at: 100,
                is_removed: false,
            },
            CollectionItem {
                uri: "spotify:track:new".into(),
                added_at: 300,
                is_removed: false,
            },
            CollectionItem {
                uri: "spotify:track:middle".into(),
                added_at: 200,
                is_removed: false,
            },
        ];
        sort_newest_first(&mut items);
        assert_eq!(
            items
                .iter()
                .map(|item| item.uri.as_str())
                .collect::<Vec<_>>(),
            vec![
                "spotify:track:new",
                "spotify:track:middle",
                "spotify:track:old"
            ]
        );
    }

    /// The wire helpers have to walk past fields this client does not decode without losing the
    /// entry or the page token that follow them.
    #[test]
    fn a_collection_page_skips_unknown_fields() {
        let entry = collection_item_bytes("spotify:track:one", 1_700_000_000, false);
        let mut page = Vec::new();
        put_varint(&mut page, (9 << 3) as u64);
        put_varint(&mut page, 7);
        put_varint(&mut page, ((1 << 3) | 2) as u64);
        put_varint(&mut page, entry.len() as u64);
        page.extend_from_slice(&entry);
        put_string(&mut page, 8, "ignored");
        put_string(&mut page, 2, "next");

        let (items, next) = parse_collection_page(&page);
        assert_eq!(next, "next");
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].uri, "spotify:track:one");
        assert_eq!(items[0].added_at, 1_700_000_000);
        assert!(!items[0].is_removed);
    }

    /// A length that runs past the buffer is a truncated message: keep what was decoded, stop.
    #[test]
    fn a_truncated_collection_page_stops_at_the_bad_length() {
        let mut page = Vec::new();
        put_varint(&mut page, ((2 << 3) | 2) as u64);
        put_varint(&mut page, 10);
        page.extend_from_slice(b"next");

        let (items, next) = parse_collection_page(&page);
        assert!(items.is_empty());
        assert_eq!(next, "");
    }

    #[test]
    fn rootlist_folder_names_are_form_decoded() {
        assert_eq!(rootlist_folder_name("id:My%20Folder"), "My Folder");
        assert_eq!(percent_decode("a+b%2Fc"), "a b/c");
        assert_eq!(percent_decode("100%"), "100%");
    }

    #[test]
    fn owner_display_marks_the_signed_in_user() {
        assert_eq!(owner_display("alice", "alice"), "You");
        assert_eq!(owner_display("bob", "alice"), "bob");
        assert_eq!(owner_display("", "alice"), "Spotify");
        assert_eq!(owner_display("spotify", "alice"), "Spotify");
    }

    #[test]
    fn a_playlist_without_a_cover_falls_back_to_its_first_track() {
        let track = |art_url: Option<&str>| TrackJson {
            id: "t1".into(),
            title: "Track".into(),
            artist: "Artist".into(),
            artist_id: "a1".into(),
            album_id: "al1".into(),
            art_res: 0,
            duration_ms: 0,
            explicit: false,
            playable: true,
            uri: "spotify:track:t1".into(),
            art_url: art_url.map(str::to_string),
        };

        // The playlist's own cover wins when it has one.
        assert_eq!(
            playlist_cover(Some("own".into()), &[track(Some("album"))]),
            Some("own".into())
        );
        // A self-owned playlist has none, so its first track's album cover stands in.
        assert_eq!(
            playlist_cover(None, &[track(None), track(Some("album"))]),
            Some("album".into())
        );
        // An empty playlist has nothing to fall back to and keeps the placeholder.
        assert_eq!(playlist_cover(None, &[]), None);
    }

    #[test]
    fn playlist_add_appends_with_attribution() {
        let uris = vec![
            "spotify:track:one".to_string(),
            "spotify:track:two".to_string(),
        ];
        let changes = playlist_add_changes(b"rev-1", &uris, "alice", 1_700_000_000_000_000);
        assert_eq!(changes.base_revision.as_deref(), Some(&b"rev-1"[..]));
        let delta = &changes.deltas[0];
        assert_eq!(delta.ops.len(), 1);
        let op = &delta.ops[0];
        assert_eq!(
            op.kind.as_ref().unwrap().enum_value().unwrap(),
            librespot_protocol::playlist4_external::op::Kind::ADD
        );
        let add = op.add.as_ref().unwrap();
        assert_eq!(add.add_last(), true);
        assert_eq!(add.items.len(), 2);
        assert_eq!(add.items[0].uri(), "spotify:track:one");
        assert_eq!(add.items[1].uri(), "spotify:track:two");
        let attributes = add.items[0].attributes.as_ref().unwrap();
        assert_eq!(attributes.added_by(), "alice");
        assert_eq!(attributes.timestamp(), 1_700_000_000_000_000);
    }

    #[test]
    fn playlist_remove_emits_highest_index_first() {
        let changes = playlist_remove_changes(b"rev-2", &[3, 7, 5]);
        let ops = &changes.deltas[0].ops;
        let indices: Vec<i32> = ops
            .iter()
            .map(|op| {
                assert_eq!(
                    op.kind.as_ref().unwrap().enum_value().unwrap(),
                    librespot_protocol::playlist4_external::op::Kind::REM
                );
                op.rem.as_ref().unwrap().from_index()
            })
            .collect();
        assert_eq!(indices, vec![7, 5, 3]);
    }

    #[test]
    fn playlist_item_indices_pick_the_last_duplicate() {
        let items: Vec<PlaylistItem> = ["a", "b", "a"]
            .iter()
            .map(|uri| PlaylistItem {
                uri: Some(format!("spotify:track:{uri}")),
                ..Default::default()
            })
            .collect();
        let indices = playlist_item_indices(
            &items,
            &[
                "spotify:track:a".to_string(),
                "spotify:track:missing".to_string(),
                "spotify:track:b".to_string(),
            ],
        );
        assert_eq!(indices, vec![2, 1]);
    }

    #[test]
    fn playlist_changes_round_trip_through_the_wire_format() {
        let changes = playlist_add_changes(b"rev", &["spotify:track:x".to_string()], "alice", 1);
        let bytes = changes.write_to_bytes().unwrap();
        let parsed =
            librespot_protocol::playlist4_external::ListChanges::parse_from_bytes(&bytes).unwrap();
        assert_eq!(parsed.base_revision.as_deref(), Some(&b"rev"[..]));
        assert_eq!(
            parsed.deltas[0].ops[0].add.as_ref().unwrap().items[0].uri(),
            "spotify:track:x"
        );
    }
}
