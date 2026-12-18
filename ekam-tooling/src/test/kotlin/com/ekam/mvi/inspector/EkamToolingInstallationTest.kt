package com.ekam.mvi.inspector

import com.ekam.mvi.core.Ekam
import com.ekam.mvi.core.EkamExperimentalApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(EkamExperimentalApi::class)
class EkamToolingInstallationTest {
  @Test
  fun `Ekam configure installs tooling through the optional builder extension`() {
    val runtime = Ekam.configure {
      installTooling()
      installTooling()
    }

    assertTrue(runtime.observers.any { it === EkamToolingRuntime.observer })
    assertEquals(1, runtime.observers.count { it === EkamToolingRuntime.observer })
  }
}
