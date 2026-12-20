package app.cosmistream.torrent
interface TorrentEngine { suspend fun openMagnet(uri:String):TorrentSession; suspend fun openTorrent(bytes:ByteArray):TorrentSession }
interface TorrentSession { val files:List<TorrentFile>; suspend fun prioritize(fileIndex:Int); suspend fun seek(fileIndex:Int,offset:Long); suspend fun streamUrl(fileIndex:Int):String; suspend fun close() }
data class TorrentFile(val index:Int,val path:String,val size:Long,val video:Boolean)
