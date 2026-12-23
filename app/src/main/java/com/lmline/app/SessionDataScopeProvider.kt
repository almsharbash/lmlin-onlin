package com.lmline.app

import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * Runtime data namespace selector.
 *
 * Authenticated scopes may only be activated with a verified UUID subject
 * supplied by a future trusted authentication layer. This class does not
 * authenticate users or create sessions by itself.
 */
class SessionDataScopeProvider(
    initialScopeId: String = LocalDataScope.DEVICE_LOCAL
) : LocalDataScopeProvider {
    private val activeScope = AtomicReference(validateScope(initialScopeId))

    override fun currentScopeId(): String = activeScope.get()

    fun activateDeviceLocal() {
        activeScope.set(LocalDataScope.DEVICE_LOCAL)
    }

    /**
     * Call only after the authentication layer has verified the identity token.
     * The user ID is the validated UUID subject, never a display name or user input.
     */
    fun activateVerifiedAccount(userId: String) {
        val normalizedId = userId.trim().lowercase()
        require(UUID_PATTERN.matches(normalizedId)) { "Verified account ID must be a canonical UUID" }
        activeScope.set("account:$normalizedId")
    }

    private fun validateScope(scopeId: String): String {
        require(scopeId == LocalDataScope.DEVICE_LOCAL || scopeId.startsWith("account:")) {
            "Unsupported data scope"
        }
        if (scopeId.startsWith("account:")) {
            val userId = scopeId.removePrefix("account:")
            require(UUID_PATTERN.matches(userId)) { "Account scope must contain a canonical UUID" }
        }
        return scopeId
    }

    private companion object {
        val UUID_PATTERN = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    }
}
