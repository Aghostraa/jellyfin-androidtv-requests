package org.jellyfin.androidtv.ui.requests

import android.content.Context
import org.jellyfin.androidtv.BuildConfig
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalSerializationApi::class)
internal val bridgeJson = Json {
	ignoreUnknownKeys = true
	namingStrategy = JsonNamingStrategy.SnakeCase
}

internal class BridgeFailure(message: String, val status: Int? = null) : Exception(message)
internal class BridgeConnection(val url: HttpUrl, val key: String) {
	companion object {
		fun parse(address: String, key: String): BridgeConnection {
			val url = address.trim().toHttpUrlOrNull()
				?: throw BridgeFailure("Enter the bridge URL, including its port.")
			if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null ||
				url.fragment != null || url.encodedPath != "/"
			) throw BridgeFailure("Enter only the bridge address and port.")
			if (!url.isHttps) throw BridgeFailure("The bridge must use HTTPS, for example https://server.tailnet.ts.net:10000.")
			val secret = key.trim()
			if (secret.isEmpty() || secret.any { it.code !in 33..126 }) throw BridgeFailure("Enter the bridge access key.")
			return BridgeConnection(url, secret)
		}

		/** Saved plain-HTTP tailnet address from versions before HTTPS was required. */
		fun isLegacyTailnetAddress(address: String?): Boolean {
			val url = address?.trim()?.toHttpUrlOrNull() ?: return false
			return !url.isHttps && url.host.split('.').let {
				it.size == 4 && it[0] == "100" && (it[1].toIntOrNull() ?: -1) in 64..127 &&
					it.drop(2).all { octet -> (octet.toIntOrNull() ?: -1) in 0..255 }
			}
		}

		/**
		 * A saved key may be reused without retyping it only for the same address, or when moving a legacy
		 * plain-HTTP tailnet address to the HTTPS name of that same Tailscale machine: the new name must
		 * resolve to the saved tailnet IP, so the key cannot be redirected to another host.
		 */
		fun canReuseKey(
			savedAddress: String?,
			address: String,
			resolve: (String) -> List<String> = { host -> InetAddress.getAllByName(host).mapNotNull { it.hostAddress } },
		): Boolean {
			val saved = savedAddress?.trim()?.trimEnd('/') ?: return false
			if (saved == address.trim().trimEnd('/')) return true
			val url = address.trim().toHttpUrlOrNull() ?: return false
			if (!isLegacyTailnetAddress(saved) || !url.isHttps || !url.host.endsWith(".ts.net")) return false
			val savedIp = saved.toHttpUrlOrNull()?.host ?: return false
			return runCatching { savedIp in resolve(url.host) }.getOrDefault(false)
		}
	}
}

internal class BridgeClient(private val connection: BridgeConnection) {
	private companion object {
		val jsonType = "application/json".toMediaType()
		val http = OkHttpClient.Builder()
			.followRedirects(false)
			.followSslRedirects(false)
			.retryOnConnectionFailure(false)
			.connectTimeout(10, TimeUnit.SECONDS)
			.readTimeout(125, TimeUnit.SECONDS)
			.callTimeout(125, TimeUnit.SECONDS)
			.build()
		val streamPath = Regex("""v1/streams/[A-Za-z0-9_-]{43}/video\.(mkv|mp4)""")
	}

	inline suspend fun <reified T> get(path: String): T = decode(request(path, null))
	inline suspend fun <reified T> post(path: String, data: JsonObject): T = decode(request(path, data))
	inline fun <reified T> decode(value: String): T = try {
		bridgeJson.decodeFromString(value)
	} catch (_: SerializationException) {
		throw BridgeFailure("The bridge returned an unexpected response.")
	}

	fun streamUrl(ticket: Ticket): String {
		if (!streamPath.matches(ticket.path)) throw BridgeFailure("The bridge returned an invalid playback address.")
		return connection.url.resolve(ticket.path).toString()
	}

