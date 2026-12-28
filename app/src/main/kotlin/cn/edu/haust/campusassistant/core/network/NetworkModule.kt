package cn.edu.haust.campusassistant.core.network

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideRouter(): WebVpnRouter = WebVpnRouter()

    @Provides
    @Singleton
    fun provideCookieJar(): SyncedCookieJar = SyncedCookieJar()

    @Provides
    @Singleton
    fun provideOkHttpClient(cookieJar: SyncedCookieJar): OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followSslRedirects(false)
        .build()

    @Provides
    @Singleton
    fun provideSchoolHttpClient(client: OkHttpClient, cookieJar: SyncedCookieJar, router: WebVpnRouter): SchoolHttpClient =
        SchoolHttpClient(client, cookieJar, router)
}
