package com.picosharedscreen.spatialsync.sync

import org.junit.Assert.*
import org.junit.Test

class CinemaSessionTest {
    private val room = DiscoveredCinemaRoom(
        "10000000-0000-0000-0000-000000000001", "4829", "客厅", "房主", "样片", "192.168.0.2", 48486
    )

    @Test fun joiningDoesNotAnnounceSuccessBeforeHostHeartbeat() {
        SyncState.roomParticipants = listOf(RoomParticipant("old", "旧设备", "sender", true, "", "", true))
        SyncState.cloneLifecycle = CloneLifecycle.ACTIVE
        SyncState.joinDiscoveredRoom(room)
        assertFalse(SyncState.toastMessage.contains("已加入"))
        assertFalse(SyncState.hostAlive)
        assertEquals(0, SyncState.partnerCount())
        assertEquals(CloneLifecycle.INACTIVE, SyncState.cloneLifecycle)
    }

    private val screening = room.copy(open = true, showingId = "first", playing = false)

    @Test fun idleHostsSelfAndDuplicatesAreNeverExtraChoices() {
        val self = screening.copy(roomId = "me")
        val paused = screening.copy(hostIp = "192.168.0.3")
        assertEquals(listOf(screening), activeScreenings("me", listOf(room, self, screening, paused)))
        assertEquals(screening, autoWatch(listOf(screening), emptySet(), emptySet()))
    }

    @Test fun multipleFilmsNeedUniqueSpatialEvidence() {
        val other = screening.copy(roomId = "other")
        val choices = listOf(screening, other)
        assertNull(autoWatch(choices, emptySet(), emptySet()))
        assertNull(autoWatch(choices, setOf(room.roomId, "other"), emptySet()))
        assertEquals(other, autoWatch(choices, setOf("other"), emptySet()))
    }

    @Test fun leavingStopsAutoReturnUntilNextScreening() {
        SyncState.enterHost()
        SyncState.joinDiscoveredRoom(screening)
        SyncState.leaveRoom()
        assertEquals("sender", SyncState.role)
        assertNull(autoWatch(listOf(screening), emptySet(), SyncState.dismissed))
        val next = screening.copy(showingId = "second")
        assertEquals(next, autoWatch(listOf(next), emptySet(), SyncState.dismissed))
    }

    @Test fun endingProjectionLetsTheOtherPersonHostNext() {
        SyncState.enterHost()
        SyncState.hostScreenActive = true
        SyncState.nativeVideoMediaId = "last-film"
        SyncState.nativeVideoPrepared = true
        SyncState.nativeVideoRemoteUrl = "bundled://cinema_demo"
        SyncState.nativeVideoTitle = "last-film"
        SyncState.endProjection()
        assertEquals("", SyncState.nativeVideoTitle)
        assertTrue(SyncState.canAutoWatch())
    }

    @Test fun autoWatchNeverTakesOverDuringSelectionOrProjection() {
        SyncState.enterHost()
        assertTrue(SyncState.canAutoWatch())
        SyncState.pickingFile = true
        assertFalse(SyncState.canAutoWatch())
        SyncState.pickingFile = false
        SyncState.hostScreenActive = true
        assertFalse(SyncState.canAutoWatch())
        SyncState.hostScreenActive = false
        SyncState.sourceDrawerOpen = true
        assertFalse(SyncState.canAutoWatch())
        SyncState.sourceDrawerOpen = false
    }

    @Test fun offlineAndReconnectRequireFreshEvidenceFromSelectedRoom() {
        SyncState.joinDiscoveredRoom(room)
        val snap = RoomPresenceSnapshot(room.roomId, room.roomCode, room.roomName, "房主", true, emptyList())
        SyncState.updateViewerPresence(snap.copy(roomId = "unrelated"), 100)
        assertFalse(SyncState.hostAlive)
        SyncState.updateViewerPresence(snap, 200)
        assertTrue(SyncState.hostAlive)
        SyncState.viewerSharedVisible = true
        SyncState.updateViewerPresence(null, 1000)
        assertTrue(SyncState.viewerSharedVisible)
        SyncState.updateViewerPresence(null, 9000)
        assertFalse(SyncState.viewerSharedVisible)
        assertFalse(SyncState.hostAlive)
        SyncState.updateViewerPresence(snap, 10000)
        assertTrue(SyncState.hostAlive)
        SyncState.updateViewerPresence(snap.copy(hostAlive = false), 11000)
        assertFalse(SyncState.hostAlive)
        SyncState.leaveRoom()
        SyncState.updateViewerPresence(snap, 12000)
        assertFalse(SyncState.hostAlive)
    }

    @Test fun returningToHostCannotPublishToPreviousPartner() {
        SyncState.enterHost()
        val ownId = SyncState.roomId
        val ownCode = SyncState.roomCode
        assertNotEquals(DEFAULT_ROOM_UUID, ownId)
        assertTrue(ownCode.matches(Regex("[0-9]{4}")))
        SyncState.joinDiscoveredRoom(room)
        SyncState.enterHost()
        assertTrue(SyncState.useEmbeddedHub)
        assertEquals(DEFAULT_HUB_HOST, SyncState.hubHost)
        assertEquals(ownId, SyncState.roomId)
        assertEquals(ownCode, SyncState.roomCode)
        assertFalse(SyncState.hostScreenActive)
    }
}
