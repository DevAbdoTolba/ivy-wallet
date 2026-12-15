package com.ivy.wallet.finance

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.documentfile.provider.DocumentFile
import androidx.room.InvalidationTracker
import androidx.work.*
import com.ivy.data.datastore.dataStore
import com.ivy.wallet.IvyAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.KeyStore
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString

internal data class Copy(val file: DocumentFile, val time: Long, val manual: Boolean)
internal data class BackupState(val time: Long, val manual: Boolean, val current: Boolean, val error: Boolean)
internal fun Context.photo(hash: String): File {
    require(hash.matches(Regex("[0-9a-f]{64}")))
    return File(filesDir, "receipts").apply { mkdirs() }.resolve(hash)
}

@Singleton
internal class Vault @Inject constructor(
    @ApplicationContext val ctx: Context, private val ledger: Ledger
) {
    val prefs = ctx.getSharedPreferences("vault", 0)
    private val db = ledger.db
    private val mutex = Mutex()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    val enabled get() = prefs.contains("wrapped")
    private fun state() = BackupState(prefs.getLong("last", 0), prefs.getBoolean("manual", false),
        enabled && prefs.getString("saved", "") == prefs.getString("dirty", "-"),
        prefs.getBoolean("error", false))
    val status = MutableStateFlow(state())
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changed() }

    fun start() {
        ctx.legacyPrefs.registerOnSharedPreferenceChangeListener(listener)
        scope.launch {
            db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(
                "finance", "accounts", "categories", "budgets", "transactions", "loans",
                "loan_records", "settings", "planned_payment_rules", "tags", "tags_association",
                "exchange_rates"
            ) {
                override fun onInvalidated(tables: Set<String>) = changed()
            })
            ctx.dataStore.data.drop(1).collect { changed() }
        }
        if (enabled) {
            schedule()
            if (!status.value.current) changed()
        }
    }

    private fun schedule() {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("vault-safety",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BackupWorker>(6, TimeUnit.HOURS)
                .setInitialDelay(6, TimeUnit.HOURS).build())
    }

    private fun changed() {
        if (!enabled) return
        prefs.edit().putString("dirty", id()).apply()
        status.value = state()
        WorkManager.getInstance(ctx).enqueueUniqueWork("vault-save", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<BackupWorker>().setInitialDelay(1, TimeUnit.MINUTES).build())
    }

    private fun deviceKey(): SecretKey {
        val alias = "ivy.recovery.v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or
                KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes("GCM")
                .setEncryptionPaddings("NoPadding").build())
        }.generateKey()
    }

    private fun rememberKey(uri: Uri, key: SecretKey, salt: ByteArray) {
        val wrapped = VaultCrypto.seal(deviceKey(), salt, key.encoded)
        check(prefs.edit().putString("folder", uri.toString())
            .putString("wrapped", Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString("dirty", id()).commit())
        schedule()
    }

    suspend fun configure(uri: Uri, password: String) = withContext(Dispatchers.IO) {
        require(password.length >= 8)
        val salt = VaultCrypto.salt()
        val key = VaultCrypto.derive(password.toCharArray(), salt)
        mutex.withLock { rememberKey(uri, key, salt) }
        changed()
        if (db.settingsDao.findFirstOrNull() != null) backup(false)
    }

    private fun root(uri: Uri) = requireNotNull(DocumentFile.fromTreeUri(ctx, uri))
    private fun DocumentFile.dir(name: String) = findFile(name) ?: requireNotNull(createDirectory(name))
    private fun DocumentFile.bytes() = requireNotNull(ctx.contentResolver.openInputStream(uri)).use { it.readBytes() }
    private fun DocumentFile.write(name: String, bytes: ByteArray): DocumentFile {
        val file = requireNotNull(createFile("application/octet-stream", name))
        try {
            requireNotNull(ctx.contentResolver.openOutputStream(file.uri, "wt")).use { it.write(bytes) }
            check(file.bytes().contentEquals(bytes))
            return file
        } catch (failure: Exception) {
            file.delete()
            throw failure
        }
    }

    fun copies(uri: Uri): List<Copy> = listOf("Automatic", "Manual").flatMap { category ->
        root(uri).findFile(category)?.listFiles().orEmpty().mapNotNull { file ->
            val name = file.name ?: return@mapNotNull null
            if (!name.endsWith(".ivy")) return@mapNotNull null
            Copy(file, name.substringBefore('-').toLongOrNull() ?: return@mapNotNull null, category == "Manual")
        }
    }.sortedByDescending { it.time }

    private fun blob(salt: ByteArray, hash: String) = salt.digest().take(16) + "-" + hash + ".photo"

    suspend fun backup(manual: Boolean) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!enabled || db.settingsDao.findFirstOrNull() == null) return@withLock
            val revision = prefs.getString("dirty", null)
            try {
                val uri = Uri.parse(prefs.getString("folder", null)!!)
                val packed = Base64.decode(prefs.getString("wrapped", null), Base64.NO_WRAP)
                val key = SecretKeySpec(VaultCrypto.open(deviceKey(), packed), "AES")
                val salt = VaultCrypto.header(packed)
                val snapshot = db.snapshot(ctx, manual)
                val folder = root(uri).dir(if (manual) "Manual" else "Automatic")
                val photos = folder.dir("Pictures")
                val names = photos.listFiles().mapNotNull { it.name }.toSet()
                for (hash in snapshot.photos()) {
                    val name = blob(salt, hash)
                    if (name in names) continue
                    val bytes = ctx.photo(hash).readBytes()
                    check(bytes.digest() == hash)
                    photos.write(name, VaultCrypto.seal(key, salt, bytes))
                }
                val data = codec.encodeToString(snapshot).toByteArray()
                val name = snapshot.time.toString() + "-" + salt.digest().take(16) + ".ivy"
                val file = folder.write(name, VaultCrypto.seal(key, salt, data))
                check(VaultCrypto.open(key, file.bytes()).contentEquals(data))
                prefs.edit().putLong("last", snapshot.time).putBoolean("manual", manual)
                    .putString("saved", revision).putBoolean("error", false).apply()
                if (!manual) {
                    val automatic = copies(uri).filter { !it.manual && it.file.name?.endsWith(salt.digest().take(16) + ".ivy") == true }
                    val daily = automatic.distinctBy { it.day() }.take(7)
                    val weekly = automatic.distinctBy { week(it.day()) }.take(4)
                    (automatic - daily.toSet() - weekly.toSet()).forEach { it.file.delete() }
                }
            } catch (failure: Exception) {
                prefs.edit().putBoolean("error", true).apply()
                throw failure
            } finally {
                status.value = state()
            }
        }
    }

    private fun Copy.day() = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

    suspend fun restore(uri: Uri, copy: Copy, password: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val bytes = copy.file.bytes()
            val salt = VaultCrypto.header(bytes)
            val key = VaultCrypto.derive(password.toCharArray(), salt)
            val snapshot = codec.decodeFromString<Snapshot>(String(VaultCrypto.open(key, bytes), Charsets.UTF_8))
            require(snapshot.format == 1 && snapshot.time == copy.time && snapshot.manual == copy.manual)
            val folder = root(uri).dir(if (copy.manual) "Manual" else "Automatic").dir("Pictures")
            for (hash in snapshot.photos()) {
                val payload = requireNotNull(folder.findFile(blob(salt, hash))).bytes()
                val photo = VaultCrypto.open(key, payload)
                require(photo.digest() == hash)
                ctx.photo(hash).writeBytes(photo)
            }
            val old = db.snapshot(ctx, false)
            try {
                db.replace(snapshot)
                ctx.restorePrefs(snapshot)
                rememberKey(uri, key, salt)
            } catch (failure: Exception) {
                withContext(NonCancellable) {
                    if (old.data.settings.isNotEmpty()) db.replace(old)
                    ctx.restorePrefs(old)
                }
                throw failure
            }
            prefs.edit().putLong("last", copy.time).putBoolean("manual", copy.manual)
                .putBoolean("error", false).apply()
            changed()
        }
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val vault = (applicationContext as IvyAndroidApp).vault
        return try {
            vault.backup(false)
            if (vault.enabled && !vault.status.value.current) Result.retry() else Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
