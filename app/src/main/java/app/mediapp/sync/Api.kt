package app.mediapp.sync

import app.mediapp.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The server answered with an error; no answer at all comes as an IOException.
class HttpException(val status: Int) : Exception("HTTP $status")

suspend fun request(method: String, path: String, body: String? = null, token: String? = null): String =
    withContext(Dispatchers.IO) {
        val connection = URL(BuildConfig.API_URL + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.encodeToByteArray()) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw HttpException(status)
            connection.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            connection.disconnect()
        }
    }
