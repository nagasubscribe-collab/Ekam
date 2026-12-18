plugins {
  alias(libs.plugins.ekam.kotlin.library)
}

// AGP's lintPublish consumes the runtime variant and requires exactly one JAR.
// Kotlin's automatic stdlib dependency is only needed to compile this detector;
// the Lint host supplies the Kotlin runtime, so do not publish stdlib as a
// second lint artifact.
configurations.named("runtimeElements") {
  exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
}

dependencies {
  compileOnly(libs.android.lint.api)
  testImplementation(libs.android.lint.api)
  testImplementation(libs.android.lint.tests)
  testImplementation(libs.junit)
}
