package com.ekam.mvi.studio

import com.squareup.moshi.Moshi
import java.io.IOException

/** Read-only presentation helpers for structured tooling event frames. */
internal object StudioEventDetails {
  private val adapter = Moshi.Builder().build().adapter(Any::class.java).indent("  ")
  private val storeIdPattern = Regex("\"storeId\"\\s*:\\s*\"([^\"]+)\"")
  private val kindPattern = Regex("\"kind\"\\s*:\\s*\"([^\"]+)\"")
  fun storeId(frame: String): String? = storeIdPattern.find(frame)?.groupValues?.get(1)
  fun kind(frame: String): String? = kindPattern.find(frame)?.groupValues?.get(1)
  fun prettyJson(frame: String): String = try { adapter.toJson(adapter.fromJson(frame)) }
    catch (_: IOException) { frame } catch (_: RuntimeException) { frame }
}