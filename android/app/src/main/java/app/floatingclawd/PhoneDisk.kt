package app.floatingclawd

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Two private files: the list as JSON, and the session encrypted with a key that never leaves the phone's keystore. */
class PhoneDisk(context: Context) : Disk {
    private val saved = AtomicFile(File(context.filesDir, "list.json"))
    private val session = AtomicFile(File(context.filesDir, "session.bin"))

    override fun readSaved(): Saved = try {
        JSON.decodeFromString(saved.readFully().decodeToString())
    } catch (e: IOException) { Saved() // first run
    } catch (e: IllegalArgumentException) { Saved() } // unreadable: the server still has the list

    override fun writeSaved(s: Saved) = write(saved, JSON.encodeToString(s).toByteArray())

    override fun readSession(): Session? = try {
        val bytes = session.readFully()
        val c = Cipher.getInstance(CIPHER)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV))
        JSON.decodeFromString<Session>(c.doFinal(bytes, IV, bytes.size - IV).decodeToString())
    } catch (e: IOException) { null
    } catch (e: GeneralSecurityException) { null // the key was lost, e.g. after a reset: sign in again
    } catch (e: IllegalArgumentException) { null }

    override fun writeSession(s: Session?) {
        if (s == null) { session.delete(); return }
        val c = Cipher.getInstance(CIPHER)
        c.init(Cipher.ENCRYPT_MODE, key())
        write(session, c.iv + c.doFinal(JSON.encodeToString(s).toByteArray()))
    }

    private fun write(f: AtomicFile, bytes: ByteArray) {
        val out = f.startWrite()
        try { out.write(bytes); f.finishWrite(out) } catch (e: IOException) { f.failWrite(out); throw e }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val ALIAS = "session"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
