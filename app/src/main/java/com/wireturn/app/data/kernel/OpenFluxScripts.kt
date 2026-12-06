package com.wireturn.app.data.kernel

import com.wireturn.app.kernel.KernelCommandContext
import java.io.File

/**
 * OpenFlux's JS transports ([OpenFluxConfig.SCRIPT_TRANSPORTS]): signed `.flux` packages from
 * OpenFluxTeam/OpenFluxTransports, bundled in assets/openflux/scripts (scripts/update-openflux-scripts.sh
 * refreshes them). The core runs one as `--transport script --script-path <file> --script-pubkey
 * <key>` and checks its signature against that key on every load, so a file swapped on disk
 * doesn't run - nothing here is a trust shortcut. Updates come with the app for now.
 */
object OpenFluxScripts {
    /**
     * The key the bundled packages are signed with: p1neappleXpress/OpenFlux's, which the core
     * still lists as official (external/openflux transport/script/trust.go, upstreamKeyHex) - not
     * OpenFluxTeam's own OfficialKeyHex, which these releases don't verify under. The refresh
     * script checks every package against it.
     */
    const val SIGNING_KEY = "d8bf9c958b994c2faab886cade5f28213f254911f87abe5e34756a289ae91354"

    private const val ASSET_DIR = "openflux/scripts"
    private const val DIR = "openflux-scripts"

    /** Where the core reads [id]'s package from. */
    fun file(filesDir: File, id: String) = File(File(filesDir, DIR), "$id.flux")

    /**
     * Puts the bundled package for [id] where the core reads it - unless the same bytes are there
     * already (a few KB, compared whole). Null if this build has no such package. Blocking.
     */
    fun install(ctx: KernelCommandContext, id: String): File? {
        val bundled = ctx.openAsset("$ASSET_DIR/$id.flux")?.use { it.readBytes() } ?: return null
        val target = file(ctx.filesDir, id)
        if (target.isFile && target.readBytes().contentEquals(bundled)) return target
        val dir = target.parentFile ?: return null
        dir.mkdirs()
        val tmp = File(dir, "$id.flux.tmp")
        tmp.writeBytes(bundled)
        // rename(2): the core never sees half a file.
        return target.takeIf { tmp.renameTo(it) }
    }
}
