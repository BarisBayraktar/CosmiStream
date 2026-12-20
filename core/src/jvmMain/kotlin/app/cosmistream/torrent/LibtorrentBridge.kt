package app.cosmistream.torrent
/**
 * Boundary for the native libtorrent worker. The worker owns piece selection, sequential download,
 * seek reprioritisation and a loopback HTTP range server. Keeping JNI/process code behind this
 * interface lets Android use jlibtorrent while GNU/Linux can use libtorrent-rasterbar.
 */
interface NativeTorrentWorker { fun addMagnet(uri:String):String; fun addTorrent(bytes:ByteArray):String; fun files(session:String):List<TorrentFile>; fun select(session:String,index:Int); fun seek(session:String,index:Int,offset:Long); fun url(session:String,index:Int):String; fun remove(session:String) }
class LibtorrentEngine(private val worker:NativeTorrentWorker):TorrentEngine {
 override suspend fun openMagnet(uri:String): TorrentSession = Session(worker,worker.addMagnet(uri))
 override suspend fun openTorrent(bytes:ByteArray): TorrentSession = Session(worker,worker.addTorrent(bytes))
 private class Session(val w:NativeTorrentWorker,val id:String):TorrentSession { override val files get()=w.files(id); override suspend fun prioritize(fileIndex:Int)=w.select(id,fileIndex); override suspend fun seek(fileIndex:Int,offset:Long)=w.seek(id,fileIndex,offset); override suspend fun streamUrl(fileIndex:Int)=w.url(id,fileIndex); override suspend fun close()=w.remove(id) }
}
