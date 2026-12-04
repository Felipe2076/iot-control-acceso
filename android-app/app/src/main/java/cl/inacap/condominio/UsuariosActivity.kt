package cl.inacap.condominio

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import org.json.JSONObject

/** Agregar, modificar y eliminar usuarios del departamento (solo administrador). */
class UsuariosActivity : Activity() {

    private val ESTADOS = listOf("ACTIVO", "INACTIVO", "BLOQUEADO")
    private val PASS = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    private val usuarios = ArrayList<JSONObject>()
    private val filas = ArrayList<String>()
    private lateinit var adapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lista)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, filas)
        findViewById<ListView>(R.id.lista).apply {
            adapter = this@UsuariosActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> opciones(usuarios[pos]) }
        }
        findViewById<Button>(R.id.btnAgregar).apply {
            text = "Agregar usuario"
            setOnClickListener { agregar() }
        }
        cargar()
    }

    private fun cargar() {
        Api.llamar("GET", "/usuarios") { r ->
            siOk(r) {
                val arr = r.arr()
                usuarios.clear(); filas.clear()
                for (i in 0 until arr.length()) {
                    val u = arr.getJSONObject(i)
                    usuarios.add(u)
                    filas.add("${u.getString("nombre")} (${u.getString("rol").lowercase()})\n${u.getString("email")} · ${u.getString("estado")}")
                }
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun agregar() {
        formulario("Nuevo operador", listOf(
            Campo("Nombre"),
            Campo("Email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS),
            Campo("Contraseña (mín. 8)", PASS),
            Campo("Teléfono (opcional)", InputType.TYPE_CLASS_PHONE),
        )) { (nombre, email, pass, tel) ->
            val cuerpo = JSONObject().put("nombre", nombre).put("email", email.trim()).put("password", pass).put("telefono", tel)
            Api.llamar("POST", "/usuarios", cuerpo) { r -> siOk(r) { toast("Usuario agregado"); cargar() } }
        }
    }

    private fun opciones(u: JSONObject) {
        val id = u.getInt("id_usuario")
        elegir(u.getString("nombre"), listOf("Modificar datos", "Cambiar estado", "Cambiar contraseña", "Eliminar")) { op ->
            when (op) {
                0 -> formulario("Modificar", listOf(
                    Campo("Nombre", valor = u.getString("nombre")),
                    Campo("Teléfono", InputType.TYPE_CLASS_PHONE, u.optString("telefono").takeIf { it != "null" } ?: ""),
                )) { (nombre, tel) -> guardar(id, JSONObject().put("nombre", nombre).put("telefono", tel)) }
                1 -> elegir("Estado", ESTADOS) { i -> guardar(id, JSONObject().put("estado", ESTADOS[i])) }
                2 -> formulario("Nueva contraseña", listOf(Campo("Contraseña (mín. 8)", PASS))) { (p) ->
                    guardar(id, JSONObject().put("password", p))
                }
                3 -> confirmar("¿Eliminar a ${u.getString("nombre")}? También se eliminan sus sensores.") {
                    Api.llamar("DELETE", "/usuarios/$id") { r -> siOk(r) { toast("Usuario eliminado"); cargar() } }
                }
            }
        }
    }

    private fun guardar(id: Int, cambios: JSONObject) {
        Api.llamar("PUT", "/usuarios/$id", cambios) { r -> siOk(r) { toast("Guardado"); cargar() } }
    }
}
