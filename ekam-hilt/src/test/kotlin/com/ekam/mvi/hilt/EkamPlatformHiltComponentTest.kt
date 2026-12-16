package com.ekam.mvi.hilt

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ekam.mvi.core.EkamClock
import com.ekam.mvi.core.StoreObserver
import com.ekam.mvi.platform.EkamAnalytics
import com.ekam.mvi.platform.EkamNetworkInterceptor
import com.ekam.mvi.platform.EkamPlatform
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Inject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
@Config(application = HiltTestApplication::class)
class EkamPlatformHiltComponentTest {
  @get:Rule val hiltRule = HiltAndroidRule(this)

  @Inject lateinit var platform: EkamPlatform
  @Inject lateinit var analytics: EkamAnalytics
  @Inject lateinit var observers: Set<@JvmSuppressWildcards StoreObserver>
  @Inject lateinit var interceptors: Set<@JvmSuppressWildcards EkamNetworkInterceptor>

  @Test
  fun singletonPortsAndApplicationSetContributionsAreInjected() {
    hiltRule.inject()

    assertSame(platform.analytics, analytics)
    assertEquals(4, observers.size) // Three Ekam defaults plus one app contribution.
    assertEquals(1, interceptors.size)
    assertEquals(4242L, platform.clock.nowEpochMillis())
  }
}

@Module
@InstallIn(SingletonComponent::class)
object EkamHiltTestContributions {
  @Provides
  @IntoSet
  fun testClockConfigurer(): EkamPlatformConfigurer =
    EkamPlatformConfigurer { builder -> builder.clock = EkamClock { 4242L } }

  @Provides
  @IntoSet
  fun testObserver(): StoreObserver = object : StoreObserver {}

  @Provides
  @IntoSet
  fun testInterceptor(): EkamNetworkInterceptor =
    EkamNetworkInterceptor { request, proceed -> proceed(request) }
}
