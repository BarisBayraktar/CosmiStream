package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import javax.net.ssl.SSLException;

/**
 * Minimal Jellyfin REST client (HttpURLConnection + {@link Json}); a Java port of the Android
 * {@code JellyfinClient}. Every call does blocking network IO, so call it off the EDT. Immutable and
 * thread-safe; {@link #withSession} returns a signed-in copy.
 *
 * <p>Authentication follows Jellyfin's scheme: {@code Authorization: MediaBrowser Client="…", Device="…",
 * DeviceId="…", Version="…"[, Token="…"]} plus the legacy {@code X-Emby-Token} header. The token never goes
 * into a URL except for the explicit {@code api_key} fallbacks ({@link #streamUrlWithKey}), and no message
 * produced here contains the token or the password.
 */
final class JellyfinClient {
  static final long TICKS_PER_MS = 10_000L;
  static final long TICKS_PER_SECOND = 10_000_000L;
  private static final int MAX_BYTES = 16 * 1024 * 1024;
  private static final String LIST_FIELDS = "Overview,ProductionYear,Genres,PremiereDate,CommunityRating,OfficialRating,ChildCount,ProviderIds";
  private static final String DETAIL_FIELDS = "Overview,ProductionYear,Genres,PremiereDate,CommunityRating,OfficialRating,MediaSources,MediaStreams,ChildCount,Path,ProviderIds";
  private static final String IMAGE_TYPES = "&EnableImageTypes=Primary,Backdrop,Thumb";

  // ---------------------------------------------------------------------------------------------------------
  // Data
  // ---------------------------------------------------------------------------------------------------------

  /** A signed-in user. {@code server} is normalised ("http://host:8096", no trailing slash). */
  record Session(String server, String userId, String token, String userName, String serverName) {
    @Override public String toString() { return "Session[" + userName + "@" + server + "]"; } // never print the token
  }

  /** GET /System/Info/Public (supports Jellyfin, Emby, and Silo servers, including /emby base paths). */
  record ServerInfo(String id, String name, String version, String productName, String resolvedServer) {
    String brand() {
      String lp = productName == null ? "" : productName.toLowerCase(Locale.ROOT);
      if (lp.contains("emby")) return "Emby";
      if (lp.contains("silo")) return "Silo";
      if (lp.contains("jellyfin")) return "Jellyfin";
      return productName != null && !productName.isBlank() ? productName : "Media Server";
    }
  }

  /** {@code UserData} of an item for the signed-in user. */
  record UserData(boolean played, long positionTicks, double playedPercentage, int unplayedCount) {
    static final UserData EMPTY = new UserData(false, 0, 0, -1);
    long positionMs() { return positionTicks / TICKS_PER_MS; }
  }

  /** A subtitle, audio or video stream of a media source. */
  record Stream(int index, String type, String codec, String language, String title, boolean external,
                boolean forced, boolean isDefault, boolean textSubtitle, String deliveryUrl) {}

  record MediaSource(String id, String container, String name, List<Stream> streams, String transcodingUrl) {
    List<Stream> ofType(String type) {
      List<Stream> out = new ArrayList<>();
      for (Stream s : streams) if (type.equals(s.type())) out.add(s);
      return out;
    }
  }

  /** A Jellyfin BaseItemDto, reduced to what the app shows. */
  static final class Item {
    String id;
    String name = "Untitled";
    /** "Movie", "Series", "Season", "Episode", "CollectionFolder", "MusicAlbum", "Audio", "Photo", "Book", … */
    String type = "";
    String mediaType = "";
    String overview = "";
    int year;
    double communityRating;
    String officialRating = "";
    long runTimeTicks;
    List<String> genres = List.of();
    String premiereDate;
    /** Views: "movies", "tvshows", "music", "photos", "books", …; empty otherwise. */
    String collectionType = "";
    String seriesId;
    String seriesName;
    String seasonId;
    String seasonName;
    String albumId;
    String album;
    String albumArtist;
    List<String> artists = List.of();
    String albumPrimaryTag;
    /** Episode / track number (or season number for seasons); -1 when unknown. */
    int indexNumber = -1;
    /** Season number of an episode / disc number of a track; -1 when unknown. */
    int parentIndexNumber = -1;
    String primaryTag;
    String thumbTag;
    List<String> backdropTags = List.of();
    String seriesPrimaryTag;
    String parentBackdropItemId;
    List<String> parentBackdropTags = List.of();
    String parentThumbItemId;
    String parentThumbTag;
    String path;
    /** IMDb id from ProviderIds (an episode's own id for episodes); null when the server has none. */
    String imdbId;
    UserData userData = UserData.EMPTY;
    List<MediaSource> mediaSources = List.of();
    int childCount = -1;

    boolean isSeries() { return "Series".equals(type); }
    boolean isSeason() { return "Season".equals(type); }
    boolean isEpisode() { return "Episode".equals(type); }
    boolean isMovie() { return "Movie".equals(type); }
    boolean isAlbum() { return "MusicAlbum".equals(type); }
    boolean isAudio() { return "Audio".equals(type); }
    boolean isPhoto() { return "Photo".equals(type); }
    boolean isBook() { return "Book".equals(type) || "AudioBook".equals(type); }
    boolean isFolder() {
      return "Folder".equals(type) || "CollectionFolder".equals(type) || "BoxSet".equals(type) || "UserView".equals(type)
          || "PhotoAlbum".equals(type);
    }
    /** Movies, episodes, videos: things that play in the video player. */
    boolean isPlayable() {
      return "Movie".equals(type) || "Episode".equals(type) || "Video".equals(type) || "MusicVideo".equals(type)
          || "Trailer".equals(type);
    }
    long runtimeMs() { return runTimeTicks / TICKS_PER_MS; }

    /** "S1 E3" for episodes, null otherwise. */
    String episodeCode() {
      if (!isEpisode()) return null;
      String s = parentIndexNumber >= 0 ? "S" + parentIndexNumber : "";
      String e = indexNumber >= 0 ? "E" + indexNumber : "";
      String code = (s + " " + e).trim();
      return code.isEmpty() ? null : code;
    }

    @Override public String toString() { return type + "[" + id + " " + name + "]"; }
  }

  /** A page of a library listing. */
  record Page(List<Item> items, int total, int start) {}

  /** Chosen media source and the server's play session id (may be null). */
  record PlaybackInfo(MediaSource source, String playSessionId) {}

  /** A user-facing failure; the message is safe to show (never contains the token or password). */
  static final class JellyfinException extends IOException {
    final boolean unauthorized;
    final int status;

    JellyfinException(String message) { this(message, false, 0, null); }

    JellyfinException(String message, boolean unauthorized, int status, Throwable cause) {
      super(message, cause);
      this.unauthorized = unauthorized;
      this.status = status;
    }
  }

  // ---------------------------------------------------------------------------------------------------------
  // Construction
  // ---------------------------------------------------------------------------------------------------------

  private final String client;
  private final String device;
  private final String deviceId;
  private final String version;
  private final String userAgent;
  private final Session session;

  JellyfinClient(String clientName, String deviceName, String deviceId, String version, Session session) {
    this.client = quoteParam(clientName);
    this.device = quoteParam(deviceName);
    this.deviceId = quoteParam(deviceId);
    this.version = quoteParam(version);
    this.userAgent = "CosmiStream/" + this.version;
    this.session = session;
  }

  JellyfinClient withSession(Session s) { return new JellyfinClient(client, device, deviceId, version, s); }

