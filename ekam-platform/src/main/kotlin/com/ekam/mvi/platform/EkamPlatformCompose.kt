package com.ekam.mvi.platform

import android.net.Uri
import androidx.compose.runtime.compositionLocalOf
import androidx.navigation.NavHostController

/**
 * Default [EkamNavigator] implementation backed by Jetpack Navigation Compose ([NavHostController]),
 * decoupling `:feature:*` modules from direct `NavHostController` references.
 *
 * @property navController Underlying Jetpack Navigation controller managed by `:app`.
 */
class ComposeEkamNavigator(
  private val navController: NavHostController,
) : EkamNavigator {
  override fun navigate(route: EkamRoute, popUpToRoute: String?, inclusive: Boolean) {
    navController.navigate(route.route) {
      launchSingleTop = true
      if (popUpToRoute != null) {
        popUpTo(popUpToRoute) { this.inclusive = inclusive }
      }
    }
  }

  override fun popBackStack(): Boolean = navController.popBackStack()

  override fun openDeepLink(uri: String): Boolean = runCatching {
    navController.navigate(Uri.parse(uri))
    true
  }.getOrDefault(false)
}

/**
 * CompositionLocal providing the active [EkamPlatform] service registry to Jetpack Compose trees.
 *
 * Wrap your root Composable with `CompositionLocalProvider(LocalEkamPlatform provides platform) { ... }`.
 */
val LocalEkamPlatform = compositionLocalOf<EkamPlatform> {
  error("No EkamPlatform provided. Wrap your root UI with CompositionLocalProvider(LocalEkamPlatform provides platform).")
}
