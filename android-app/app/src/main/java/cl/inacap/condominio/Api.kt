package cl.inacap.condominio

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Conexión con la API en AWS. Las llamadas van en un hilo aparte y la respuesta vuelve al hilo principal. */
object Api {
    const val BASE = "https://54-174-193-48.sslip.io"
    var token: String? = null

    private val hilos = Executors.newFixedThreadPool(2)
    private val principal = Handler(Looper.getMainLooper())

    class Respuesta(val code: Int, val body: String) {
        val ok get() = code in 200..299
        fun obj() = JSONObject(body)
        fun arr() = JSONArray(body)
        fun error(): String =
            if (code == -1) "Sin conexión con el servidor"
            else runCatching { JSONObject(body).getString("error") }.getOrDefault("Error $code")
    }

    fun llamar(metodo: String, ruta: String, cuerpo: JSONObject? = null, listo: (Respuesta) -> Unit) {
        hilos.execute {
            val r = try {
                val c = URL(BASE + ruta).openConnection() as HttpURLConnection
                c.requestMethod = metodo
                c.connectTimeout = 5000
                c.readTimeout = 5000
                token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
                if (cuerpo != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(cuerpo.toString().toByteArray()) }
                }
                val code = c.responseCode
                val stream = if (code >= 400) c.errorStream else c.inputStream
                Respuesta(code, stream?.bufferedReader()?.use { it.readText() } ?: "").also { c.disconnect() }
            } catch (e: Exception) {
                Respuesta(-1, "")
            }
            principal.post { listo(r) }
        }
    }
}
