package cn.edu.haust.campusassistant.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CredentialsStoreTest {
    private class FakeStorage : CredentialStorage {
        private val map = mutableMapOf<CredentialSlot, SavedCredentials>()
        override fun read(slot: CredentialSlot): SavedCredentials? = map[slot]
        override fun write(slot: CredentialSlot, credentials: SavedCredentials) {
            map[slot] = credentials
        }
        override fun clear(slot: CredentialSlot) {
            map.remove(slot)
        }
    }

    @Test
    fun chaoxingFallsBackToV1AndWritesToV2() {
        val storage = FakeStorage()
        storage.write(CredentialSlot.CHAOXING_V1, SavedCredentials("13800138000", "secret-v1"))
        val store = CredentialsStore(storage)

        assertEquals("13800138000", store.readChaoxing()?.username)

        store.writeChaoxing("13900139000", "secret-v2")
        assertEquals("13900139000", store.readChaoxing()?.username)

        store.clearChaoxing()
        assertNull(store.readChaoxing())
    }

    @Test
    fun inspectLegacyStatusRedactsUsernameAndHidesPassword() {
        val storage = FakeStorage()
        storage.write(CredentialSlot.SCHOOL, SavedCredentials("221401010123", "my-password"))
        val store = CredentialsStore(storage)

        val status = store.inspectLegacyStatus()
        assertEquals(CredentialState.AVAILABLE, status.school.state)
        assertEquals("2••••3", status.school.maskedUsername)
        assertEquals("SavedCredentials(redacted)", SavedCredentials("221401010123", "my-password").toString())
    }

    @Test
    fun casIdTokenRoundTripsRedactsAndClearsWithSchool() {
        val storage = FakeStorage()
        val store = CredentialsStore(storage)
        val savedAt = 1_700_000_000_000L

        store.writeCasIdToken("221401010123", "tok-secret-value", savedAt)
        val token = store.readCasIdToken()
        assertEquals("221401010123", token?.username)
        assertEquals("tok-secret-value", token?.token)
        assertEquals(savedAt, token?.savedAtMs)
        assertEquals("SavedCasToken(redacted)", token.toString())

        store.clearSchool()
        assertNull(store.readCasIdToken())
    }
}
