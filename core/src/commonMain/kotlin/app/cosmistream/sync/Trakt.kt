package app.cosmistream.sync
import app.cosmistream.model.*
interface MediaSyncProvider { suspend fun watchlist():List<MediaItem>; suspend fun history():List<MediaItem>; suspend fun calendar(startEpochMs:Long,days:Int):List<CalendarEntry>; suspend fun updatePlayback(state:PlaybackState) }
data class TokenSet(val accessToken:String,val refreshToken:String,val expiresAtEpochMs:Long)
interface TraktAuth { fun authorizationUrlPkce(codeChallenge:String,state:String):String; suspend fun exchangeCode(code:String,codeVerifier:String):TokenSet; suspend fun refresh(refreshToken:String):TokenSet }
