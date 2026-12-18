package com.picosharedscreen.spatialsync.platform

import com.picosharedscreen.spatialsync.sync.DiscoveredCinemaRoom
import com.picosharedscreen.spatialsync.sync.SyncState

/** Entry points shared by the control window, launcher and debug commands. */
object CinemaSession {
    fun host() {
        if (SyncState.role == "sender") return
        NativeVideoSyncPlayer.stopAndRelease()
        SyncState.enterHost()
    }

    fun browse() {
        if (SyncState.role == "receiver") return
        NativeVideoSyncPlayer.stopAndRelease()
        SyncState.enterViewer()
    }

    fun join(room: DiscoveredCinemaRoom) {
        NativeVideoSyncPlayer.stopAndRelease()
        SyncState.joinDiscoveredRoom(room)
    }

    fun finishWatching(message: String) {
        host()
        SyncState.issueCommand("show_hub")
        SyncState.showToast(message)
    }

    fun leave() {
        if (SyncState.role != "receiver") return
        NativeVideoSyncPlayer.stopAndRelease()
        SyncState.leaveRoom()
        SyncState.issueCommand("show_hub")
    }
}
