package app.cosmistream.watchtogether

data class SyncplayRoom(val server:String, val room:String, val username:String, val password:String?=null)
interface WatchTogetherClient { fun join(room:SyncplayRoom, mediaPath:String?=null); fun leave(); val running:Boolean }