  Session session() { return session; }

  String deviceId() { return deviceId; }

  private String authHeader(String token) {
    String base = "MediaBrowser Client=\"" + client + "\", Device=\"" + device + "\", DeviceId=\"" + deviceId
        + "\", Version=\"" + version + "\"";
    return token == null || token.isEmpty() ? base : base + ", Token=\"" + quoteParam(token) + "\"";
  }

  private Session requireSession() throws JellyfinException {
    if (session == null) throw new JellyfinException("Not signed in to Jellyfin", true, 401, null);
    return session;
  }

  // ---------------------------------------------------------------------------------------------------------
  // Connect
  // ---------------------------------------------------------------------------------------------------------

  /**
   * GET /System/Info/Public (no auth). Works with Jellyfin, Emby, and Silo (Silo-Server/silo-server),
   * automatically probing {@code /emby/System/Info/Public} if the root path returns 404.
   */
  ServerInfo publicInfo(String server) throws JellyfinException {
    String base = normalizeServer(server);
    try {
      return parseServerInfo(base, request("GET", base + "/System/Info/Public", null, null, false));
    } catch (JellyfinException firstErr) {
      if (!base.toLowerCase(Locale.ROOT).endsWith("/emby") && (firstErr.status == 404 || firstErr.status == 0)) {
        String embyBase = base + "/emby";
        try {
          return parseServerInfo(embyBase, request("GET", embyBase + "/System/Info/Public", null, null, false));
        } catch (JellyfinException ignored) {
          // fall through to original error
        }
      }
      throw firstErr;
    }
  }

  private ServerInfo parseServerInfo(String base, String body) throws JellyfinException {
    Map<String, Object> o = parseObject(body, true);
    String id = str(o, "Id");
    String product = str(o, "ProductName");
    String name = str(o, "ServerName");
    if (id.isEmpty() && name.isEmpty()) throw notJellyfin(null);
    return new ServerInfo(
        id.isEmpty() ? name : id,
        name.isEmpty() ? base.substring(base.indexOf("://") + 3) : name,
        str(o, "Version"),
        product,
        base
    );
  }

  /** POST /Users/AuthenticateByName. The password is only sent, never stored or logged. */
  Session authenticate(String server, String userName, String password, String serverName) throws JellyfinException {
    String base = normalizeServer(server);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("Username", userName);
    body.put("Pw", password);
    Map<String, Object> o = parseObject(request("POST", base + "/Users/AuthenticateByName", Json.write(body), null, true), true);
    String token = str(o, "AccessToken");
    Map<String, Object> user = Json.obj(o.get("User"));
    String userId = user == null ? "" : str(user, "Id");
    if (token.isEmpty() || userId.isEmpty()) throw notJellyfin(null);
    String name = user == null ? "" : str(user, "Name");
    return new Session(base, userId, token, name.isEmpty() ? userName : name, serverName);
  }

  /** POST /Sessions/Logout: revokes this device's access token (best effort). */
  void logout() throws JellyfinException { post("/Sessions/Logout", Map.of()); }

  // ---------------------------------------------------------------------------------------------------------
  // Browse
  // ---------------------------------------------------------------------------------------------------------

  List<Item> views() throws JellyfinException {
    Session s = requireSession();
    return parseItems(getJson("/Users/" + enc(s.userId()) + "/Views"));
  }

  List<Item> resume(int limit) throws JellyfinException {
    Session s = requireSession();
    return parseItems(getJson("/Users/" + enc(s.userId()) + "/Items/Resume?Limit=" + limit + "&MediaTypes=Video&Fields="
        + LIST_FIELDS + IMAGE_TYPES));
  }

  /** GET /Shows/NextUp, optionally for one series. */
  List<Item> nextUp(int limit, String seriesId) throws JellyfinException {
    Session s = requireSession();
    String series = seriesId != null ? "&SeriesId=" + enc(seriesId) : "";
    return parseItems(getJson("/Shows/NextUp?UserId=" + enc(s.userId()) + "&Limit=" + limit + series + "&Fields="
        + LIST_FIELDS + IMAGE_TYPES));
  }

  /** GET /Users/{uid}/Items/Latest (answers a bare JSON array). */
  List<Item> latest(String parentId, int limit) throws JellyfinException {
    Session s = requireSession();
    Object v = parseAny(get("/Users/" + enc(s.userId()) + "/Items/Latest?ParentId=" + enc(parentId) + "&Limit=" + limit
        + "&Fields=" + LIST_FIELDS + IMAGE_TYPES));
    List<Object> arr = Json.arr(v);
    if (arr == null) throw unexpected(null);
    return parseArray(arr);
  }

  /** Item types listed for a library of {@code collectionType}. */
  static String libraryTypes(String collectionType) {
    return switch (collectionType == null ? "" : collectionType) {
      case "movies" -> "Movie";
      case "tvshows" -> "Series";
      case "music" -> "MusicAlbum";
      case "musicvideos" -> "MusicVideo";
      case "photos", "homevideos" -> "Photo,Video";
      case "books" -> "Book,AudioBook";
      default -> "Movie,Series";
    };
  }

  /** One page of a library, sorted by name (photo libraries: newest first). */
  Page libraryItems(String parentId, String collectionType, int start, int limit) throws JellyfinException {
    Session s = requireSession();
    boolean photos = "photos".equals(collectionType) || "homevideos".equals(collectionType);
    String sort = photos ? "&SortBy=DateCreated,SortName&SortOrder=Descending" : "&SortBy=SortName&SortOrder=Ascending";
    Map<String, Object> o = getJson("/Users/" + enc(s.userId()) + "/Items?ParentId=" + enc(parentId)
        + "&Recursive=true&IncludeItemTypes=" + libraryTypes(collectionType) + sort + "&StartIndex=" + start + "&Limit=" + limit
        + "&Fields=" + LIST_FIELDS + "&EnableTotalRecordCount=true");
    List<Item> items = parseItems(o);
    Long total = Json.num(o, "TotalRecordCount");
    return new Page(items, total == null ? start + items.size() : total.intValue(), start);
  }

  Item item(String id) throws JellyfinException {
    Session s = requireSession();
    Item it = parseItem(getJson("/Users/" + enc(s.userId()) + "/Items/" + enc(id) + "?Fields=" + DETAIL_FIELDS));
    if (it == null) throw unexpected(null);
    return it;
  }

  List<Item> seasons(String seriesId) throws JellyfinException {
    Session s = requireSession();
    return parseItems(getJson("/Shows/" + enc(seriesId) + "/Seasons?UserId=" + enc(s.userId()) + "&Fields=" + LIST_FIELDS));
  }

  List<Item> episodes(String seriesId, String seasonId) throws JellyfinException {
    Session s = requireSession();
    return parseItems(getJson("/Shows/" + enc(seriesId) + "/Episodes?SeasonId=" + enc(seasonId) + "&UserId="
        + enc(s.userId()) + "&Fields=" + LIST_FIELDS));
  }

