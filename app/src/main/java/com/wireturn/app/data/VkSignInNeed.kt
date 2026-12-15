package com.wireturn.app.data

/**
 * What a profile still needs from VK before it can join a call, now that VK lets no anonymous
 * guests in - shown on the home screen like a pending captcha, so a profile imported from a link
 * or a subscription says so before the first connect fails on it.
 */
enum class VkSignInNeed {
    /** The app WebViews' VK session: qWDTT's account mode, FreeTurn 5.0+ over VK Calls, Turnable's VK platform. */
    Session,

    /** An access token: CSQTT's account mode or qWDTT's "by token", none in the profile or the settings. */
    Token
}

/** [signedIn]: VkLoginActivity.isSignedIn() - the session lives in the WebViews' cookie jar. */
fun ClientConfig.vkSignInNeed(signedIn: Boolean): VkSignInNeed? = when (val k = kernelConfig) {
    // WorkSpace links are joined as a guest of WorkSpace's own.
    is KernelConfig.FreeTurn -> VkSignInNeed.Session.takeIf {
        !k.config.isDirect && !k.config.usesWorkspace && !signedIn
    }
    // On a credentials service the calls are joined by the service, not the app.
    is KernelConfig.Qwdtt -> when {
        !k.config.joinsAsVkAccount() -> null
        k.config.vkByToken -> VkSignInNeed.Token.takeIf {
            (withVkDefaults().kernelConfig as KernelConfig.Qwdtt).config.profileToken().isEmpty()
        }

        else -> VkSignInNeed.Session.takeIf { !signedIn }
    }
    // withVkDefaults: a blank token runs with the settings' one.
    is KernelConfig.Csqtt -> VkSignInNeed.Token.takeIf {
        k.config.accountMode() &&
                (withVkDefaults().kernelConfig as KernelConfig.Csqtt).config.profileToken()
                    .isEmpty()
    }

    // Only VK's platforms to go through: it's VK with the user's account, or nothing.
    is KernelConfig.Turnable -> VkSignInNeed.Session.takeIf { k.config.needsVkAccount && !signedIn }

    else -> null
}
