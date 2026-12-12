package info.rex.libre.vpn.core

/**
 * Profiles added by the person using the device. They are kept apart from delivered ones:
 * a delivery never edits or removes them, and they are offered only while policy allows it.
 */
fun effectiveProfiles(delivered: List<Profile>, added: List<Profile>, config: ManagedConfig): List<Profile> {
    if (!config.allowUserProfiles) return delivered
    // A delivered profile of the same name hides the user's one until it is gone again.
    return delivered + added.filter { own -> delivered.none { it.name == own.name } }
}

/** Returns an error code if [profile] cannot be added, or null. */
fun importProblem(
    profile: Profile,
    existing: List<Profile>,
    config: ManagedConfig,
    validate: (Profile) -> String?,
): String? = when {
    !config.allowUserProfiles -> "import_not_allowed"
    profile.name.isEmpty() -> "missing_name"
    existing.any { it.name == profile.name } -> "duplicate_name"
    else -> validate(profile)
}
