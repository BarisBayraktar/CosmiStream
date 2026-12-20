package app.cosmistream.kodi
interface KodiGateway { suspend fun ping():Boolean; suspend fun moviesJson():String; suspend fun episodesJson():String; suspend fun open(url:String) }
