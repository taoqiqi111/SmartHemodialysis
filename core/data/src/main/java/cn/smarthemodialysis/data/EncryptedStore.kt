package cn.smarthemodialysis.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.room.Room
import androidx.room.RoomDatabase
import cn.smarthemodialysis.domain.ArchiveCipher
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

object EncryptedStore {
    const val DATABASE = "SYNTH-workspace.db"
    private const val ALIAS = "SYNTH-workspace-wrap-v1"
    private fun envelope(context: Context) = AtomicFile(File(context.noBackupFilesDir, "SYNTH-envelope"))
    fun exists(context: Context) = envelope(context).baseFile.exists() || context.getDatabasePath(DATABASE).exists()

    private fun wrappingKey(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build()
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").run { init(spec); generateKey() }
    }

    private fun unlock(context: Context, pin: CharArray, create: Boolean): ByteArray {
        check(create != exists(context))
        require(pin.size in 6..16 && pin.all { it in '0'..'9' } && pin.toSet().size >= 3)
        val key = wrappingKey(create)
        val file = envelope(context)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val password = "SHD-PIN:".toCharArray() + pin
        try {
            if (!create) {
                val blob = file.readFully()
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob.copyOf(12)))
                return ArchiveCipher.open(cipher.doFinal(blob, 12, blob.size - 12), password)
            }
            val secret = ByteArray(64).also(SecureRandom()::nextBytes)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val encrypted = cipher.doFinal(ArchiveCipher.seal(secret, password))
            val stream = file.startWrite()
            try {
                stream.write(cipher.iv)
                stream.write(encrypted)
                file.finishWrite(stream)
            } catch (e: Exception) {
                file.failWrite(stream)
                throw e
            }
            return secret
        } finally {
            password.fill(' ')
        }
    }

    @Synchronized
    fun open(context: Context, pin: CharArray, create: Boolean): Workspace {
        val app = context.applicationContext
        System.loadLibrary("sqlcipher")
        val secret = try { unlock(app, pin, create) } finally { pin.fill(' ') }
        val dbKey = secret.copyOfRange(0, 32)
        val matchKey = SecretKeySpec(secret, 32, 32, "HmacSHA256")
        secret.fill(0)
        val file = app.getDatabasePath(DATABASE)
        // TRUNCATE keeps the last committed state in the main encrypted file after close.
        if (file.exists() && !File(app.noBackupFilesDir, "schema-2").exists()) {
            file.copyTo(File(app.noBackupFilesDir, "before-v2.bak"), overwrite = true)
        }
        val db = Room.databaseBuilder(app, WorkspaceDatabase::class.java, DATABASE)
            .openHelperFactory(SupportOpenHelperFactory(dbKey))
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        return try {
            db.openHelper.writableDatabase
            File(app.noBackupFilesDir, "schema-2").createNewFile()
            Workspace(db, matchKey)
        } catch (e: Exception) {
            db.close()
            throw e
        }
    }
}
