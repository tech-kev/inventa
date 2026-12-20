package de.techkev.inventa.data.api

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import de.techkev.inventa.BuildConfig
import de.techkev.inventa.data.prefs.AppPrefs
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/** Thrown when the server rejects the device token; the UI returns to login. */
class UnauthorizedException : java.io.IOException("Nicht angemeldet")

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    private const val PLACEHOLDER = "http://inventa.invalid/"

    @Provides
    @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    /**
     * The server URL is chosen at login, so requests are built against a
     * placeholder and rewritten to the configured server here.
     */
    @Provides
    @Singleton
    fun okHttp(prefs: AppPrefs): OkHttpClient {
        val rewrite = Interceptor { chain ->
            val session = prefs.session.value
            var request = chain.request()
            val target = session.serverUrl.toHttpUrlOrNull()
            if (target != null && request.url.host == "inventa.invalid") {
                val path = target.encodedPath.trimEnd('/') + request.url.encodedPath
                val url = request.url.newBuilder()
                    .scheme(target.scheme).host(target.host).port(target.port).encodedPath(path)
                    .build()
                request = request.newBuilder().url(url).build()
            }
            val token = session.token
            if (token != null && request.header("Authorization") == null &&
                target != null && request.url.host == target.host
            ) {
                request = request.newBuilder().header("Authorization", "Bearer $token").build()
            }
            val response = chain.proceed(request)
            val loginPath = request.url.encodedPath.let { it.endsWith("/auth/device") || it.endsWith("/auth/oidc/exchange") }
            if (response.code == 401 && token != null && !loginPath) {
                response.close()
                throw UnauthorizedException()
            }
            response
        }
        return OkHttpClient.Builder()
            .addInterceptor(rewrite)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", "Inventa-Android/${BuildConfig.VERSION_NAME}").build())
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun api(client: OkHttpClient, json: Json): InventaApi = Retrofit.Builder()
        .baseUrl(PLACEHOLDER)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(InventaApi::class.java)
}
