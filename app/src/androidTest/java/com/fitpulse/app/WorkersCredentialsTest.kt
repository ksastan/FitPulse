package com.fitpulse.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fitpulse.app.data.WorkersCredentials
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WorkersCredentialsTest {
    @Test fun encryptedAccountRoundTripAndRemoval() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "fitpulse-test-" + UUID.randomUUID()
        val credentials = WorkersCredentials(context, alias)
        val id = "b".repeat(32)
        val token = "synthetic-token-for-local-test-only"
        try {
            assertFalse(credentials.configured())
            credentials.save(id, token)
            val file = File(context.noBackupFilesDir, "$alias.bin")
            assertFalse(file.readText().contains(token))
            assertEquals(id to token, WorkersCredentials(context, alias).read())
            credentials.save(id, token + "2")
            assertEquals(id to token + "2", credentials.read())
            credentials.clear()
            assertFalse(file.exists())
            assertTrue(runCatching { credentials.read() }.isFailure)
        } finally {
            if (credentials.configured()) credentials.clear()
        }
    }
}
