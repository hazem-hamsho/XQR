package com.secureqr.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.secureqr.core.OrganizationEnrollment
import com.secureqr.core.OrganizationStoreCodec
import com.secureqr.core.PqcQr
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Call on cryptoDispatcher. The lock also serializes callers outside that worker. */
internal object OrganizationKeys {
    data class Info(val id: String, val name: String, val publicCode: String)
    data class PrivateIdentity(val info: Info, val seed: ByteArray) {
        override fun toString() = "PrivateIdentity(info=$info, seed=[redacted])"
    }

    private data class Loaded(
        val preferences: SharedPreferences,
        val snapshot: OrganizationStoreCodec.Snapshot,
        val key: SecretKey?,
    )

    // Keep the original preferences, alias, record and v1 AAD for existing installations.
    private const val STORE = "organization_identity_v1"
    private const val ALIAS = "xqr.organization.wrap.v1"
    private const val RECORD = "identity"
    private const val RECORDS = "identities_v2"
    private const val VERSION = "collection_version"
    private const val PENDING = "pending_setup"
    private const val FAILED_COMMIT = "failed_commit"
    private const val ANDROID_KEY_STORE = "AndroidKeyStore"
    private val lock = Any()
    private var failedWrite = false

    fun list(context: Context): List<Info> = synchronized(lock) {
        load(context).snapshot.records().map { it.info() }
    }

    fun create(context: Context, name: String): Info = synchronized(lock) {
        require(name.isNotBlank() && name.toByteArray(Charsets.UTF_8).size in 1..80)
        val loaded = load(context)
        check(loaded.snapshot.records().size < OrganizationStoreCodec.MAX_INSTITUTIONS) {
            "Institution limit reached"
        }
        val seed = PqcQr.generateRecipientKeys().privateKeyBytes()
        try {
            save(loaded, name, seed)
        } finally {
            seed.fill(0)
        }
    }

    fun join(context: Context, code: String, password: CharArray): Info = synchronized(lock) {
        // Validate the existing store before accepting a new enrollment. Never replace a bad store.
        val loaded = load(context)
        val enrollment = OrganizationEnrollment.decrypt(code, password)
        val seed = enrollment.privateKeyBytes()
        try {
            save(loaded, enrollment.organizationName(), seed)
        } finally {
            seed.fill(0)
        }
    }

    fun join(context: Context, code: String, password: String): Info {
        val characters = password.toCharArray()
        try {
            return join(context, code, characters)
        } finally {
            characters.fill('\u0000')
        }
    }

    /** Local membership removal only; keep the device key and authenticated empty state. */
    fun remove(context: Context, id: String): List<Info> = synchronized(lock) {
        val loaded = load(context)
        val updated = loaded.snapshot.remove(id)
        val sealed = OrganizationStoreCodec.seal(updated, loaded.key ?: throw RecipientKeyUnavailableException())
        val editor = loaded.preferences.edit().putString(RECORDS, sealed).putInt(VERSION, 2)
        val legacy = updated.legacyRecord()
        if (legacy == null) editor.remove(RECORD) else editor.putString(RECORD, legacy)
        persist(loaded.preferences, editor)
        updated.records().map { it.info() }
    }

    fun enrollment(context: Context, id: String, password: CharArray): String = synchronized(lock) {
        val loaded = load(context)
        val record = loaded.snapshot.records().firstOrNull { it.id() == id }
            ?: throw RecipientKeyUnavailableException()
        val seed = OrganizationStoreCodec.unwrap(record, loaded.key ?: throw RecipientKeyUnavailableException())
        try {
            OrganizationEnrollment.encrypt(record.name(), seed, password)
        } finally {
            seed.fill(0)
        }
    }

    fun <T> withPrivateKeys(context: Context, block: (List<PrivateIdentity>) -> T): T = synchronized(lock) {
        val loaded = load(context)
        val identities = mutableListOf<PrivateIdentity>()
        try {
            for (record in loaded.snapshot.records()) {
                val seed = OrganizationStoreCodec.unwrap(record, loaded.key ?: throw RecipientKeyUnavailableException())
                identities.add(PrivateIdentity(record.info(), seed))
            }
            // Keep our cleanup list private even if a callback casts and edits its List argument.
            block(identities.toList())
        } finally {
            // Also clear identities already opened if a later key cannot be unwrapped.
            identities.forEach { it.seed.fill(0) }
        }
    }

    // Compatibility for callers which still use the first institution.
    fun status(context: Context): Info? = list(context).firstOrNull()

    fun enrollment(context: Context, password: CharArray): String = synchronized(lock) {
        val first = list(context).firstOrNull() ?: throw RecipientKeyUnavailableException()
        enrollment(context, first.id, password)
    }

    fun <T> withPrivateKey(context: Context, block: (ByteArray) -> T): T =
        withPrivateKeys(context) { identities ->
            block(identities.firstOrNull()?.seed ?: throw RecipientKeyUnavailableException())
        }

