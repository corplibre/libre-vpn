package info.rex.libre.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserProfilesTest {
    private val office = Profile("office", "wireguard", "delivered")
    private val home = Profile("home", "wireguard", "own")

    private fun config(vararg values: Pair<String, Any?>) = ManagedConfig.parse(mapOf(*values)) { null }

    @Test
    fun unmanagedDeviceOffersOwnProfiles() {
        assertEquals(listOf(home), effectiveProfiles(emptyList(), listOf(home), config()))
    }

    @Test
    fun managedDeviceHidesOwnProfilesUnlessAllowed() {
        val closed = config("active_tunnel" to "office")
        val open = config("allow_user_profiles" to true)
        assertEquals(listOf(office), effectiveProfiles(listOf(office), listOf(home), closed))
        assertEquals(listOf(office, home), effectiveProfiles(listOf(office), listOf(home), open))
    }

    @Test
    fun deliveredProfileWinsOverOwnOneOfTheSameName() {
        val mine = office.copy(config = "own")
        assertEquals(listOf(office), effectiveProfiles(listOf(office), listOf(mine), config()))
    }

    @Test
    fun importIsRefusedWhenPolicyNameOrContentForbidIt() {
        val managed = config("auto_connect" to true)
        assertEquals("import_not_allowed", importProblem(home, emptyList(), managed) { null })
        assertEquals("missing_name", importProblem(home.copy(name = ""), emptyList(), config()) { null })
        assertEquals("duplicate_name", importProblem(home, listOf(home), config()) { null })
        assertEquals("bad_config", importProblem(home, emptyList(), config()) { "bad_config" })
        assertNull(importProblem(home, listOf(office), config()) { null })
    }
}
