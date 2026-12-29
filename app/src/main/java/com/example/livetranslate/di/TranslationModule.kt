package com.example.livetranslate.di

import android.content.Context
import com.example.livetranslate.core.TranslationSessionController
import com.example.livetranslate.overlay.OverlayWindowManager
import com.example.livetranslate.translation.MlKitTranslationProvider
import com.example.livetranslate.translation.TranslationManager
import com.example.livetranslate.translation.TranslationProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object TranslationModule {

    @Provides
    @Singleton
    fun provideTranslationProvider(): TranslationProvider = MlKitTranslationProvider()

    @Provides
    @Singleton
    fun provideTranslationManager(provider: TranslationProvider): TranslationManager =
        TranslationManager(provider = provider, maxCacheEntries = 3_000)

    @Provides
    fun provideOverlayWindowManager(
        @ApplicationContext context: Context,
        sessionController: TranslationSessionController
    ): OverlayWindowManager = OverlayWindowManager(context, sessionController)
}