	suspend fun request(path: String, data: JsonObject?): String = suspendCancellableCoroutine { continuation ->
		val request = Request.Builder()
			.url(requireNotNull(connection.url.resolve("v1/$path")))
			.header("Authorization", "Bearer ${connection.key}")
			.apply { if (data != null) post(data.toString().toRequestBody(jsonType)) }
			.build()
		val call = http.newCall(request)
		continuation.invokeOnCancellation { call.cancel() }
		call.enqueue(object : Callback {
			override fun onFailure(call: Call, e: IOException) {
				continuation.resumeWithException(BridgeFailure("Could not reach the download bridge. Check the TV’s network and Tailscale connection."))
			}

			override fun onResponse(call: Call, response: Response) {
				try {
					response.use {
						val source = it.body?.source()
						if (source?.request(8L * 1024 * 1024 + 1) == true) throw BridgeFailure("The bridge response was too large.")
						val body = source?.readUtf8().orEmpty()
						if (!it.isSuccessful) {
							val error = runCatching {
								bridgeJson.decodeFromString<JsonObject>(body)["error"]?.jsonPrimitive?.content
							}.getOrNull()
							throw BridgeFailure(error ?: "Bridge returned HTTP ${it.code}.", it.code)
						}
						continuation.resume(body)
					}
				} catch (e: Exception) {
					continuation.resumeWithException(if (e is BridgeFailure) e else BridgeFailure("The bridge response was interrupted."))
				}
			}
		})
	}
}

internal class RequestPreferences(context: Context, private val scope: String) {
	private val prefs = context.getSharedPreferences("download-requests", Context.MODE_PRIVATE)
	private fun key(name: String) = "$scope/$name"

	fun read(name: String): String? = prefs.getString(key(name), null)

	fun entries(prefix: String): Map<String, String> = prefs.all.entries.mapNotNull { (name, value) ->
		if (name.startsWith(key(prefix)) && value is String) name.removePrefix("$scope/") to value else null
	}.toMap()
	fun write(name: String, value: String?) {
		prefs.edit().putString(key(name), value).apply()
	}

	suspend fun connection(): BridgeConnection? = withContext(Dispatchers.IO) {
		val address = read("address")
		val encrypted = read("secret")
		if (address == null && encrypted == null &&
			scope.substringBefore('/') == BuildConfig.REQUESTS_JELLYFIN_ID &&
			BuildConfig.REQUESTS_BRIDGE_URL.isNotBlank() && BuildConfig.REQUESTS_BRIDGE_KEY.isNotBlank()
		) {
			val configured = BridgeConnection.parse(BuildConfig.REQUESTS_BRIDGE_URL, BuildConfig.REQUESTS_BRIDGE_KEY)
			save(configured)
			return@withContext configured
		}
		if (address == null || encrypted == null) return@withContext null
		if (BridgeConnection.isLegacyTailnetAddress(address)) {
			throw BridgeFailure("The bridge now requires HTTPS. Open Bridge settings and enter its https:// address.")
		}
		BridgeConnection.parse(address, savedKey() ?: throw BridgeFailure("The saved access key could not be opened. Enter it again in Bridge settings."))
	}

	/** Decrypts the saved access key without validating the saved address. */
	suspend fun savedKey(): String? = withContext(Dispatchers.IO) {
		val encrypted = read("secret") ?: return@withContext null
		try {
			val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
			val cipher = Cipher.getInstance("AES/GCM/NoPadding")
			cipher.init(Cipher.DECRYPT_MODE, keyStoreKey(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
			cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
			null
		}
	}

	suspend fun save(connection: BridgeConnection) = withContext(Dispatchers.IO) {
		val cipher = Cipher.getInstance("AES/GCM/NoPadding")
		cipher.init(Cipher.ENCRYPT_MODE, keyStoreKey())
		val encrypted = Base64.encodeToString(cipher.iv + cipher.doFinal(connection.key.encodeToByteArray()), Base64.NO_WRAP)
		val editor = prefs.edit()
			.putString(key("address"), connection.url.toString())
			.putString(key("secret"), encrypted)
		if (read("address") != connection.url.toString()) editor.remove(key("pending"))
		if (!editor.commit()) throw BridgeFailure("Could not save the bridge connection.")
	}

	suspend fun savePending(payload: JsonObject?) = withContext(Dispatchers.IO) {
		if (!prefs.edit().putString(key("pending"), payload?.toString()).commit()) {
			throw BridgeFailure("Could not save the request for retry.")
		}
	}

	private fun keyStoreKey(): SecretKey = synchronized(RequestPreferences::class.java) {
		val alias = "jellyfin-requests-bridge"
		val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
		(store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
			init(
				KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
					.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
					.setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
					.build()
			)
			generateKey()
		}
	}
}
