package com.vickymianbox.rommanager.accounts

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.TimeUnit

@Serializable
private data class AccountsConfig(
    val serviceUrl: String,
    val projectId: String,
    val androidAppId: String,
    val androidApiKey: String,
    val licensePublicKey: String
)

class EmailNotVerified : Exception("Debes verificar tu correo electrónico antes de continuar.")
class AccountsBackendException(val status: Int, message: String) : IOException(message)

@Serializable
data class ManagedAccount(
    val uid: String, val email: String, @SerialName("expires_at") val expiresAt: Long,
    @SerialName("device_limit") val deviceLimit: Int, val suspended: Int,
    @SerialName("device_count") val deviceCount: Int
)

@Serializable
data class ManagedDevice(val uid: String, val fingerprint: String, val label: String)

@Serializable
data class ManagedAccounts(val accounts: List<ManagedAccount>, val devices: List<ManagedDevice>)

internal fun matchesRememberedUser(rememberedUid: String?, currentUid: String?): Boolean =
    !rememberedUid.isNullOrBlank() && rememberedUid == currentUid

class AccountsClient(context: Context) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    private val config = json.decodeFromString<AccountsConfig>(
        appContext.assets.open("accounts-public.json").bufferedReader().use { it.readText() }
    )
    private val prefs = appContext.getSharedPreferences("accounts_access", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS).writeTimeout(8, TimeUnit.SECONDS).build()
    private val firebaseApp = FirebaseApp.getApps(appContext).firstOrNull { it.name == FIREBASE_APP_NAME }
        ?: FirebaseApp.initializeApp(
            appContext,
            FirebaseOptions.Builder().setApplicationId(config.androidAppId).setApiKey(config.androidApiKey)
                .setProjectId(config.projectId).build(),
            FIREBASE_APP_NAME
        )
    private val auth = FirebaseAuth.getInstance(firebaseApp).apply { setLanguageCode("es") }

    val currentUser: FirebaseUser? get() = auth.currentUser
    val isSessionRemembered: Boolean
        get() = matchesRememberedUser(prefs.getString(KEY_REMEMBERED_UID, null), currentUser?.uid)

    fun rememberSession(remember: Boolean) {
        // Solo se llama tras validar una cuenta: desde entonces ya no se retoma la prueba.
        val editor = prefs.edit().remove(KEY_TRIAL_RESUME)
        if (remember) {
            val uid = currentUser?.uid ?: throw IllegalStateException("Debes iniciar sesión primero.")
            editor.putString(KEY_REMEMBERED_UID, uid)
        } else {
            editor.remove(KEY_REMEMBERED_UID)
        }
        if (!editor.commit()) throw IOException("No se pudo guardar la preferencia de inicio de sesión.")
    }

    suspend fun signIn(email: String, password: String) {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    suspend fun register(email: String, password: String) {
        val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        if (result.user == null) throw IllegalStateException("Firebase no devolvió el usuario registrado.")
    }

    suspend fun completeRegistration(name: String) {
        val displayName = name.trim()
        require(displayName.isNotEmpty() && displayName.length <= 100) { "Introduce un nombre de usuario válido." }
        val user = currentUser ?: throw IllegalStateException("Inicia sesión para completar el registro.")
        user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(displayName).build()).await()
        sendVerification()
    }

    suspend fun sendVerification() {
        val user = currentUser ?: throw IllegalStateException("Primero inicia sesión.")
        val token = user.getIdToken(true).await().token
            ?: throw IllegalStateException("Firebase no devolvió una sesión válida.")
        val delivery = withContext(Dispatchers.IO) {
            post("/v1/verification", token, "{}", timeoutSeconds = 35)["delivery"]
                ?.toString()?.trim('"')
        }
        when (delivery) {
            "firebase" -> user.sendEmailVerification().await()
            "brevo" -> Unit
            else -> throw IOException("El servicio no confirmó el envío del correo de verificación.")
        }
    }

    suspend fun resetPassword(email: String) {
        val trimmed = email.trim()
        val body = buildJsonObject { put("email", trimmed) }.toString()
        val delivery = withContext(Dispatchers.IO) {
            request("/v1/password-reset", null, body, timeoutSeconds = 35)["delivery"]
                ?.toString()?.trim('"')
        }
        when (delivery) {
            "firebase" -> auth.sendPasswordResetEmail(trimmed).await()
            "brevo" -> Unit
            else -> throw IOException("El servicio no confirmó la solicitud de recuperación.")
        }
    }

    suspend fun managedAccounts(): ManagedAccounts {
        val token = ownerToken()
        return withContext(Dispatchers.IO) {
            json.decodeFromString(request("/v1/admin/accounts", token, null).toString())
        }
    }

    suspend fun updateAccount(uid: String, expiresAt: Long, deviceLimit: Int, suspended: Boolean) {
        val token = ownerToken()
        val body = buildJsonObject {
            put("action", "update")
            put("uid", uid)
            put("expiresAt", expiresAt)
            put("deviceLimit", deviceLimit)
            put("suspended", suspended)
        }
        withContext(Dispatchers.IO) { post("/v1/admin", token, body.toString()) }
    }

    suspend fun removeDevice(uid: String, fingerprint: String) {
        val token = ownerToken()
        val body = buildJsonObject {
            put("action", "remove_device")
            put("uid", uid)
            put("fingerprint", fingerprint)
        }
        withContext(Dispatchers.IO) { post("/v1/admin", token, body.toString()) }
    }

    private suspend fun ownerToken(): String = currentUser?.getIdToken(true)?.await()?.token
        ?: throw IllegalStateException("Debes iniciar sesión para administrar cuentas.")

    fun signOut() {
        auth.signOut()
        if (!prefs.edit().remove(KEY_LICENSE).remove(KEY_LAST_CHECK).remove(KEY_REMEMBERED_UID).commit()) {
            throw IOException("No se pudo eliminar la sesión guardada.")
        }
    }

    fun invalidateLicense() {
        prefs.edit().remove(KEY_LICENSE).remove(KEY_LAST_CHECK).apply()
    }

    fun cachedAccess(): LicenseAccess {
        val user = currentUser ?: throw IllegalStateException("Inicia sesión para continuar.")
        val license = prefs.getString(KEY_LICENSE, null)
            ?: throw IllegalStateException("Se necesita conexión para validar esta cuenta por primera vez.")
        val now = System.currentTimeMillis()
        val access = LicenseVerifier.verify(license, config.licensePublicKey, user.uid, fingerprint(), now)
        if (!access.owner) {
            require(now + 60_000L >= prefs.getLong(KEY_LAST_CHECK, 0L)) {
                "La fecha del dispositivo cambió. Conéctate para verificar la suscripción."
            }
            if (!prefs.edit().putLong(KEY_LAST_CHECK, now).commit()) {
                throw IOException("No se pudo guardar la verificación de la suscripción.")
            }
        }
        return access
    }

    private fun trialId(): String {
        val id = Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        require(id != null && id.matches(Regex("[0-9a-fA-F]{16}")) && id != "0000000000000000") {
            "No se pudo identificar este dispositivo para la prueba gratuita."
        }
        return MessageDigest.getInstance("SHA-256")
            .digest("VickymianBox:trial:android:${id.lowercase()}".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun cachedTrialAccess(): LicenseAccess {
        val license = prefs.getString(KEY_TRIAL_LICENSE, null)
            ?: throw IllegalStateException("Conéctate para iniciar la prueba gratuita.")
        val now = System.currentTimeMillis()
        val access = LicenseVerifier.verify(
            license, config.licensePublicKey, "trial:android:${trialId()}", fingerprint(), now, expectTrial = true
        )
        require(now + 60_000L >= prefs.getLong(KEY_TRIAL_LAST_CHECK, 0L)) {
            "La fecha del dispositivo cambió. Conéctate para verificar la prueba."
        }
        if (!prefs.edit().putLong(KEY_TRIAL_LAST_CHECK, now).commit()) {
            throw IOException("No se pudo guardar la verificación de la prueba.")
        }
        return access
    }

    val hasCachedTrial: Boolean get() = prefs.contains(KEY_TRIAL_LICENSE)

    val shouldResumeTrial: Boolean get() = prefs.getBoolean(KEY_TRIAL_RESUME, false)

    fun stopResumingTrial() {
        prefs.edit().remove(KEY_TRIAL_RESUME).apply()
    }

    /** Entra con la prueba guardada o la verifica en línea, y la retoma al volver a abrir la app. */
    suspend fun openTrial(): LicenseAccess {
        val access = if (!hasCachedTrial) {
            startTrial()
        } else {
            try {
                cachedTrialAccess()
            } catch (e: IllegalArgumentException) {
                Log.w("AccountsClient", "Se verificará la prueba en línea", e)
                startTrial()
            }
        }
        if (!prefs.edit().putBoolean(KEY_TRIAL_RESUME, true).commit()) {
            throw IOException("No se pudo guardar el estado de la prueba.")
        }
        return access
    }

    suspend fun startTrial(): LicenseAccess = withContext(Dispatchers.IO) {
        val id = trialId()
        val identity = buildJsonObject {
            put("platform", "android")
            put("deviceId", id)
        }
        val challenge = request("/v1/trial/challenge", null, identity.toString())
        val nonce = challenge["nonce"]?.toString()?.trim('"')
            ?: throw IOException("El servicio no devolvió un desafío válido.")
        val publicKey = publicKey()
        val signature = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyStore().getKey(DEVICE_KEY_ALIAS, null) as java.security.PrivateKey)
            update("trial:android:$id:$nonce".toByteArray(Charsets.UTF_8))
        }.sign()
        val body = buildJsonObject {
            put("platform", "android")
            put("deviceId", id)
            put("nonce", nonce)
            put("proof", b64(signature))
            put("deviceKey", buildJsonObject {
                put("kty", "RSA")
                put("n", unsignedB64(publicKey.modulus))
                put("e", unsignedB64(publicKey.publicExponent))
            })
        }
        val response = request("/v1/trial/activate", null, body.toString())
        val license = response["license"]?.toString()?.trim('"')
            ?: throw IOException("El servicio no devolvió una licencia de prueba.")
        val access = LicenseVerifier.verify(
            license, config.licensePublicKey, "trial:android:$id", fingerprint(),
            System.currentTimeMillis(), expectTrial = true
        )
        if (!prefs.edit().putString(KEY_TRIAL_LICENSE, license)
                .putLong(KEY_TRIAL_LAST_CHECK, System.currentTimeMillis()).commit()) {
            throw IOException("No se pudo guardar la licencia de prueba.")
        }
        access
    }

    fun cachedOwnerAccess(): LicenseAccess? {
        if (currentUser == null || !prefs.contains(KEY_LICENSE)) return null
        return try {
            cachedAccess().takeIf { it.owner }
        } catch (e: Exception) {
            Log.w("AccountsClient", "No se pudo validar la licencia guardada", e)
            null
        }
    }

    suspend fun activate(): LicenseAccess {
        val user = currentUser ?: throw IllegalStateException("Inicia sesión para continuar.")
        user.reload().await()
        if (!user.isEmailVerified) throw EmailNotVerified()
        val token = user.getIdToken(true).await().token
            ?: throw IllegalStateException("Firebase no devolvió una sesión válida.")
        return withContext(Dispatchers.IO) {
            val challenge = post("/v1/challenge", token, "{}")
            val nonce = challenge["nonce"]?.toString()?.trim('"')
                ?: throw IOException("El servicio no devolvió un desafío válido.")
            val publicKey = publicKey()
            val signature = Signature.getInstance("SHA256withRSA").apply {
                initSign(keyStore().getKey(DEVICE_KEY_ALIAS, null) as java.security.PrivateKey)
                update("${user.uid}:$nonce".toByteArray(Charsets.UTF_8))
            }.sign()
            val requestBody = buildJsonObject {
                put("nonce", nonce)
                put("proof", b64(signature))
                put("deviceLabel", "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim())
                put("deviceKey", buildJsonObject {
                    put("kty", "RSA")
                    put("n", unsignedB64(publicKey.modulus))
                    put("e", unsignedB64(publicKey.publicExponent))
                })
            }
            val response = post("/v1/activate", token, requestBody.toString())
            val license = response["license"]?.toString()?.trim('"')
                ?: throw IOException("El servicio no devolvió una licencia.")
            val access = LicenseVerifier.verify(
                license, config.licensePublicKey, user.uid, fingerprint(), System.currentTimeMillis()
            )
            if (!prefs.edit().putString(KEY_LICENSE, license).putLong(KEY_LAST_CHECK, System.currentTimeMillis()).commit()) {
                throw IOException("No se pudo guardar la licencia en el dispositivo.")
            }
            access
        }
    }

    private fun post(path: String, token: String, body: String, timeoutSeconds: Long? = null): kotlinx.serialization.json.JsonObject {
        return request(path, token, body, timeoutSeconds)
    }

    private fun request(path: String, token: String?, body: String?, timeoutSeconds: Long? = null): kotlinx.serialization.json.JsonObject {
        require(config.serviceUrl.startsWith("https://")) { "El servicio de cuentas debe usar HTTPS." }
        val builder = Request.Builder().url(config.serviceUrl.trimEnd('/') + path)
        if (token != null) builder.header("Authorization", "Bearer $token")
        if (body != null) builder.post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        val client = if (timeoutSeconds == null) http else http.newBuilder()
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .callTimeout(timeoutSeconds, TimeUnit.SECONDS).build()
        return client.newCall(builder.build()).execute().use { response ->
            val payload = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = try {
                    json.parseToJsonElement(payload).let { it as? kotlinx.serialization.json.JsonObject }
                        ?.get("error")?.toString()?.trim('"')
                } catch (_: kotlinx.serialization.SerializationException) {
                    null
                }
                throw AccountsBackendException(response.code, message ?: "No se pudo validar la suscripción.")
            }
            json.decodeFromString<kotlinx.serialization.json.JsonObject>(payload)
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun publicKey(): RSAPublicKey {
        val store = keyStore()
        if (!store.containsAlias(DEVICE_KEY_ALIAS)) {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(DEVICE_KEY_ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build()
            )
            generator.generateKeyPair()
        }
        return keyStore().getCertificate(DEVICE_KEY_ALIAS).publicKey as RSAPublicKey
    }

    private fun fingerprint(): String {
        val key = publicKey()
        val canonical = """{"e":"${unsignedB64(key.publicExponent)}","kty":"RSA","n":"${unsignedB64(key.modulus)}"}"""
        return b64(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8)))
    }

    companion object {
        private const val FIREBASE_APP_NAME = "vickymianbox-accounts"
        private const val DEVICE_KEY_ALIAS = "vickymianbox_accounts_device"
        private const val KEY_LICENSE = "license"
        private const val KEY_LAST_CHECK = "last_check"
        private const val KEY_REMEMBERED_UID = "remembered_uid"
        private const val KEY_TRIAL_LICENSE = "trial_license"
        private const val KEY_TRIAL_LAST_CHECK = "trial_last_check"
        private const val KEY_TRIAL_RESUME = "trial_resume"
        private fun b64(value: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value)
        private fun unsignedB64(value: BigInteger): String {
            val bytes = value.toByteArray()
            return b64(if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes)
        }
    }
}
