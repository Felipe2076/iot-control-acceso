package cl.inacap.condominio

import android.content.Context

/** Usuario logueado. El token se guarda en las preferencias privadas de la app. */
object Sesion {
    var nombre = ""
    var rol = ""
    val esAdmin get() = rol == "ADMIN"

    private fun prefs(c: Context) = c.getSharedPreferences("sesion", Context.MODE_PRIVATE)

    fun cargar(c: Context): Boolean {
        val p = prefs(c)
        Api.token = p.getString("token", null)
        nombre = p.getString("nombre", "") ?: ""
        rol = p.getString("rol", "") ?: ""
        return Api.token != null
    }

    fun guardar(c: Context, token: String, nombre: String, rol: String) {
        prefs(c).edit().putString("token", token).putString("nombre", nombre).putString("rol", rol).apply()
        Api.token = token
        this.nombre = nombre
        this.rol = rol
    }

    fun cerrar(c: Context) {
        prefs(c).edit().clear().apply()
        Api.token = null
    }
}
