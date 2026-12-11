package com.wireturn.app

import com.wireturn.app.viewmodel.VpnState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object VpnServiceState {
    private val _state = MutableStateFlow<VpnState>(VpnState.Idle)
    val state = _state.asStateFlow()

    fun updateStatus(newStatus: VpnState) {
        _state.value = newStatus
    }

    // The user stopped the VPN themselves (its notification) - a subscription's vpn-enable would
    // bring it straight back up: set aside until a profile is started again (CoreService.start)
    // or the user turns VPN mode on. See AppPreferences.vpnSettingsFlow.
    private val _subscriptionVpnPaused = MutableStateFlow(false)
    val subscriptionVpnPaused = _subscriptionVpnPaused.asStateFlow()

    fun setSubscriptionVpnPaused(paused: Boolean) {
        _subscriptionVpnPaused.value = paused
    }

    // Another app took the VPN over, or it was disconnected in the system settings
    // (HevVpnService.onRevoke): VpnSupervisor must not bring the VPN back up - the consent is gone,
    // so it would only fail and retry. Cleared by the next start (CoreService.start, an always-on
    // start) or by VPN mode being turned on (AppPreferences.setVpnEnabled).
    private val _revoked = MutableStateFlow(false)
    val revoked = _revoked.asStateFlow()

    fun setRevoked(revoked: Boolean) {
        _revoked.value = revoked
    }
}
