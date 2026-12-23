package dev.hondana.tracker.mal

import dev.hondana.core.network.HondanaJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.SecureRandom
import java.util.Base64

@Serializable
data class MalTokens(
    val accessToken: String,
    val refreshToken: String,
    /** Instante (epoch ms) en que caduca el access token. */
    val expiresAtEpochMs: Long,
)

/** MyAnimeList dice que la sesión ya no vale: hay que volver a entrar. */
class MalSessionRejectedException : IOException("MyAnimeList no acepta la sesión: vuelve a entrar desde Ajustes")

/** Persistencia de tokens; la implementación Android los guarda cifrados. */
interface MalTokenStore {
    suspend fun load(): MalTokens?
    suspend fun save(tokens: MalTokens?)
}

/**
 * OAuth2 + PKCE de MyAnimeList. MAL solo admite `code_challenge_method=plain`,
 * por lo que el challenge es el propio verifier.
 */
class MalOAuth(
    private val clientId: String,
    private val redirectUri: String,
    private val http: OkHttpClient,
) {
    data class AuthRequest(val url: String, val state: String, val codeVerifier: String)

    fun createAuthRequest(): AuthRequest {
        val verifier = generateCodeVerifier()
        val state = randomUrlSafe(16)
        val url = AUTHORIZE_URL.toHttpUrl().newBuilder()
            .addQueryParameter("response_type", "code")
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("code_challenge", verifier)
            .addQueryParameter("code_challenge_method", "plain")
            .addQueryParameter("state", state)
            .addQueryParameter("redirect_uri", redirectUri)
            .build()
            .toString()
        return AuthRequest(url, state, verifier)
    }

    suspend fun exchangeCode(code: String, codeVerifier: String): MalTokens = token(
        FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("code_verifier", codeVerifier)
            .add("redirect_uri", redirectUri)
            .build(),
    )

    suspend fun refresh(refreshToken: String): MalTokens = token(
        FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .build(),
    )

    private suspend fun token(body: FormBody): MalTokens = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(TOKEN_URL).post(body).build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (response.code == 400 || response.code == 401) throw MalSessionRejectedException()
            if (!response.isSuccessful) throw IOException("MyAnimeList: HTTP ${response.code}")
            val dto = try {
                HondanaJson.decodeFromString(TokenResponse.serializer(), text)
            } catch (e: SerializationException) {
                throw IOException("MyAnimeList ha contestado algo que no se entiende", e)
            }
            MalTokens(
                accessToken = dto.accessToken,
                refreshToken = dto.refreshToken,
                expiresAtEpochMs = System.currentTimeMillis() + dto.expiresIn * 1000L,
            )
        }
    }

    @Serializable
    private data class TokenResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("refresh_token") val refreshToken: String,
        @SerialName("expires_in") val expiresIn: Long,
    )

    companion object {
        const val AUTHORIZE_URL = "https://myanimelist.net/v1/oauth2/authorize"
        const val TOKEN_URL = "https://myanimelist.net/v1/oauth2/token"

        private val random = SecureRandom()

        /** 96 bytes aleatorios → 128 caracteres base64url, el máximo que permite PKCE. */
        fun generateCodeVerifier(): String = randomUrlSafe(96)

        private fun randomUrlSafe(bytes: Int): String {
            val buffer = ByteArray(bytes).also(random::nextBytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer)
        }
    }
}
