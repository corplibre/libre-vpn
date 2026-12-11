package info.rex.libre.vpn.core

/** Why the app is re-evaluating what the tunnel should be doing. */
sealed interface Trigger {
    data object ConfigChanged : Trigger
    data object Boot : Trigger
    /** The system started the VPN service because the app is the always-on VPN. */
    data object AlwaysOn : Trigger
    data class UserConnect(val name: String) : Trigger
    data object UserDisconnect : Trigger
}

sealed interface Action {
    /** Bring this profile up, replacing whatever is running. */
    data class Start(val profile: Profile) : Action
    data class Stop(val reason: String) : Action
    data object Keep : Action
    /** A user request that policy does not allow. */
    data class Reject(val reason: String) : Action
}

data class Situation(
    val config: ManagedConfig,
    val profiles: List<Profile>,
    val running: Profile?,
    val userChoice: String?,
    val userDisconnected: Boolean,
    val alwaysOn: Boolean,
)

/** The profile that should be used: the user's choice if allowed, else the administrator's. */
fun selectProfile(config: ManagedConfig, profiles: List<Profile>, userChoice: String?): Profile? {
    if (config.allowSwitch) {
        profiles.firstOrNull { it.name == userChoice }?.let { return it }
    }
    // A named but missing tunnel selects nothing: never connect somewhere the admin did not mean.
    val named = config.activeTunnel ?: return profiles.firstOrNull()
    return profiles.firstOrNull { it.name == named }
}

fun decide(situation: Situation, trigger: Trigger): Action = with(situation) {
    if (config.slotOwner != SlotOwner.VPN_APP) {
        return when {
            running != null -> Action.Stop("not_slot_owner")
            trigger is Trigger.UserConnect -> Action.Reject("not_slot_owner")
            else -> Action.Keep
        }
    }
    val selected = selectProfile(config, profiles, userChoice)
    when (trigger) {
        is Trigger.UserConnect -> {
            val wanted = profiles.firstOrNull { it.name == trigger.name }
                ?: return Action.Reject("unknown_tunnel")
            if (!config.allowSwitch && wanted.name != selected?.name) {
                return Action.Reject("switch_not_allowed")
            }
            if (wanted == running) Action.Keep else Action.Start(wanted)
        }
        Trigger.UserDisconnect -> when {
            !config.allowUserDisconnect -> Action.Reject("disconnect_not_allowed")
            running != null -> Action.Stop("user")
            else -> Action.Keep
        }
        Trigger.ConfigChanged, Trigger.Boot, Trigger.AlwaysOn -> when {
            selected == null -> if (running != null) Action.Stop("removed") else Action.Keep
            running != null -> if (running == selected) Action.Keep else Action.Start(selected)
            else -> {
                // A disconnect by the user lasts until reboot, if they were allowed to do it.
                val held = userDisconnected && config.allowUserDisconnect && trigger == Trigger.ConfigChanged
                val wanted = alwaysOn || trigger == Trigger.AlwaysOn || config.autoConnect
                if (wanted && !held) Action.Start(selected) else Action.Keep
            }
        }
    }
}
