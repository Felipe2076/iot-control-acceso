package cl.inacap.condominio

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import org.json.JSONObject

/** Gestión de Sensores: listar, registrar (admin) y cambiar estado (admin). */
class SensoresActivity : Activity() {

    private val ESTADOS = listOf("ACTIVO", "INACTIVO", "PERDIDO", "BLOQUEADO")
    private val sensores = ArrayList<JSONObject>()
    private val filas = ArrayList<String>()
    private lateinit var adapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lista)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, filas)
        val lista = findViewById<ListView>(R.id.lista)
        lista.adapter = adapter

        findViewById<Button>(R.id.btnAgregar).apply {
            text = "Registrar sensor"
            visibility = if (Sesion.esAdmin) View.VISIBLE else View.GONE
            setOnClickListener { registrar() }
        }
        if (Sesion.esAdmin) lista.setOnItemClickListener { _, _, pos, _ -> if (pos < sensores.size) cambiarEstado(sensores[pos]) }
        cargar()
    }

    private fun cargar() {
        Api.llamar("GET", "/sensores") { r ->
            siOk(r) {
                val arr = r.arr()
                sensores.clear(); filas.clear()
                for (i in 0 until arr.length()) {
                    val s = arr.getJSONObject(i)
                    sensores.add(s)
                    filas.add("${s.getString("codigo_sensor")} · ${s.getString("tipo").lowercase()} · ${s.getString("estado")}\nDueño: ${s.getString("usuario")}")
                }
                if (filas.isEmpty()) filas.add("No hay sensores registrados")
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun cambiarEstado(s: JSONObject) {
        elegir("Estado de ${s.getString("codigo_sensor")}", ESTADOS) { i ->
            Api.llamar("PUT", "/sensores/${s.getInt("id_sensor")}", JSONObject().put("estado", ESTADOS[i])) { r ->
                siOk(r) { toast("Sensor ${ESTADOS[i].lowercase()}"); cargar() }
            }
        }
    }

    // Paso 1: UID (lo muestra el Monitor Serie del NodeMCU). Paso 2: tipo. Paso 3: dueño. Paso 4: estado inicial (lo pide el PDF).
    private fun registrar() {
        formulario("Registrar sensor", listOf(Campo("Código UID (ej. A3:1F:09:7C)"))) { (uid) ->
            if (uid.isBlank()) { toast("Ingresa el UID"); return@formulario }
            val tipos = listOf("TARJETA", "LLAVERO")
            elegir("Tipo de sensor", listOf("Tarjeta", "Llavero")) { t ->
                Api.llamar("GET", "/usuarios") { r ->
                    siOk(r) {
                        val us = r.arr()
                        val nombres = (0 until us.length()).map { us.getJSONObject(it).getString("nombre") }
                        elegir("¿De quién es?", nombres) { u ->
                            elegir("Estado inicial", ESTADOS) { e ->
                                val cuerpo = JSONObject()
                                    .put("codigo_sensor", uid.trim())
                                    .put("tipo", tipos[t])
                                    .put("id_usuario", us.getJSONObject(u).getInt("id_usuario"))
                                    .put("estado", ESTADOS[e])
                                Api.llamar("POST", "/sensores", cuerpo) { r2 -> siOk(r2) { toast("Sensor registrado"); cargar() } }
                            }
                        }
                    }
                }
            }
        }
    }
}
