package app.cosmistream.search

data class TorrentSearchResult(val title:String, val infoHash:String?, val magnet:String?, val sizeBytes:Long?, val seeders:Int?, val leechers:Int?, val source:String, val detailsUrl:String?=null)
interface TorrentSearchProvider { val id:String; suspend fun search(query:String, limit:Int=30):List<TorrentSearchResult> }
