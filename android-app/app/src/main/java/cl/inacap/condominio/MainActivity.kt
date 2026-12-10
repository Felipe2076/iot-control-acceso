package cl.inacap.condominio

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import org.json.JSONObject

/** Pantalla principal: estado y control de la barrera + historial de accesos en tiempo real. */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private val historial = ArrayList<String>()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var txtBarrera: TextView
    private var ultimoId = 0L
    private var primeraCarga = true
    private var cargando = false

    // Polling cada 2 s mientras la pantalla está visible (es lo que hace el "tiempo real").
    private val refresco = object : Runnable {
        override fun run() {
            cargarBarrera()
            cargarEventos()
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<TextView>(R.id.txtSaludo).text =
            "Hola, ${Sesion.nombre} (${if (Sesion.esAdmin) "Administrador" else "Operador"})"
        txtBarrera = findViewById(R.id.txtBarrera)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, historial)
        findViewById<ListView>(R.id.listaHistorial).adapter = adapter

        findViewById<Button>(R.id.btnAbrir).setOnClickListener { enviarBarrera("ABRIR") }
        findViewById<Button>(R.id.btnCerrar).setOnClickListener { enviarBarrera("CERRAR") }
        findViewById<Button>(R.id.btnSensores).setOnClickListener { startActivity(Intent(this, SensoresActivity::class.java)) }
        findViewById<Button>(R.id.btnUsuarios).apply {
            visibility = if (Sesion.esAdmin) View.VISIBLE else View.GONE
            setOnClickListener { startActivity(Intent(this@MainActivity, UsuariosActivity::class.java)) }
        }
        findViewById<Button>(R.id.btnSalir).setOnClickListener {
            Sesion.cerrar(this)
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }
    }

    override fun onResume() { super.onResume(); handler.post(refresco) }
    override fun onPause() { super.onPause(); handler.removeCallbacks(refresco) }

    private fun enviarBarrera(accion: String) {
        Api.llamar("POST", "/barrera", JSONObject().put("accion", accion)) { r ->
            siOk(r) { toast(if (accion == "ABRIR") "Abriendo barrera…" else "Cerrando barrera…"); cargarBarrera() }
        }
    }

    private fun cargarBarrera() {
        Api.llamar("GET", "/barrera") { r ->
            // El polling corre cada 2 s: un fallo se muestra fijo arriba, no como toast repetido.
            if (!r.ok && r.code != 401) { txtBarrera.text = "⚠️ ${r.error()}"; return@llamar }
            siOk(r) {
                val b = r.obj()
                val estado = b.getString("estado")
                val pendiente = b.getString("comando").let { if (it == "NINGUNO") "" else "\n(enviando $it al NodeMCU…)" }
                txtBarrera.text = (if (estado == "ABIERTA") "🟢 Barrera ABIERTA" else "🔴 Barrera CERRADA") + pendiente
            }
        }
    }

    private fun cargarEventos() {
        if (cargando) return  // con red lenta no se superponen consultas (evita eventos duplicados)
        cargando = true
        Api.llamar("GET", "/eventos?desde_id=$ultimoId") { r ->
            cargando = false
            if (!r.ok && r.code != 401) return@llamar  // el aviso ya queda arriba (cargarBarrera); se reintenta en 2 s
            siOk(r) {
                val arr = r.arr()  // viene del más nuevo al más antiguo
                for (i in arr.length() - 1 downTo 0) {
                    val e = arr.getJSONObject(i)
                    historial.add(0, describir(e))
                    ultimoId = maxOf(ultimoId, e.getLong("id_evento"))
                    if (!primeraCarga && e.getString("tipo_evento") == "ACCESO_RECHAZADO") avisarRechazo(e)
                }
                while (historial.size > 100) historial.removeAt(historial.size - 1)
                if (arr.length() > 0) adapter.notifyDataSetChanged()
                primeraCarga = false
            }
        }
    }

    // "Identificar quién intenta ingresar y mostrar las opciones Permitir / Denegar" (PDF, Gestión desde la App).
    private fun avisarRechazo(e: JSONObject) {
        val quien = usuario(e)?.let { "${sensor(e)} de $it" } ?: sensor(e)
        AlertDialog.Builder(this)
            .setTitle("⛔ Acceso denegado")
            .setMessage("$quien intentó ingresar.\n¿Qué deseas hacer?")
            .setPositiveButton("Permitir acceso") { _, _ -> enviarBarrera("ABRIR") }
            .setNegativeButton("Denegar", null)  // el NodeMCU ya dejó el LED en rojo y la barrera abajo
            .show()
    }

    private fun describir(e: JSONObject): String {
        val f = e.getString("fecha_hora")  // "2026-11-24 15:02:02.624"
        val fecha = "${f.substring(8, 10)}/${f.substring(5, 7)} ${f.substring(11, 19)}"
        val quien = usuario(e) ?: "usuario eliminado"
        val detalle = when (e.getString("tipo_evento")) {
            "ACCESO_VALIDO" -> "✅ VÁLIDO · ${sensor(e)} · $quien"
            "ACCESO_RECHAZADO" -> "⛔ DENEGADO · ${sensor(e)}" + (usuario(e)?.let { " · $it" } ?: "")
            "APERTURA_MANUAL" -> "⬆️ Apertura desde la app · $quien"
            else -> "⬇️ Cierre desde la app · $quien"
        }
        return "$fecha\n$detalle"
    }

    private fun texto(e: JSONObject, campo: String) = e.optString(campo).takeIf { it.isNotEmpty() && it != "null" }
    private fun usuario(e: JSONObject) = texto(e, "usuario")

    // "Tarjeta AB:26:E9:9B", "Llavero CB:E3:85:96" o "No registrado FF:FF:FF:FF": el tipo viene de la tabla sensores.
    private fun sensor(e: JSONObject): String {
        val tipo = nombreTipo(texto(e, "tipo_sensor"))
        return texto(e, "codigo_leido")?.let { "$tipo $it" } ?: tipo
    }
}
