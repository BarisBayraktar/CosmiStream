package app.cosmistream.profile

data class Profile(val id: String, val name: String, val kids: Boolean = false, val pinHash: String? = null)
interface ProfileStore { suspend fun profiles(): List<Profile>; suspend fun save(profile: Profile); suspend fun active(): Profile?; suspend fun activate(id: String) }
