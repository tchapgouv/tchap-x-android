/*
 * MIT License
 *
 * Copyright (c) 2026. DINUM
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
 * IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
 * DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR
 * OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE
 * OR OTHER DEALINGS IN THE SOFTWARE.
 */

package fr.gouv.tchap.android.features.location.api

import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.compose.map.DefaultMapRuntime
import org.maplibre.compose.resource.MapResourceError
import org.maplibre.compose.resource.MapResourceLoad
import org.maplibre.compose.resource.MapResourceLoadRequest
import org.maplibre.compose.resource.MapResourceProvider
import org.maplibre.compose.resource.MapResourceRequest
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import kotlin.time.Instant

private const val HTTP_CONNECT_TIMEOUT_MS = 15_000
private const val HTTP_READ_TIMEOUT_MS = 15_000
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val HTTP_SUCCESS_MIN = 200
private const val HTTP_SUCCESS_MAX = 299
private const val HTTP_SERVER_ERROR_MIN = 500
private const val HTTP_SERVER_ERROR_MAX = 599
private const val MILLIS_PER_SECOND = 1_000L

/**
 * Configures [DefaultMapRuntime] with a custom HTTP [MapResourceProvider].
 *
 * MapLibre Native's built-in Rust HTTP client (`ureq`) fails with
 * `gzip decompression failed: unexpected end of file` when a tile server (such as
 * `openmaptiles.data.gouv.fr`) replies `304 Not Modified` with `Content-Encoding: gzip`
 * and an empty body. Handling HTTP requests via [HttpURLConnection] avoids attempting
 * to decompress empty `304`/`204` responses while preserving ETag/Last-Modified caching.
 */
object TchapMapRuntime {
    private val configured = AtomicBoolean(false)

    fun ensureConfigured() {
        if (!configured.compareAndSet(false, true)) return
        runCatchingExceptions {
            DefaultMapRuntime.configure {
                resourceProvider = TchapHttpMapResourceProvider()
            }
        }.onFailure { error ->
            Timber.w(error, "DefaultMapRuntime was already initialized before TchapMapRuntime.ensureConfigured()")
        }
    }
}

private class TchapHttpMapResourceProvider : MapResourceProvider {
    override fun accepts(request: MapResourceRequest): Boolean =
        request.url.startsWith("https://", ignoreCase = true) ||
            request.url.startsWith("http://", ignoreCase = true)

    override suspend fun load(request: MapResourceLoadRequest): MapResourceLoad = withContext(Dispatchers.IO) {
        try {
            executeHttpRequest(request)
        } catch (e: IOException) {
            Timber.w(e, "Map resource HTTP request failed for %s", request.url)
            MapResourceLoad.Failed(
                reason = MapResourceError.Connection,
                message = e.message ?: "Connection error",
            )
        }
    }

    private fun executeHttpRequest(request: MapResourceLoadRequest): MapResourceLoad {
        val connection = (URL(request.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = HTTP_CONNECT_TIMEOUT_MS
            readTimeout = HTTP_READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept-Encoding", "gzip")
            request.priorEtag?.let { etag ->
                setRequestProperty("If-None-Match", etag)
            }
            request.priorModified?.let { modified ->
                setRequestProperty("If-Modified-Since", formatHttpDate(modified.toEpochMilliseconds()))
            }
            request.range?.let { range ->
                setRequestProperty("Range", "bytes=${range.first}-${range.last}")
            }
        }
        return try {
            readHttpResponse(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun readHttpResponse(connection: HttpURLConnection): MapResourceLoad {
        val responseCode = connection.responseCode
        val modified = connection.lastModified.takeIf { it > 0L }?.let(Instant::fromEpochMilliseconds)
        val expires = resolveExpires(connection)
        return when (responseCode) {
            HttpURLConnection.HTTP_NOT_MODIFIED -> MapResourceLoad.NotModified(
                modified = modified,
                expires = expires,
            )
            HttpURLConnection.HTTP_NO_CONTENT -> MapResourceLoad.NoContent(
                modified = modified,
                expires = expires,
            )
            in HTTP_SUCCESS_MIN..HTTP_SUCCESS_MAX -> {
                val rawBytes = connection.inputStream.use { stream -> stream.readBytes() }
                val bytes = if (rawBytes.isNotEmpty() && connection.contentEncoding.equals("gzip", ignoreCase = true)) {
                    GZIPInputStream(ByteArrayInputStream(rawBytes)).use { gzip -> gzip.readBytes() }
                } else {
                    rawBytes
                }
                MapResourceLoad.Bytes(
                    bytes = bytes,
                    etag = connection.getHeaderField("ETag"),
                    mustRevalidate = hasMustRevalidate(connection.getHeaderField("Cache-Control")),
                    modified = modified,
                    expires = expires,
                )
            }
            HttpURLConnection.HTTP_NOT_FOUND -> MapResourceLoad.Failed(
                reason = MapResourceError.NotFound,
                message = "HTTP $responseCode",
                modified = modified,
                expires = expires,
            )
            HTTP_TOO_MANY_REQUESTS -> MapResourceLoad.Failed(
                reason = MapResourceError.RateLimit,
                message = "HTTP $responseCode",
                modified = modified,
                expires = expires,
            )
            in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX -> MapResourceLoad.Failed(
                reason = MapResourceError.Server,
                message = "HTTP $responseCode",
                modified = modified,
                expires = expires,
            )
            else -> MapResourceLoad.Failed(
                reason = MapResourceError.Other,
                message = "HTTP $responseCode",
                modified = modified,
                expires = expires,
            )
        }
    }

    private fun resolveExpires(connection: HttpURLConnection): Instant? {
        val maxAgeSeconds = parseMaxAgeSeconds(connection.getHeaderField("Cache-Control"))
        if (maxAgeSeconds != null) {
            val baseTimeMs = connection.date.takeIf { it > 0L } ?: System.currentTimeMillis()
            return Instant.fromEpochMilliseconds(baseTimeMs + maxAgeSeconds * MILLIS_PER_SECOND)
        }
        return connection.expiration.takeIf { it > 0L }?.let(Instant::fromEpochMilliseconds)
    }

    private fun parseMaxAgeSeconds(cacheControl: String?): Long? {
        if (cacheControl.isNullOrBlank()) return null
        return cacheControl.split(",")
            .asSequence()
            .map { directive -> directive.trim() }
            .firstOrNull { directive -> directive.startsWith("max-age=", ignoreCase = true) }
            ?.substringAfter("=")
            ?.trim()
            ?.toLongOrNull()
    }

    private fun hasMustRevalidate(cacheControl: String?): Boolean {
        if (cacheControl.isNullOrBlank()) return false
        return cacheControl.split(",").any { directive ->
            directive.trim().equals("must-revalidate", ignoreCase = true)
        }
    }

    private fun formatHttpDate(epochMs: Long): String {
        val formatter = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
        }
        return formatter.format(Date(epochMs))
    }
}
