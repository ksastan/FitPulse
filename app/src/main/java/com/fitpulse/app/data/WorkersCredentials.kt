package com.fitpulse.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.fitpulse.app.ai.AnalysisFailure
import com.fitpulse.app.ai.WorkersAi
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Separate from legacy GLM preferences. Never repurpose a token issued for another provider. */
internal class WorkersCredentials(
    context: Context, private val alias: String = "fitpulse-workers-ai-v1"
) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "$alias.bin"))

    fun configured() = file.baseFile.exists()

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun save(account: String, token: String) {
        require(WorkersAi.validAccount(account) && WorkersAi.validToken(token))
        val key = store().getKey(alias, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        val payload = cipher.iv + cipher.doFinal((account + token).toByteArray())
        val output = file.startWrite()
        try {
            output.write(payload)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }

    fun read(): Pair<String, String> = try {
        val payload = file.readFully()
        val key = store().getKey(alias, null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, payload, 0, 12))
        val value = cipher.doFinal(payload, 12, payload.size - 12).decodeToString()
        value.take(32) to value.drop(32)
    } catch (_: Exception) {
        throw AnalysisFailure("Настрой подключение Workers AI заново на этом телефоне.")
    }

    fun clear() {
        file.delete()
        store().deleteEntry(alias)
    }
}
