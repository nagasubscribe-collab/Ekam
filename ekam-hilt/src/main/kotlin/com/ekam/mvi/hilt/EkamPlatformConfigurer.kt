package com.ekam.mvi.hilt

import com.ekam.mvi.platform.EkamPlatform

/**
 * Optional application-level customization contributed to the singleton EkamPlatform.
 *
 * Implementations are contributed with Hilt's @IntoSet multibinding. Keep configuration
 * synchronous and limited to assigning platform ports; do not perform IO here.
 */
fun interface EkamPlatformConfigurer {
  fun configure(builder: EkamPlatform.Builder)
}
