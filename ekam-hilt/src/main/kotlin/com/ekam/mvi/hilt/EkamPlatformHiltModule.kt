package com.ekam.mvi.hilt

import android.content.Context
import com.ekam.mvi.platform.EkamPlatform
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Supplies one application-scoped Ekam platform assembled from optional set contributions. */
@Module
@InstallIn(SingletonComponent::class)
object EkamPlatformHiltModule {
  @Provides
  @Singleton
  fun provideEkamPlatform(
    @ApplicationContext context: Context,
    configurers: Set<@JvmSuppressWildcards EkamPlatformConfigurer>,
  ): EkamPlatform = EkamPlatform.build(context) {
    configurers.forEach { it.configure(this) }
  }
}
