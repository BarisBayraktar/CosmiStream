package app.cosmistream.jellyfin
import app.cosmistream.model.MediaItem
interface JellyfinGateway { suspend fun authenticate(server:String,user:String,password:String):Boolean; suspend fun libraries():List<String>; suspend fun recentlyAdded():List<MediaItem>; suspend fun playbackUrl(itemId:String):String }
