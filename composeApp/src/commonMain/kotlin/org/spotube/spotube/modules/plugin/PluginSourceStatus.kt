package org.spotube.spotube.modules.plugin

enum class PluginObservation { NotObserved, Checking, Running, Unavailable }

data class PluginAuthState(
    val requiresAuth: Boolean = false,
    val isLoggedIn: Boolean = false,
    val observation: PluginObservation = PluginObservation.NotObserved,
)

internal enum class PluginSourceStatus {
    NotInstalled, NotSelected, Checking, Ready, SignInRequired, SignedIn, Unavailable,
}

/** Reports only known facts about the installed plugin and its current runtime, not service reachability. */
internal fun pluginSourceStatus(installed: Boolean, selected: Boolean, auth: PluginAuthState): PluginSourceStatus =
    when {
        !installed -> PluginSourceStatus.NotInstalled
        !selected -> PluginSourceStatus.NotSelected
        auth.observation == PluginObservation.Unavailable -> PluginSourceStatus.Unavailable
        auth.observation != PluginObservation.Running -> PluginSourceStatus.Checking
        !auth.requiresAuth -> PluginSourceStatus.Ready
        auth.isLoggedIn -> PluginSourceStatus.SignedIn
        else -> PluginSourceStatus.SignInRequired
    }
