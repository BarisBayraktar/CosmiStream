package app.cosmistream.addon
import app.cosmistream.model.*

enum class AddonPermission { NETWORK, TORRENT, LOCAL_FILES, JELLYFIN, KODI }
data class AddonManifest(val id:String,val name:String,val version:String,val resources:Set<String>,val types:Set<String>,val permissions:Set<AddonPermission> = setOf(AddonPermission.NETWORK))
data class StreamCandidate(val name:String,val url:String?=null,val infoHash:String?=null,val fileIdx:Int?=null,val behaviorHints:Map<String,String> = emptyMap())
data class SubtitleCandidate(val id:String,val url:String,val lang:String?=null)
interface CatalogAddon { suspend fun catalog(type:String,id:String,extra:Map<String,String> = emptyMap()):List<MediaItem> }
interface MetadataAddon { suspend fun meta(type:String,id:String):MediaItem? }
interface StreamAddon { suspend fun streams(type:String,id:String):List<StreamCandidate> }
interface SubtitleAddon { suspend fun subtitles(type:String,id:String):List<SubtitleCandidate> }
interface AddonClient: CatalogAddon, MetadataAddon, StreamAddon, SubtitleAddon { val manifest: AddonManifest }

// WebSourceScrapers (factory for web-source addon clients) lives in WebSourceScrapers.kt.
