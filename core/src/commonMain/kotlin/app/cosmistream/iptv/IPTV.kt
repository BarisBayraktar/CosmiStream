package app.cosmistream.iptv

data class IptvSource(val id:String,val name:String,val playlistUrl:String,val epgUrl:String?=null,val userAgent:String?=null,val enabled:Boolean=true)
data class IptvChannel(val id:String,val name:String,val streamUrl:String,val group:String?=null,val logoUrl:String?=null,val tvgId:String?=null,val tvgName:String?=null,val catchup:String?=null,val catchupSource:String?=null)
data class EpgProgramme(val channelId:String,val startEpochMillis:Long,val stopEpochMillis:Long,val title:String,val description:String?=null)
interface IptvProvider { suspend fun channels(source:IptvSource):List<IptvChannel>; suspend fun epg(source:IptvSource):List<EpgProgramme> }
data class ProfileIptvSettings(val sources:List<IptvSource> = emptyList(),val favoriteChannelIds:Set<String> = emptySet(),val hiddenGroups:Set<String> = emptySet())
