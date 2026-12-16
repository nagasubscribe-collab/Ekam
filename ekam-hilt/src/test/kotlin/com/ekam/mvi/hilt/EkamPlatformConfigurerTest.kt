package com.ekam.mvi.hilt

import android.content.Context
import com.ekam.mvi.core.SystemEkamClock
import com.ekam.mvi.platform.EkamPlatform
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EkamPlatformConfigurerTest {
  @Test
  fun configurerCanOverridePlatformPortThroughBuilder() {
    val context: Context = RuntimeEnvironment.getApplication()
    val platform = EkamPlatform.build(context) {
      EkamPlatformConfigurer { builder -> builder.clock = SystemEkamClock }.configure(this)
    }

    assertSame(SystemEkamClock, platform.clock)
  }
}
