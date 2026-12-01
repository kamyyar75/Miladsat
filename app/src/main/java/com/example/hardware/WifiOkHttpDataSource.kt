package com.example.hardware

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
import com.example.data.network.WifiNetworkHelper
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/**
 * Media3 HttpDataSource backed by OkHttp that binds private LAN stream connections
 * (192.168.x.x / 10.x.x.x / 172.16-31.x.x) directly to the Wi-Fi network socket factory,
 * preventing active VPN tunnels from blocking local satellite receiver streams.
 */
@OptIn(UnstableApi::class)
class WifiOkHttpDataSource(
    private val wifiHelper: WifiNetworkHelper,
    private val userAgent: String = "SatLink-STB-Player/1.0",
    private val defaultRequestProperties: HttpDataSource.RequestProperties? = null
) : BaseDataSource(/* isNetwork = */ true), HttpDataSource {

    class Factory(
        private val wifiHelper: WifiNetworkHelper,
        private val userAgent: String = "SatLink-STB-Player/1.0"
    ) : HttpDataSource.Factory {
        private val defaultProps = HttpDataSource.RequestProperties()

        override fun createDataSource(): HttpDataSource {
            return WifiOkHttpDataSource(wifiHelper, userAgent, defaultProps)
        }

        override fun setDefaultRequestProperties(defaultRequestProperties: MutableMap<String, String>): HttpDataSource.Factory {
            defaultProps.clearAndSet(defaultRequestProperties)
            return this
        }
    }

    private val requestProperties = HttpDataSource.RequestProperties()
    private var dataSpec: DataSpec? = null
    private var response: Response? = null
    private var responseStream: InputStream? = null
    private var opened = false
    private var bytesToRead: Long = 0
    private var bytesRead: Long = 0

    private fun buildClientForHost(host: String?): OkHttpClient {
        val h = host.orEmpty()
        val isPrivateLan = h.startsWith("192.168.") || h.startsWith("10.") || h.startsWith("172.")
        val builder = OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
        if (isPrivateLan) {
            wifiHelper.getWifiSocketFactory()?.let { builder.socketFactory(it) }
        }
        return builder.build()
    }

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        bytesRead = 0
        bytesToRead = 0
        transferInitializing(dataSpec)

        val request = buildOkHttpRequest(dataSpec)
        val client = buildClientForHost(dataSpec.uri.host)
        val execResponse: Response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw HttpDataSourceException.createForIOException(
                e,
                dataSpec,
                HttpDataSourceException.TYPE_OPEN
            )
        }

        response = execResponse
        val body = execResponse.body
        if (!execResponse.isSuccessful) {
            val headers = execResponse.headers.toMultimap()
            val errorBodyBytes = runCatching { body?.bytes() }.getOrNull() ?: ByteArray(0)
            closeConnectionQuietly()
            throw InvalidResponseCodeException(
                execResponse.code,
                execResponse.message,
                null,
                headers,
                dataSpec,
                errorBodyBytes
            )
        }

        responseStream = body?.byteStream() ?: run {
            closeConnectionQuietly()
            throw HttpDataSourceException(
                "Empty response body",
                dataSpec,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                HttpDataSourceException.TYPE_OPEN
            )
        }

        val contentLength = body.contentLength()
        bytesToRead = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else if (contentLength != -1L) {
            contentLength
        } else {
            C.LENGTH_UNSET.toLong()
        }

        opened = true
        transferStarted(dataSpec)
        return bytesToRead
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        return try {
            if (bytesToRead != C.LENGTH_UNSET.toLong()) {
                val remaining = bytesToRead - bytesRead
                if (remaining == 0L) return C.RESULT_END_OF_INPUT
                val toRead = minOf(length.toLong(), remaining).toInt()
                val readCount = responseStream?.read(buffer, offset, toRead) ?: C.RESULT_END_OF_INPUT
                if (readCount == -1) return C.RESULT_END_OF_INPUT
                bytesRead += readCount
                bytesTransferred(readCount)
                readCount
            } else {
                val readCount = responseStream?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT
                if (readCount == -1) return C.RESULT_END_OF_INPUT
                bytesRead += readCount
                bytesTransferred(readCount)
                readCount
            }
        } catch (e: InterruptedIOException) {
            throw HttpDataSourceException.createForIOException(
                e,
                requireNotNull(dataSpec),
                HttpDataSourceException.TYPE_READ
            )
        } catch (e: IOException) {
            throw HttpDataSourceException.createForIOException(
                e,
                requireNotNull(dataSpec),
                HttpDataSourceException.TYPE_READ
            )
        }
    }

    override fun close() {
        if (opened) {
            opened = false
            transferEnded()
        }
        closeConnectionQuietly()
        dataSpec = null
    }

    override fun getUri(): Uri? = response?.request?.url?.toString()?.let(Uri::parse) ?: dataSpec?.uri

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): MutableMap<String, MutableList<String>> {
        val map = mutableMapOf<String, MutableList<String>>()
        val hdrs = response?.headers ?: return map
        for (name in hdrs.names()) {
            map[name] = hdrs.values(name).toMutableList()
        }
        return map
    }

    override fun setRequestProperty(name: String, value: String) {
        requestProperties.set(name, value)
    }

    override fun clearRequestProperty(name: String) {
        requestProperties.remove(name)
    }

    override fun clearAllRequestProperties() {
        requestProperties.clear()
    }

    private fun buildOkHttpRequest(dataSpec: DataSpec): Request {
        val headersBuilder = Headers.Builder()
        defaultRequestProperties?.snapshot?.forEach { (k, v) -> headersBuilder.set(k, v) }
        requestProperties.snapshot.forEach { (k, v) -> headersBuilder.set(k, v) }
        dataSpec.httpRequestHeaders.forEach { (k, v) -> headersBuilder.set(k, v) }
        if (headersBuilder["User-Agent"] == null) {
            headersBuilder.set("User-Agent", userAgent)
        }
        if (dataSpec.position != 0L || dataSpec.length != C.LENGTH_UNSET.toLong()) {
            val start = dataSpec.position
            val range = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                "bytes=$start-${start + dataSpec.length - 1}"
            } else {
                "bytes=$start-"
            }
            headersBuilder.set("Range", range)
        }

        val method = when (dataSpec.httpMethod) {
            DataSpec.HTTP_METHOD_POST -> "POST"
            DataSpec.HTTP_METHOD_HEAD -> "HEAD"
            else -> "GET"
        }
        val reqBody = if (method == "POST") {
            (dataSpec.httpBody ?: ByteArray(0)).toRequestBody(null)
        } else {
            null
        }
        return Request.Builder()
            .url(dataSpec.uri.toString())
            .headers(headersBuilder.build())
            .method(method, reqBody)
            .build()
    }

    private fun closeConnectionQuietly() {
        runCatching { responseStream?.close() }
        runCatching { response?.close() }
        responseStream = null
        response = null
    }
}