    private fun OrganizationStoreCodec.Record.info() = Info(id(), name(), publicCode())

    private fun preferences(context: Context): SharedPreferences {
        if (failedWrite) throw RecipientKeyUnavailableException()
        return context.applicationContext.getSharedPreferences(STORE, Context.MODE_PRIVATE).also {
            if (it.getBoolean(FAILED_COMMIT, false)) throw RecipientKeyUnavailableException()
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private fun existingKey(store: KeyStore): SecretKey =
        store.getKey(ALIAS, null) as? SecretKey ?: throw RecipientKeyUnavailableException()

    /** Reads and authenticates every saved identity; an unreadable v2 never falls back to v1. */
    private fun load(context: Context): Loaded = try {
        val prefs = preferences(context)
        val original = prefs.getString(RECORD, null)
        val collection = prefs.getString(RECORDS, null)
        val pending = prefs.getBoolean(PENDING, false)
        val version = prefs.getInt(VERSION, 0)
        val store = keyStore()
        when {
            collection != null -> {
                if (version != 2 || pending) throw RecipientKeyUnavailableException()
                val key = existingKey(store)
                val snapshot = OrganizationStoreCodec.open(collection, key)
                if (snapshot.legacyRecord() != original) throw RecipientKeyUnavailableException()
                authenticate(snapshot, key)
                Loaded(prefs, snapshot, key)
            }
            // A missing collection after a completed v2 write is corruption, even if v1 remains.
            prefs.contains(VERSION) -> throw RecipientKeyUnavailableException()
            original != null -> {
                if (pending) throw RecipientKeyUnavailableException()
                val key = existingKey(store)
                val snapshot = OrganizationStoreCodec.migrateLegacy(original)
                authenticate(snapshot, key)
                val sealed = OrganizationStoreCodec.seal(snapshot, key)
                // One atomic preference commit, retaining the original legacy record unchanged.
                persist(prefs, prefs.edit().putString(RECORDS, sealed).putInt(VERSION, 2))
                Loaded(prefs, snapshot, key)
            }
            else -> {
                val hasAlias = store.containsAlias(ALIAS)
                if (hasAlias && !pending) throw RecipientKeyUnavailableException()
                // Only an interrupted first setup may reuse an alias without a saved identity.
                Loaded(prefs, OrganizationStoreCodec.empty(), if (hasAlias) existingKey(store) else null)
            }
        }
    } catch (failure: Exception) {
        if (failure is RecipientKeyUnavailableException) throw failure
        throw RecipientKeyUnavailableException(failure)
    }

    private fun authenticate(snapshot: OrganizationStoreCodec.Snapshot, key: SecretKey) {
        snapshot.records().forEach { OrganizationStoreCodec.unwrap(it, key).fill(0) }
    }

    private fun save(loaded: Loaded, name: String, seed: ByteArray): Info {
        val publicCode = PqcQr.publicKeyCode(seed)
        // Public keys are canonical and fingerprints derive from the raw public key, never a name.
        loaded.snapshot.records().firstOrNull { it.publicCode() == publicCode }?.let { return it.info() }
        check(loaded.snapshot.records().size < OrganizationStoreCodec.MAX_INSTITUTIONS) {
            "Institution limit reached"
        }
        val prefs = loaded.preferences
        val key = loaded.key ?: run {
            check(loaded.snapshot.records().isEmpty())
            if (!prefs.getBoolean(PENDING, false)) {
                persist(prefs, prefs.edit().putBoolean(PENDING, true))
            }
            val store = keyStore()
            // A saved identity must always use its existing key; generation is first-setup only.
            if (store.containsAlias(ALIAS)) throw RecipientKeyUnavailableException()
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).apply {
                init(
                    KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setKeySize(256)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build(),
                )
            }.generateKey()
        }
        val record = OrganizationStoreCodec.wrap(name, seed, key)
        val updated = loaded.snapshot.append(record)
        val sealed = OrganizationStoreCodec.seal(updated, key)
        persist(prefs, prefs.edit().putString(RECORDS, sealed).putInt(VERSION, 2).remove(PENDING))
        return record.info()
    }

    @SuppressLint("ApplySharedPref")
    private fun persist(prefs: SharedPreferences, editor: SharedPreferences.Editor) {
        try {
            if (!editor.commit()) throw RecipientKeyUnavailableException()
        } catch (failure: Exception) {
            // Failed commit values can remain visible in SharedPreferences memory. Latch closed.
            failedWrite = true
            try {
                prefs.edit().putBoolean(FAILED_COMMIT, true).commit()
            } catch (_: Exception) {
                // Keep the process latch even if the device cannot persist the failure marker.
            }
            if (failure is RecipientKeyUnavailableException) throw failure
            throw RecipientKeyUnavailableException(failure)
        }
    }
}