  /**
   * The episode after {@code episode} in its series (across seasons), or null at the end. Uses
   * /Shows/{id}/Episodes?StartItemId=…, falling back to the full episode list for servers that ignore StartItemId.
   */
  Item nextEpisode(Item episode) throws JellyfinException {
    Session s = requireSession();
    if (episode.seriesId == null) return null;
    String base = "/Shows/" + enc(episode.seriesId) + "/Episodes?UserId=" + enc(s.userId()) + "&Fields=" + LIST_FIELDS
        + "&IsMissing=false" + IMAGE_TYPES;
    List<Item> near = parseItems(getJson(base + "&StartItemId=" + enc(episode.id) + "&Limit=2"));
    if (!near.isEmpty() && near.get(0).id.equals(episode.id)) return near.size() > 1 ? near.get(1) : null;
    List<Item> all = parseItems(getJson(base));
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i).id.equals(episode.id)) return i + 1 < all.size() ? all.get(i + 1) : null;
    }
    Item best = null;
    for (Item it : all) {
      if (it.parentIndexNumber <= 0) continue;
      boolean after = it.parentIndexNumber > episode.parentIndexNumber
          || (it.parentIndexNumber == episode.parentIndexNumber && it.indexNumber > episode.indexNumber);
      if (!after) continue;
      if (best == null || it.parentIndexNumber < best.parentIndexNumber
          || (it.parentIndexNumber == best.parentIndexNumber && it.indexNumber < best.indexNumber)) best = it;
    }
    return best;
  }

  /** Tracks of a music album, in disc / track order. */
  List<Item> albumTracks(String albumId) throws JellyfinException {
    Session s = requireSession();
    return parseItems(getJson("/Users/" + enc(s.userId()) + "/Items?ParentId=" + enc(albumId)
        + "&Recursive=true&IncludeItemTypes=Audio&SortBy=ParentIndexNumber,IndexNumber,SortName&SortOrder=Ascending"
        + "&Fields=" + LIST_FIELDS));
  }

  /** Library-wide search (movies, series, episodes, albums, books). */
  List<Item> search(String query, int limit) throws JellyfinException {
    Session s = requireSession();
    return parseItems(getJson("/Users/" + enc(s.userId()) + "/Items?searchTerm=" + enc(query)
        + "&Recursive=true&IncludeItemTypes=Movie,Series,Episode,MusicAlbum,Book&Limit=" + limit
        + "&Fields=" + LIST_FIELDS + IMAGE_TYPES));
  }

  /** POST / DELETE /Users/{uid}/PlayedItems/{id}. */
  void setPlayed(String itemId, boolean played) throws JellyfinException {
    Session s = requireSession();
    String path = "/Users/" + enc(s.userId()) + "/PlayedItems/" + enc(itemId);
    if (played) post(path, null);
    else request("DELETE", s.server() + path, null, s.token(), false);
  }

  /**
   * Media sources (with streams) and a play session id. Uses GET /Items/{id}/PlaybackInfo; falls back to the
   * item's own MediaSources when the server refuses that call.
   */
  PlaybackInfo playbackInfo(String itemId, String mediaSourceId) throws JellyfinException {
    Session s = requireSession();
    List<MediaSource> sources;
    String playSession = null;
    try {
      Map<String, Object> o = getJson("/Items/" + enc(itemId) + "/PlaybackInfo?UserId=" + enc(s.userId()));
      sources = parseSources(Json.arr(o.get("MediaSources")));
      playSession = emptyToNull(str(o, "PlaySessionId"));
    } catch (JellyfinException e) {
      if (e.unauthorized) throw e;
      sources = item(itemId).mediaSources;
    }
    return new PlaybackInfo(pickSource(sources, mediaSourceId), playSession);
  }

  /**
   * POST /Items/{id}/PlaybackInfo asking for an HLS transcode (direct play / stream disabled). Returns the
   * source whose {@code transcodingUrl} is set, or throws when the server can't transcode the item.
   *
   * @param maxBitrate        bits per second ({@code 0} = "original": very high cap, stream copy allowed)
   * @param audioStreamIndex  Jellyfin stream index, or -1 for the server's default
   * @param subtitleIndex     Jellyfin stream index of a subtitle to burn in, or -1
   */
  PlaybackInfo transcodeInfo(String itemId, String mediaSourceId, long maxBitrate, int audioStreamIndex,
                             int subtitleIndex) throws JellyfinException {
    Session s = requireSession();
    boolean original = maxBitrate <= 0;
    long br = original ? 140_000_000L : maxBitrate;
    Map<String, Object> tp = new LinkedHashMap<>();
    tp.put("Container", "ts");
    tp.put("Type", "Video");
    tp.put("VideoCodec", "h264");
    tp.put("AudioCodec", "aac,mp3,ac3");
    tp.put("Protocol", "hls");
    tp.put("Context", "Streaming");
    tp.put("MaxAudioChannels", "6");
    tp.put("MinSegments", "1");
    tp.put("BreakOnNonKeyFrames", true);
    List<Object> subs = new ArrayList<>();
    for (String f : new String[]{"srt", "subrip", "ass", "ssa", "vtt", "webvtt"}) subs.add(Map.of("Format", f, "Method", "External"));
    for (String f : new String[]{"pgssub", "dvdsub", "dvbsub"}) subs.add(Map.of("Format", f, "Method", "Encode"));
    Map<String, Object> profile = new LinkedHashMap<>();
    profile.put("Name", "CosmiStream mpv");
    profile.put("MaxStreamingBitrate", br);
    profile.put("MaxStaticBitrate", br);
    profile.put("DirectPlayProfiles", List.of());
    profile.put("TranscodingProfiles", List.of(tp));
    profile.put("SubtitleProfiles", subs);
    profile.put("CodecProfiles", List.of());
    profile.put("ContainerProfiles", List.of());
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("UserId", s.userId());
    body.put("MaxStreamingBitrate", br);
    if (mediaSourceId != null) body.put("MediaSourceId", mediaSourceId);
    if (audioStreamIndex >= 0) body.put("AudioStreamIndex", audioStreamIndex);
    if (subtitleIndex >= 0) body.put("SubtitleStreamIndex", subtitleIndex);
    body.put("EnableDirectPlay", false);
    body.put("EnableDirectStream", false);
    body.put("EnableTranscoding", true);
    body.put("AllowVideoStreamCopy", original);
    body.put("AllowAudioStreamCopy", original);
    body.put("AutoOpenLiveStream", false);
    body.put("DeviceProfile", profile);
    body.put("IsPlayback", true);
    // Mirrored as query parameters: some server versions read these from the URL only.
    StringBuilder q = new StringBuilder("?UserId=").append(enc(s.userId())).append("&IsPlayback=true&MaxStreamingBitrate=").append(br)
        .append("&EnableDirectPlay=false&EnableDirectStream=false&EnableTranscoding=true&AllowVideoStreamCopy=").append(original)
        .append("&AllowAudioStreamCopy=").append(original);
    if (mediaSourceId != null) q.append("&MediaSourceId=").append(enc(mediaSourceId));
    if (audioStreamIndex >= 0) q.append("&AudioStreamIndex=").append(audioStreamIndex);
    if (subtitleIndex >= 0) q.append("&SubtitleStreamIndex=").append(subtitleIndex);
    Map<String, Object> o = parseObject(request("POST", s.server() + "/Items/" + enc(itemId) + "/PlaybackInfo" + q,
        Json.write(body), s.token(), false), false);
    List<MediaSource> sources = parseSources(Json.arr(o.get("MediaSources")));
    MediaSource chosen = null;
    for (MediaSource m : sources) {
      if (m.transcodingUrl() != null && (mediaSourceId == null || mediaSourceId.equals(m.id()))) { chosen = m; break; }
    }
    if (chosen == null) for (MediaSource m : sources) if (m.transcodingUrl() != null) { chosen = m; break; }
    if (chosen == null) throw new JellyfinException("The Jellyfin server didn't offer a transcoded stream for this item");
    return new PlaybackInfo(chosen, emptyToNull(str(o, "PlaySessionId")));
  }

  /** DELETE /Videos/ActiveEncodings: stops this device's transcode for {@code playSessionId} (best effort). */
  void stopEncoding(String playSessionId) throws JellyfinException {
    Session s = requireSession();
    String q = "?DeviceId=" + enc(deviceId) + (playSessionId != null ? "&PlaySessionId=" + enc(playSessionId) : "");
    request("DELETE", s.server() + "/Videos/ActiveEncodings" + q, null, s.token(), false);
  }

  private static MediaSource pickSource(List<MediaSource> sources, String id) {
    for (MediaSource m : sources) if (m.id().equals(id)) return m;
    return sources.isEmpty() ? null : sources.get(0);
  }

  // ---------------------------------------------------------------------------------------------------------
  // Playback URLs and reporting
  // ---------------------------------------------------------------------------------------------------------

  /** Direct-play URL (no credentials in it: send {@link #mpvHeaderFields} with the request). */
  String streamUrl(String itemId, String mediaSourceId, String playSessionId) throws JellyfinException {
    Session s = requireSession();
    StringBuilder sb = new StringBuilder(s.server()).append("/Videos/").append(enc(itemId))
        .append("/stream?static=true&mediaSourceId=").append(enc(mediaSourceId));
    if (playSessionId != null && !playSessionId.isEmpty()) sb.append("&PlaySessionId=").append(enc(playSessionId));
    return sb.toString();
  }

  /** As {@link #streamUrl} with {@code api_key} (for servers / proxies that drop the auth headers). */
  String streamUrlWithKey(String itemId, String mediaSourceId, String playSessionId) throws JellyfinException {
    return streamUrl(itemId, mediaSourceId, playSessionId) + "&api_key=" + enc(requireSession().token());
  }

  /** Audio track URL (served as-is; mpv decodes everything). */
  String audioUrl(String itemId) throws JellyfinException {
    Session s = requireSession();
    return s.server() + "/Audio/" + enc(itemId) + "/stream?static=true";
  }

  /** Resolves a server-relative path without doubling {@code /emby} when the server base already ends with it. */
  private static String resolveRelative(String base, String path) {
    String clean = (base.toLowerCase(Locale.ROOT).endsWith("/emby") && path.toLowerCase(Locale.ROOT).startsWith("/emby/"))
        ? path.substring(5) : path;
    return clean.startsWith("/") ? (base + clean) : (base + "/" + clean);
  }

  /** Absolute URL for a server-relative path such as a TranscodingUrl. */
  String absolute(String relative) throws JellyfinException {
    Session s = requireSession();
    String l = relative.toLowerCase(Locale.ROOT);
    if (l.startsWith("http://") || l.startsWith("https://")) {
      // The auth headers / api_key travel with this URL: only ever to the configured server's origin.
      if (!sameOrigin(relative, s.server())) {
        throw new JellyfinException("The server returned a stream URL on another host; refusing to send your token there");
      }
      return relative;
    }
    if (relative.startsWith("//")) throw new JellyfinException("Unexpected protocol-relative URL from the server");
    return resolveRelative(s.server(), relative);
  }

  /** True when both URLs have the same scheme, host and (effective) port. */
  static boolean sameOrigin(String a, String b) {
    try {
      URI x = new URI(a), y = new URI(b);
      if (x.getScheme() == null || y.getScheme() == null || x.getHost() == null || y.getHost() == null) return false;
      if (x.getRawUserInfo() != null) return false;
      return x.getScheme().equalsIgnoreCase(y.getScheme()) && x.getHost().equalsIgnoreCase(y.getHost())
          && effectivePort(x) == effectivePort(y);
    } catch (Exception e) {
      return false;
    }
  }

  private static int effectivePort(URI u) {
    if (u.getPort() > 0) return u.getPort();
    return "https".equalsIgnoreCase(u.getScheme()) ? 443 : 80;
  }

  /**
   * A warning when {@code server} is plain http:// to a host that isn't on the local network (password and token
   * would cross the internet unencrypted), else null.
   */
  static String insecureServerWarning(String server) {
    try {
      String base = normalizeServer(server);
      URI u = new URI(base);
      if (!"http".equalsIgnoreCase(u.getScheme())) return null;
      if (isLikelyLanHost(u.getHost())) return null;
      return "This server uses unencrypted http:// over the internet: your password, access token and what you watch "
          + "can be read by anyone on the way. Use https:// if your server supports it.";
    } catch (Exception e) {
      return null;
    }
  }

  /** External subtitle URL for {@code stream} of {@code source}. */
  String subtitleUrl(String itemId, MediaSource source, Stream stream) throws JellyfinException {
    Session s = requireSession();
    String delivery = stream.deliveryUrl();
    if (delivery != null && delivery.startsWith("/") && !delivery.toLowerCase(Locale.ROOT).contains("api_key")) {
      return resolveRelative(s.server(), delivery);
    }
    return s.server() + "/Videos/" + enc(itemId) + "/" + enc(source.id()) + "/Subtitles/" + stream.index() + "/Stream."
        + subtitleFormat(stream.codec());
  }

  /**
   * Value for mpv's {@code http-header-fields} (a comma-separated list, so {@link #quoteParam} strips commas from
   * the token): the legacy token header plus a token-only MediaBrowser Authorization header.
   */
  String mpvHeaderFields() throws JellyfinException {
    String t = quoteParam(requireSession().token());
    return "X-Emby-Token: " + t + ",Authorization: MediaBrowser Token=\"" + t + "\",X-Emby-Authorization: MediaBrowser Token=\"" + t + "\"";
  }

  void reportStart(String itemId, String mediaSourceId, String playSessionId, long positionMs, boolean paused,
                   String playMethod) throws JellyfinException {
    post("/Sessions/Playing", playState(itemId, mediaSourceId, playSessionId, positionMs, paused, null, playMethod));
  }

  void reportProgress(String itemId, String mediaSourceId, String playSessionId, long positionMs, boolean paused,
                      String event, String playMethod) throws JellyfinException {
    post("/Sessions/Playing/Progress", playState(itemId, mediaSourceId, playSessionId, positionMs, paused, event, playMethod));
  }

  void reportStopped(String itemId, String mediaSourceId, String playSessionId, long positionMs) throws JellyfinException {
    Map<String, Object> o = new LinkedHashMap<>();
    o.put("ItemId", itemId);
    if (mediaSourceId != null) o.put("MediaSourceId", mediaSourceId);
    o.put("PositionTicks", Math.max(0, positionMs) * TICKS_PER_MS);
    if (playSessionId != null && !playSessionId.isEmpty()) o.put("PlaySessionId", playSessionId);
    post("/Sessions/Playing/Stopped", o);
  }

  static Map<String, Object> playState(String itemId, String mediaSourceId, String playSessionId, long positionMs,
                                       boolean paused, String event, String playMethod) {
    Map<String, Object> o = new LinkedHashMap<>();
    o.put("ItemId", itemId);
    if (mediaSourceId != null) o.put("MediaSourceId", mediaSourceId);
    o.put("PositionTicks", Math.max(0, positionMs) * TICKS_PER_MS);
    o.put("IsPaused", paused);
    o.put("IsMuted", false);
    o.put("CanSeek", true);
    o.put("PlayMethod", playMethod == null ? "DirectPlay" : playMethod);
    if (playSessionId != null && !playSessionId.isEmpty()) o.put("PlaySessionId", playSessionId);
    if (event != null) o.put("EventName", event);
    return o;
  }

  // ---------------------------------------------------------------------------------------------------------
  // Images and downloads
  // ---------------------------------------------------------------------------------------------------------

  /**
   * {@code {server}/Items/{id}/Images/{type}[/index]?fillWidth=..&quality=90[&tag=..]}. Jellyfin serves images
   * without authentication, so no token is added (keeps it out of the image cache and logs).
   */
  String imageUrl(String itemId, String type, String tag, int fillWidth, Integer index) {
    if (session == null || itemId == null) return null;
    StringBuilder sb = new StringBuilder(session.server()).append("/Items/").append(enc(itemId)).append("/Images/").append(type);
    if (index != null) sb.append('/').append(index);
    sb.append("?fillWidth=").append(fillWidth).append("&quality=90");
    if (tag != null && !tag.isEmpty()) sb.append("&tag=").append(enc(tag));
    return sb.toString();
  }

  /** Full photo / image for the viewer, bounded to {@code maxWidth} x {@code maxHeight}. */
  String photoUrl(Item item, int maxWidth, int maxHeight) {
    if (session == null) return null;
    StringBuilder sb = new StringBuilder(session.server()).append("/Items/").append(enc(item.id))
        .append("/Images/Primary?maxWidth=").append(maxWidth).append("&maxHeight=").append(maxHeight).append("&quality=90");
    if (item.primaryTag != null) sb.append("&tag=").append(enc(item.primaryTag));
    return sb.toString();
  }

  /** Portrait poster: the item's Primary image, or the series / album art for episodes, seasons and tracks. */
  String posterUrl(Item item, int fillWidth) {
    if ((item.isEpisode() || item.isSeason()) && item.seriesId != null && item.seriesPrimaryTag != null) {
      return imageUrl(item.seriesId, "Primary", item.seriesPrimaryTag, fillWidth, null);
    }
    if (item.primaryTag != null) return imageUrl(item.id, "Primary", item.primaryTag, fillWidth, null);
    if (item.seriesId != null && item.seriesPrimaryTag != null) return imageUrl(item.seriesId, "Primary", item.seriesPrimaryTag, fillWidth, null);
    if (item.albumId != null && item.albumPrimaryTag != null) return imageUrl(item.albumId, "Primary", item.albumPrimaryTag, fillWidth, null);
    return null;
  }

  /** Wide (16:9) art: episode still, then thumbs and backdrops of the item or its series. */
  String wideUrl(Item item, int fillWidth) {
    if (item.isEpisode() && item.primaryTag != null) return imageUrl(item.id, "Primary", item.primaryTag, fillWidth, null);
    if (item.thumbTag != null) return imageUrl(item.id, "Thumb", item.thumbTag, fillWidth, null);
    if (!item.backdropTags.isEmpty()) return imageUrl(item.id, "Backdrop", item.backdropTags.get(0), fillWidth, 0);
    if (item.parentThumbItemId != null && item.parentThumbTag != null) {
      return imageUrl(item.parentThumbItemId, "Thumb", item.parentThumbTag, fillWidth, null);
    }
    if (item.parentBackdropItemId != null && !item.parentBackdropTags.isEmpty()) {
      return imageUrl(item.parentBackdropItemId, "Backdrop", item.parentBackdropTags.get(0), fillWidth, 0);
    }
    return null;
  }

  /** Hero backdrop: own backdrop, then the parent's (series) backdrop, then wide / poster art. */
  String backdropUrl(Item item, int fillWidth) {
    if (!item.backdropTags.isEmpty()) return imageUrl(item.id, "Backdrop", item.backdropTags.get(0), fillWidth, 0);
    if (item.parentBackdropItemId != null && !item.parentBackdropTags.isEmpty()) {
      return imageUrl(item.parentBackdropItemId, "Backdrop", item.parentBackdropTags.get(0), fillWidth, 0);
    }
    String w = wideUrl(item, fillWidth);
    return w != null ? w : posterUrl(item, fillWidth);
  }

  /**
   * GET /Items/{id}/Download into {@code dir} (atomically, via a temp file). Returns the saved file; the name comes
   * from Content-Disposition, else the item's path, sanitised.
   */
  Path download(Item item, Path dir, long maxBytes) throws JellyfinException {
    Session s = requireSession();
    HttpURLConnection conn = open("GET", s.server() + "/Items/" + enc(item.id) + "/Download", s.token());
    try {
      conn.setReadTimeout(60_000);
      int code = conn.getResponseCode();
      checkStatus(conn, code, s.server() + "/Items/x/Download", false);
      String name = fileNameFrom(conn.getHeaderField("Content-Disposition"));
      if (name == null && item.path != null) name = Paths.get(item.path.replace('\\', '/')).getFileName().toString();
      if (name == null) name = item.name;
      name = sanitizeFileName(name);
      Files.createDirectories(dir);
      Path tmp = Files.createTempFile(dir, ".download-", ".part");
      try {
        try (InputStream in = conn.getInputStream(); OutputStream out = Files.newOutputStream(tmp)) {
          byte[] buf = new byte[64 * 1024];
          long total = 0;
          int n;
          while ((n = in.read(buf)) >= 0) {
            total += n;
            if (total > maxBytes) throw new JellyfinException("The file is too large to download");
            out.write(buf, 0, n);
          }
        }
        Path target = dir.resolve(name);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return target;
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (JellyfinException e) {
      throw e;
    } catch (IOException e) {
      throw networkError(e);
    } finally {
      conn.disconnect();
    }
  }

  /** URL of an item's original file ({@code /Items/{id}/Download}); the token goes in {@link #authHeaders()}. */
  String downloadUrl(String itemId) throws JellyfinException {
    return requireSession().server() + "/Items/" + enc(itemId) + "/Download";
  }

  /** Request headers that authenticate as the signed-in user (for the download manager; never persisted). */
  Map<String, String> authHeaders() throws JellyfinException {
    Session s = requireSession();
    String auth = authHeader(s.token());
    Map<String, String> h = new java.util.LinkedHashMap<>();
    h.put("Authorization", auth);
    h.put("X-Emby-Authorization", auth);
    h.put("X-Emby-Token", quoteParam(s.token()));
    return h;
  }

  static String fileNameFrom(String contentDisposition) {
    if (contentDisposition == null) return null;
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("filename\\*=UTF-8''([^;]+)", java.util.regex.Pattern.CASE_INSENSITIVE)
        .matcher(contentDisposition);
    if (m.find()) {
      try {
        return java.net.URLDecoder.decode(m.group(1).trim(), StandardCharsets.UTF_8);
      } catch (IllegalArgumentException ignored) {}
    }
    m = java.util.regex.Pattern.compile("filename=\"?([^\";]+)\"?", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(contentDisposition);
    return m.find() ? m.group(1).trim() : null;
  }

  /** Keeps a plain file name: no path separators, control characters or leading dots. */
  static String sanitizeFileName(String raw) {
    String n = raw == null ? "" : raw;
    int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
    if (slash >= 0) n = n.substring(slash + 1);
    n = n.replaceAll("[\\p{Cntrl}<>:\"|?*]", "_").trim();
    while (n.startsWith(".")) n = n.substring(1);
    if (n.length() > 150) {
      int dot = n.lastIndexOf('.');
      String ext = dot > 0 && n.length() - dot <= 10 ? n.substring(dot) : "";
      n = n.substring(0, 150 - ext.length()) + ext;
    }
    return n.isEmpty() ? "download" : n;
  }

  /** Lightweight check of a stream URL: HTTP status of a 1-byte range GET (0 when unreachable). */
  int probe(String url, boolean withHeaders) {
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(url).openConnection();
      conn.setRequestMethod("GET");
      conn.setConnectTimeout(8_000);
      conn.setReadTimeout(12_000);
      conn.setRequestProperty("Range", "bytes=0-0");
      conn.setRequestProperty("User-Agent", userAgent);
      if (withHeaders && session != null) {
        conn.setRequestProperty("Authorization", authHeader(session.token()));
        conn.setRequestProperty("X-Emby-Token", quoteParam(session.token()));
      }
      return conn.getResponseCode();
    } catch (IOException | RuntimeException e) {
      return 0;
    } finally {
      if (conn != null) conn.disconnect();
    }
  }

  // ---------------------------------------------------------------------------------------------------------
  // HTTP
  // ---------------------------------------------------------------------------------------------------------

  private Map<String, Object> getJson(String path) throws JellyfinException {
    return parseObject(get(path), false);
  }

  private String get(String path) throws JellyfinException {
    Session s = requireSession();
    return request("GET", s.server() + path, null, s.token(), false);
  }

  private void post(String path, Map<String, Object> body) throws JellyfinException {
    Session s = requireSession();
    request("POST", s.server() + path, body == null ? null : Json.write(body), s.token(), false);
  }

  private HttpURLConnection open(String method, String url, String token) throws JellyfinException {
    HttpURLConnection conn;
    try {
      conn = (HttpURLConnection) new URL(url).openConnection();
      conn.setRequestMethod(method);
    } catch (IOException | RuntimeException e) {
      throw new JellyfinException("Invalid server address", false, 0, e);
    }
    conn.setConnectTimeout(10_000);
    conn.setReadTimeout(20_000);
    conn.setInstanceFollowRedirects(false);
    conn.setUseCaches(false);
    conn.setRequestProperty("Accept", "application/json");
    conn.setRequestProperty("User-Agent", userAgent);
    String auth = authHeader(token);
    conn.setRequestProperty("Authorization", auth);
    conn.setRequestProperty("X-Emby-Authorization", auth);
    if (token != null && !token.isEmpty()) conn.setRequestProperty("X-Emby-Token", quoteParam(token));
    return conn;
  }

  private String request(String method, String url, String body, String token, boolean authCall) throws JellyfinException {
    HttpURLConnection conn = open(method, url, token);
    try {
      if (body != null) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setFixedLengthStreamingMode(bytes.length);
        try (OutputStream out = conn.getOutputStream()) {
          out.write(bytes);
        }
      } else if ("POST".equals(method)) {
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(0);
        conn.getOutputStream().close();
      }
      int code = conn.getResponseCode();
      checkStatus(conn, code, url, authCall);
      if (code == 204) return "";
      try (InputStream in = conn.getInputStream()) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) >= 0) {
          out.write(buf, 0, n);
          if (out.size() > MAX_BYTES) throw new JellyfinException("Response from the server was too large");
        }
        return out.toString(StandardCharsets.UTF_8);
      }
    } catch (JellyfinException e) {
      throw e;
    } catch (IOException e) {
      throw networkError(e);
    } finally {
      conn.disconnect();
    }
  }

  private static void checkStatus(HttpURLConnection conn, int code, String url, boolean authCall) throws JellyfinException {
    if (code >= 200 && code <= 299) return;
    if (code == 401) {
      throw new JellyfinException(authCall ? "Wrong username or password"
          : "Jellyfin rejected the sign-in (session expired?). Sign in again in Settings → Jellyfin.", true, code, null);
    }
    if (code == 403) throw new JellyfinException(authCall ? "This user isn't allowed to sign in" : "Access denied by the Jellyfin server", false, code, null);
    if (code == 404) {
      throw new JellyfinException(url.contains("/System/Info/Public") || authCall ? "That address doesn't look like a Jellyfin server"
          : "Not found on the Jellyfin server (HTTP 404)", false, code, null);
    }
    if (code >= 300 && code <= 399) {
      String loc = conn.getHeaderField("Location");
      throw new JellyfinException("The server redirected to " + (loc == null ? "another address" : safeHost(loc))
          + "; use that address instead", false, code, null);
    }
    throw new JellyfinException("Jellyfin server error (HTTP " + code + ")", false, code, null);
  }

  private static JellyfinException networkError(IOException e) {
    if (e instanceof UnknownHostException) return new JellyfinException("Server not found. Check the address.", false, 0, e);
    if (e instanceof ConnectException) {
      return new JellyfinException("Couldn't connect. Is the server running and reachable from this computer?", false, 0, e);
    }
    if (e instanceof NoRouteToHostException) {
      return new JellyfinException("Couldn't reach the server. Is this computer on the same network?", false, 0, e);
    }
    if (e instanceof SocketTimeoutException) return new JellyfinException("The server didn't respond in time", false, 0, e);
    if (e instanceof SSLException) {
      return new JellyfinException("Secure connection failed (certificate problem?). Try http:// for a LAN server.", false, 0, e);
    }
    return new JellyfinException("Network error: " + e.getClass().getSimpleName(), false, 0, e);
  }

  // ---------------------------------------------------------------------------------------------------------
  // Helpers
  // ---------------------------------------------------------------------------------------------------------

  /**
   * "192.168.1.10:8096" → "http://192.168.1.10:8096"; strips trailing "/" and a pasted "/web/…" path.
   * Throws for anything that isn't an http(s) URL with a host.
   */
  static String normalizeServer(String raw) throws JellyfinException {
    String s = raw == null ? "" : raw.trim();
    if (s.isEmpty()) throw new JellyfinException("Enter the server address, e.g. http://192.168.1.10:8096");
    if (!s.contains("://")) {
      String hostCandidate = s.split("/", 2)[0];
      if (!hostCandidate.startsWith("[")) hostCandidate = hostCandidate.split(":", 2)[0];
      s = (isLikelyLanHost(hostCandidate) ? "http://" : "https://") + s;
    }
    URI uri;
    try {
      uri = new URI(s);
    } catch (Exception e) {
      throw new JellyfinException("That server address isn't valid", false, 0, e);
    }
    String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
    if (!"http".equals(scheme) && !"https".equals(scheme)) throw new JellyfinException("The address must start with http:// or https://");
    String host = uri.getHost();
    if (host == null || host.isEmpty()) throw new JellyfinException("That server address isn't valid");
    if (uri.getRawUserInfo() != null) throw new JellyfinException("Don't put a username in the server address");
    String path = uri.getRawPath() == null ? "" : uri.getRawPath();
    int web = path.indexOf("/web");
    if (web >= 0 && (path.length() == web + 4 || path.charAt(web + 4) == '/')) path = path.substring(0, web);
    while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
    String hostPart = host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
    String port = uri.getPort() > 0 ? ":" + uri.getPort() : "";
    return scheme + "://" + hostPart + port + path;
  }

  private static boolean isLikelyLanHost(String host) {
    if (host == null || host.isBlank()) return false;
    String h = host.trim().toLowerCase(Locale.ROOT);
    if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
    if (h.equals("localhost") || h.equals("::1") || h.startsWith("127.") || h.startsWith("10.")
        || h.startsWith("192.168.") || h.startsWith("169.254.")
        || (h.contains(":") && (h.startsWith("fc") || h.startsWith("fd"))) // IPv6 ULA, not "fdroid.example.com"
        || h.startsWith("fe80:") || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home")
        || h.endsWith(".internal") || !h.contains(".")) {
      return true;
    }
    if (h.startsWith("172.")) {
      String[] parts = h.split("\\.");
      if (parts.length == 4) {
        try {
          int b = Integer.parseInt(parts[1]);
          if (b >= 16 && b <= 31) return true;
        } catch (NumberFormatException ignored) {}
      }
    }
    return false;
  }

  /** Removes characters that would break a quoted header parameter or a comma-separated mpv list. */
  static String quoteParam(String v) {
    if (v == null) return "";
    StringBuilder sb = new StringBuilder(v.length());
    for (int i = 0; i < v.length(); i++) {
      char c = v.charAt(i);
      if (c != '"' && c != '\\' && c != ',' && c != '\r' && c != '\n' && !Character.isISOControl(c)) sb.append(c);
    }
    return sb.toString().trim();
  }

  static String subtitleFormat(String codec) {
    String c = codec == null ? "" : codec.toLowerCase(Locale.ROOT);
    return switch (c) {
      case "subrip", "srt", "mov_text", "" -> "srt";
      case "webvtt", "vtt" -> "vtt";
      case "ass" -> "ass";
      case "ssa" -> "ssa";
      default -> {
        String f = c.replaceAll("[^a-z0-9]", "");
        yield f.isEmpty() ? "srt" : f;
      }
    };
  }

  static boolean isTextSubtitleCodec(String codec) {
    String c = codec == null ? "" : codec.toLowerCase(Locale.ROOT);
    return switch (c) {
      case "subrip", "srt", "mov_text", "webvtt", "vtt", "ass", "ssa", "text", "sub", "microdvd", "smi", "ttml" -> true;
      default -> false;
    };
  }

  private static String safeHost(String url) {
    try {
      URI u = new URI(url);
      return u.getScheme() + "://" + u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : "");
    } catch (Exception e) {
      return "another address";
    }
  }

  private static JellyfinException notJellyfin(Throwable cause) {
    return new JellyfinException("That address doesn't look like a Jellyfin server", false, 0, cause);
  }

  private static JellyfinException unexpected(Throwable cause) {
    return new JellyfinException("Unexpected response from the Jellyfin server", false, 0, cause);
  }

  static String enc(String v) { return URLEncoder.encode(v, StandardCharsets.UTF_8).replace("+", "%20"); }

  private static String emptyToNull(String s) { return s == null || s.isEmpty() ? null : s; }

  private static Object parseAny(String body) throws JellyfinException {
    try {
      return Json.parse(body, MAX_BYTES);
    } catch (Json.ParseException e) {
      throw unexpected(e);
    }
  }

  private static Map<String, Object> parseObject(String body, boolean connectCall) throws JellyfinException {
    Object v;
    try {
      v = Json.parse(body, MAX_BYTES);
    } catch (Json.ParseException e) {
      throw connectCall ? notJellyfin(e) : unexpected(e);
    }
    Map<String, Object> o = Json.obj(v);
    if (o == null) throw connectCall ? notJellyfin(null) : unexpected(null);
    return o;
  }

  static List<Item> parseItems(Map<String, Object> o) { return parseArray(Json.arr(o.get("Items"))); }

  static List<Item> parseArray(List<Object> arr) {
    List<Item> out = new ArrayList<>();
    if (arr == null) return out;
    Set<String> seen = new HashSet<>();
    for (Object v : arr) {
      Map<String, Object> m = Json.obj(v);
      Item it = m == null ? null : parseItem(m);
      if (it != null && seen.add(it.id)) out.add(it);
    }
    return out;
  }

  static Item parseItem(Map<String, Object> o) {
    String id = str(o, "Id");
    if (id.isEmpty()) return null;
    Item it = new Item();
    it.id = id;
    String name = str(o, "Name");
    it.name = name.isEmpty() ? "Untitled" : name;
    it.type = str(o, "Type");
    it.mediaType = str(o, "MediaType");
    it.overview = str(o, "Overview");
    int year = intOr(o, "ProductionYear", 0);
    if (year <= 0) {
      String pd = str(o, "PremiereDate");
      try {
        year = pd.length() >= 4 ? Integer.parseInt(pd.substring(0, 4)) : 0;
      } catch (NumberFormatException e) {
        year = 0;
      }
    }
    it.year = year;
    it.communityRating = dbl(o.get("CommunityRating"));
    it.officialRating = str(o, "OfficialRating");
    Long rt = Json.num(o, "RunTimeTicks");
    it.runTimeTicks = rt == null ? 0 : Math.max(0, rt);
    it.genres = strings(o.get("Genres"));
    it.premiereDate = emptyToNull(str(o, "PremiereDate"));
    it.collectionType = str(o, "CollectionType");
    it.seriesId = emptyToNull(str(o, "SeriesId"));
    it.seriesName = emptyToNull(str(o, "SeriesName"));
    it.seasonId = emptyToNull(str(o, "SeasonId"));
    it.seasonName = emptyToNull(str(o, "SeasonName"));
    it.albumId = emptyToNull(str(o, "AlbumId"));
    it.album = emptyToNull(str(o, "Album"));
    it.albumArtist = emptyToNull(str(o, "AlbumArtist"));
    it.artists = strings(o.get("Artists"));
    it.albumPrimaryTag = emptyToNull(str(o, "AlbumPrimaryImageTag"));
    it.indexNumber = intOr(o, "IndexNumber", -1);
    it.parentIndexNumber = intOr(o, "ParentIndexNumber", -1);
    Map<String, Object> tags = Json.obj(o.get("ImageTags"));
    it.primaryTag = tags == null ? null : emptyToNull(str(tags, "Primary"));
    it.thumbTag = tags == null ? null : emptyToNull(str(tags, "Thumb"));
    it.backdropTags = strings(o.get("BackdropImageTags"));
    it.seriesPrimaryTag = emptyToNull(str(o, "SeriesPrimaryImageTag"));
    it.parentBackdropItemId = emptyToNull(str(o, "ParentBackdropItemId"));
    it.parentBackdropTags = strings(o.get("ParentBackdropImageTags"));
    it.parentThumbItemId = emptyToNull(str(o, "ParentThumbItemId"));
    it.parentThumbTag = emptyToNull(str(o, "ParentThumbImageTag"));
    it.path = emptyToNull(str(o, "Path"));
    Map<String, Object> providers = Json.obj(o.get("ProviderIds"));
    String imdb = null;
    if (providers != null) {
      for (Map.Entry<String, Object> pe : providers.entrySet()) {
        if (pe.getKey().equalsIgnoreCase("Imdb") && pe.getValue() instanceof String v && v.trim().matches("tt\\d+")) imdb = v.trim();
      }
    }
    it.imdbId = imdb;
    Map<String, Object> ud = Json.obj(o.get("UserData"));
    if (ud != null) {
      Long pos = Json.num(ud, "PlaybackPositionTicks");
      double pct = dbl(ud.get("PlayedPercentage"));
      it.userData = new UserData(Boolean.TRUE.equals(ud.get("Played")), pos == null ? 0 : Math.max(0, pos),
          pct, intOr(ud, "UnplayedItemCount", -1));
    }
    it.mediaSources = parseSources(Json.arr(o.get("MediaSources")));
    it.childCount = intOr(o, "ChildCount", -1);
    return it;
  }

  static List<MediaSource> parseSources(List<Object> arr) {
    List<MediaSource> out = new ArrayList<>();
    if (arr == null) return out;
    for (Object v : arr) {
      Map<String, Object> o = Json.obj(v);
      if (o == null) continue;
      String id = str(o, "Id");
      if (id.isEmpty()) continue;
      List<Stream> streams = new ArrayList<>();
      List<Object> sa = Json.arr(o.get("MediaStreams"));
      if (sa != null) {
        for (Object sv : sa) {
          Map<String, Object> so = Json.obj(sv);
          if (so == null || Json.num(so, "Index") == null) continue;
          String title = str(so, "Title");
          if (title.isEmpty()) title = str(so, "DisplayTitle");
          String codec = str(so, "Codec");
          Object text = so.get("IsTextSubtitleStream");
          streams.add(new Stream(intOr(so, "Index", -1), str(so, "Type"), codec, emptyToNull(str(so, "Language")),
              emptyToNull(title), Boolean.TRUE.equals(so.get("IsExternal")), Boolean.TRUE.equals(so.get("IsForced")),
              Boolean.TRUE.equals(so.get("IsDefault")),
              text instanceof Boolean b ? b : isTextSubtitleCodec(codec), emptyToNull(str(so, "DeliveryUrl"))));
        }
      }
      out.add(new MediaSource(id, str(o, "Container"), str(o, "Name"), streams, emptyToNull(str(o, "TranscodingUrl"))));
    }
    return out;
  }

  private static String str(Map<String, Object> o, String key) {
    Object v = o.get(key);
    if (v instanceof String s) return s.trim();
    if (v instanceof Number || v instanceof Boolean) return String.valueOf(v);
    return "";
  }

  private static int intOr(Map<String, Object> o, String key, int def) {
    Long v = Json.num(o, key);
    return v == null ? def : (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, v));
  }

  private static double dbl(Object v) {
    if (v instanceof Number n) {
      double d = n.doubleValue();
      return Double.isNaN(d) ? 0 : d;
    }
    return 0;
  }

  private static List<String> strings(Object v) {
    List<Object> arr = Json.arr(v);
    if (arr == null) return List.of();
    List<String> out = new ArrayList<>();
    for (Object x : arr) {
      if (x instanceof String s && !s.isBlank()) out.add(s.trim());
    }
    return out;
  }

  // ---------------------------------------------------------------------------------------------------------
  // Persistence (jellyfin.properties, owner-only)
  // ---------------------------------------------------------------------------------------------------------

  /** Saved account state: the device id survives sign-out; the session is null when signed out. */
  record Stored(String deviceId, Session session) {}

  static Stored load(Path file) {
    Properties p = new Properties();
    if (Files.isRegularFile(file)) {
      try (InputStream in = Files.newInputStream(file)) {
        p.load(in);
      } catch (IOException | IllegalArgumentException e) {
        System.err.println("Jellyfin: couldn't read saved settings (" + e.getClass().getSimpleName() + ")");
      }
    }
    String deviceId = p.getProperty("deviceId", "").trim();
    if (!deviceId.matches("[A-Za-z0-9-]{8,64}")) deviceId = newDeviceId();
    String server = p.getProperty("server", "").trim();
    String userId = p.getProperty("userId", "").trim();
    String token = p.getProperty("token", "").trim();
    Session s = null;
    if (!server.isEmpty() && !userId.isEmpty() && !token.isEmpty()) {
      try {
        s = new Session(normalizeServer(server), userId, token, p.getProperty("userName", ""), p.getProperty("serverName", ""));
      } catch (JellyfinException ignored) {
        s = null;
      }
    }
    return new Stored(deviceId, s);
  }

  /** Every server signed in to on this device (the current one included), from {@link #saveServers}. */
  static List<Session> loadServers(Path file) {
    Properties p = new Properties();
    List<Session> out = new ArrayList<>();
    if (!Files.isRegularFile(file)) return out;
    try (InputStream in = Files.newInputStream(file)) {
      p.load(in);
    } catch (IOException | IllegalArgumentException e) {
      System.err.println("Jellyfin: couldn't read the saved servers (" + e.getClass().getSimpleName() + ")");
      return out;
    }
    for (int i = 0; ; i++) {
      String server = p.getProperty(i + ".server");
      if (server == null) break;
      String userId = p.getProperty(i + ".userId", "");
      String token = p.getProperty(i + ".token", "");
      if (server.isBlank() || userId.isBlank() || token.isBlank()) continue;
      try {
        out.add(new Session(normalizeServer(server), userId, token, p.getProperty(i + ".userName", ""), p.getProperty(i + ".serverName", "")));
      } catch (JellyfinException ignored) {
        // a malformed entry is skipped
      }
    }
    return out;
  }

  static void saveServers(Path file, List<Session> list) throws IOException {
    Properties p = new Properties();
    for (int i = 0; i < list.size(); i++) {
      Session s = list.get(i);
      p.setProperty(i + ".server", s.server());
      p.setProperty(i + ".userId", s.userId());
      p.setProperty(i + ".token", s.token());
      p.setProperty(i + ".userName", s.userName() == null ? "" : s.userName());
      p.setProperty(i + ".serverName", s.serverName() == null ? "" : s.serverName());
    }
    storePrivate(file, p, "CosmiStream Jellyfin / Emby / Silo servers (contain access tokens; keep private)");
  }

  /** Writes the state with rw------- permissions (temp file + atomic move, so no world-readable window). */
  static void save(Path file, Stored st) throws IOException {
    Properties p = new Properties();
    p.setProperty("deviceId", st.deviceId());
    Session s = st.session();
    if (s != null) {
      p.setProperty("server", s.server());
      p.setProperty("userId", s.userId());
      p.setProperty("token", s.token());
      p.setProperty("userName", s.userName() == null ? "" : s.userName());
      p.setProperty("serverName", s.serverName() == null ? "" : s.serverName());
    }
    storePrivate(file, p, "CosmiStream Jellyfin account (contains an access token; keep private)");
  }

  /** Stores {@code p} with rw------- permissions (temp file + atomic move, so no world-readable window). */
  private static void storePrivate(Path file, Properties p, String comment) throws IOException {
    Path dir = file.toAbsolutePath().getParent();
    Files.createDirectories(dir);
    Path tmp;
    try {
      tmp = Files.createTempFile(dir, ".jellyfin-", ".tmp",
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    } catch (UnsupportedOperationException e) {
      tmp = Files.createTempFile(dir, ".jellyfin-", ".tmp");
    }
    try {
      try (OutputStream out = Files.newOutputStream(tmp)) {
        p.store(out, comment);
      }
      Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      try {
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
      } catch (UnsupportedOperationException ignored) {}
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  static String newDeviceId() {
    byte[] b = new byte[16];
    new SecureRandom().nextBytes(b);
    StringBuilder sb = new StringBuilder("cosmistream-");
    for (byte x : b) sb.append(String.format("%02x", x & 0xff));
    return sb.toString();
  }

  /** This computer's host name for the Device field (no network lookup). */
  static String hostName() {
    String h = System.getenv("HOSTNAME");
    if (h == null || h.isBlank()) {
      try {
        h = Files.readString(Paths.get("/etc/hostname")).trim();
      } catch (IOException | RuntimeException e) {
        h = null;
      }
    }
    if (h == null || h.isBlank()) h = Platform.displayName() + " desktop";
    return h.length() > 64 ? h.substring(0, 64) : h;
  }
}
