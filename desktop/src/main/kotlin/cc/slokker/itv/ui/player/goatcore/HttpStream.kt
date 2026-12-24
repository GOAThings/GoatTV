@file:OptIn(UnstableApi::class)

package cc.slokker.itv.ui.player.goatcore

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.HttpDataSource.HttpDataSourceException
import androidx.media3.datasource.HttpUtil
import androidx.media3.datasource.TransferListener
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * A ligação HTTP a um fornecedor, com as regras da do Android (DefaultHttpDataSource) mas pelo OkHttp: a do Java pára em
 * endereços com espaços e junta cabeçalhos seus. Fechar a meio larga logo a ligação, que muitos só deixam ter uma.
 */
internal class HttpStream(private val userAgent: String, private val properties: Map<String, String>) : BaseDataSource(true), HttpDataSource {
    private val own = LinkedHashMap<String, String>()
    private var spec: DataSpec? = null
    private var call: Call? = null
    private var response: Response? = null
    private var stream: InputStream? = null
    private var left = 0L
    private var opened = false

    override fun setRequestProperty(name: String, value: String) {
        own[name] = value
    }

    override fun clearRequestProperty(name: String) {
        own.remove(name)
    }

    override fun clearAllRequestProperties() = own.clear()

    override fun getResponseCode(): Int = response?.code ?: -1

    override fun getResponseHeaders(): Map<String, List<String>> = response?.headers?.toMultimap().orEmpty()

    /** O endereço onde a ligação acabou, depois dos desvios. */
    override fun getUri(): Uri? = response?.request?.url?.let { Uri.parse(it.toString()) } ?: spec?.uri

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        left = C.LENGTH_UNSET.toLong()
        transferInitializing(dataSpec)
        val answer = try {
            CLIENT.newCall(request(dataSpec)).also { call = it }.execute().also { response = it }
        } catch (e: IOException) {
            close()
            throw HttpDataSourceException.createForIOException(e, dataSpec, HttpDataSourceException.TYPE_OPEN)
        } catch (e: IllegalArgumentException) {
            // Um endereço que não é nenhum.
            close()
            throw HttpDataSourceException(IOException(e.message, e), dataSpec, PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK, HttpDataSourceException.TYPE_OPEN)
        }
        if (!answer.isSuccessful) return refused(answer, dataSpec)
        // Um servidor que não sabe começar a meio manda tudo: deita-se fora o que vem antes.
        val skip = if (answer.code == 200) dataSpec.position else 0L
        val input = answer.body.byteStream()
        stream = input
        opened = true
        transferStarted(dataSpec)
        try {
            input.skipNBytes(skip)
        } catch (e: IOException) {
            close()
            throw HttpDataSourceException(e, dataSpec, PlaybackException.ERROR_CODE_IO_UNSPECIFIED, HttpDataSourceException.TYPE_OPEN)
        }
        val length = answer.body.contentLength()
        left = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else if (length >= 0) length - skip else C.LENGTH_UNSET.toLong()
        return left
    }

    private fun refused(answer: Response, dataSpec: DataSpec): Long {
        val outside = answer.code == 416
        if (outside && dataSpec.position == answer.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()) {
            // Pediu-se a partir do fim: não há mais nada, e não é um erro.
            left = 0
            opened = true
            transferStarted(dataSpec)
            return if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else 0
        }
        val headers = answer.headers.toMultimap()
        val body = runCatching { answer.peekBody(ERROR_BODY).bytes() }.getOrDefault(ByteArray(0))
        close()
        val cause = if (outside) DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) else null
        throw HttpDataSource.InvalidResponseCodeException(answer.code, answer.message, cause, headers, dataSpec, body)
    }

    private fun request(dataSpec: DataSpec): Request {
        val builder = Request.Builder().url(dataSpec.uri.toString())
        (properties + own + dataSpec.httpRequestHeaders).forEach { (name, value) -> builder.header(name, value) }
        if (userAgent.isNotEmpty()) builder.header("User-Agent", userAgent)
        HttpUtil.buildRangeRequestHeader(dataSpec.position, dataSpec.length)?.let { builder.header("Range", it) }
        if (!dataSpec.isFlagSet(DataSpec.FLAG_ALLOW_GZIP)) builder.header("Accept-Encoding", "identity")
        val body = dataSpec.httpBody?.toRequestBody() ?: if (dataSpec.httpMethod == DataSpec.HTTP_METHOD_POST) ByteArray(0).toRequestBody() else null
        return builder.method(dataSpec.httpMethodString, body).build()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) return C.RESULT_END_OF_INPUT
        val n = try {
            stream?.read(buffer, offset, if (left == C.LENGTH_UNSET.toLong()) length else minOf(left, length.toLong()).toInt()) ?: -1
        } catch (e: IOException) {
            throw HttpDataSourceException.createForIOException(e, checkNotNull(spec), HttpDataSourceException.TYPE_READ)
        }
        if (n < 0) return C.RESULT_END_OF_INPUT
        if (left != C.LENGTH_UNSET.toLong()) left -= n
        bytesTransferred(n)
        return n
    }

    override fun close() {
        // Tudo lido: a ligação fica para o pedido seguinte. A meio: corta-se já.
        if (left != 0L) call?.cancel()
        runCatching { response?.close() }
        stream = null
        response = null
        call = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val userAgent: String, private val transfer: TransferListener?) : HttpDataSource.Factory {
        private var properties: Map<String, String> = emptyMap()

        override fun createDataSource(): HttpDataSource = HttpStream(userAgent, properties).also { if (transfer != null) it.addTransferListener(transfer) }

        override fun setDefaultRequestProperties(properties: Map<String, String>): Factory = apply { this.properties = properties.toMap() }
    }

    private companion object {
        const val ERROR_BODY = 4_096L

        /** Só HTTP/1.1, como o Android: uma ligação é uma ligação, que os fornecedores contam-nas. */
        val CLIENT: OkHttpClient = OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(4, 30, TimeUnit.SECONDS))
            .build()
    }
}
