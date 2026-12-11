package info.rex.libre.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DecisionTest {
    private val office = Profile("office", "wireguard", "1")
    private val lab = Profile("lab", "wireguard", "2")

    private fun situation(
        vararg values: Pair<String, Any?>,
        profiles: List<Profile> = listOf(office, lab),
        running: Profile? = null,
        userChoice: String? = null,
        userDisconnected: Boolean = false,
        alwaysOn: Boolean = false,
    ) = Situation(
        // A managed device: restrictive defaults apply.
        ManagedConfig.parse(mapOf("tunnels" to emptyList<Any>(), *values)) { null },
        profiles, running, userChoice, userDisconnected, alwaysOn,
    )

    @Test
    fun newConfigurationAloneDoesNotConnect() {
        assertEquals(Action.Keep, decide(situation(), Trigger.ConfigChanged))
    }

    @Test
    fun autoConnectStartsTheFirstTunnel() {
        assertEquals(Action.Start(office), decide(situation("auto_connect" to true), Trigger.ConfigChanged))
        assertEquals(Action.Start(office), decide(situation("auto_connect" to true), Trigger.Boot))
    }

    @Test
    fun alwaysOnConnectsWithoutAutoConnect() {
        assertEquals(Action.Start(office), decide(situation(), Trigger.AlwaysOn))
        // Configuration arriving after the system already started the service.
        assertEquals(Action.Start(office), decide(situation(alwaysOn = true), Trigger.ConfigChanged))
    }

    @Test
    fun activeTunnelSelects() {
        assertEquals(Action.Start(lab), decide(situation("active_tunnel" to "lab"), Trigger.AlwaysOn))
    }

    @Test
    fun missingActiveTunnelConnectsNowhere() {
        assertEquals(Action.Keep, decide(situation("active_tunnel" to "gone"), Trigger.AlwaysOn))
        assertEquals(Action.Stop("removed"), decide(situation("active_tunnel" to "gone", running = office), Trigger.ConfigChanged))
    }

    @Test
    fun updateRestartsAndSameContentDoesNot() {
        assertEquals(Action.Keep, decide(situation(running = office), Trigger.ConfigChanged))
        val old = office.copy(config = "old")
        assertEquals(Action.Start(office), decide(situation(running = old), Trigger.ConfigChanged))
    }

    @Test
    fun revocationStops() {
        assertEquals(Action.Stop("removed"), decide(situation(profiles = emptyList(), running = office), Trigger.ConfigChanged))
    }

    @Test
    fun onlyTheSlotOwnerRunsAVpn() {
        for (owner in listOf("embedded", "external", "none")) {
            val values = arrayOf<Pair<String, Any?>>("slot_owner" to owner, "auto_connect" to true)
            assertEquals(Action.Keep, decide(situation(*values), Trigger.AlwaysOn))
            assertEquals(Action.Stop("not_slot_owner"), decide(situation(*values, running = office), Trigger.ConfigChanged))
            assertEquals(Action.Reject("not_slot_owner"), decide(situation(*values), Trigger.UserConnect("office")))
        }
    }

    @Test
    fun switchingNeedsPermission() {
        assertEquals(Action.Reject("switch_not_allowed"), decide(situation(), Trigger.UserConnect("lab")))
        assertEquals(Action.Start(office), decide(situation(), Trigger.UserConnect("office")))
        assertEquals(Action.Start(lab), decide(situation("allow_switch" to true, running = office), Trigger.UserConnect("lab")))
        assertEquals(Action.Reject("unknown_tunnel"), decide(situation(), Trigger.UserConnect("nope")))
    }

    @Test
    fun userChoiceIsKeptOnlyWhileSwitchingIsAllowed() {
        val allowed = situation("allow_switch" to true, running = lab, userChoice = "lab")
        assertEquals(Action.Keep, decide(allowed, Trigger.ConfigChanged))
        val withdrawn = situation(running = lab, userChoice = "lab")
        assertEquals(Action.Start(office), decide(withdrawn, Trigger.ConfigChanged))
    }

    @Test
    fun disconnectNeedsPermission() {
        assertEquals(Action.Reject("disconnect_not_allowed"), decide(situation(running = office), Trigger.UserDisconnect))
        assertEquals(Action.Stop("user"), decide(situation("allow_user_disconnect" to true, running = office), Trigger.UserDisconnect))
    }

    @Test
    fun userDisconnectLastsUntilReboot() {
        val held = situation("allow_user_disconnect" to true, "auto_connect" to true, userDisconnected = true)
        assertEquals(Action.Keep, decide(held, Trigger.ConfigChanged))
        assertEquals(Action.Start(office), decide(held, Trigger.Boot))
        // The administrator withdrew the permission.
        val withdrawn = situation("auto_connect" to true, userDisconnected = true)
        assertEquals(Action.Start(office), decide(withdrawn, Trigger.ConfigChanged))
    }

    @Test
    fun nothingToSelectWithoutProfiles() {
        assertNull(selectProfile(situation().config, emptyList(), null))
    }
}
