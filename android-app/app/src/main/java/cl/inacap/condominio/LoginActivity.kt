package cl.inacap.condominio

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import org.json.JSONObject

class LoginActivity : Activity() {

    private val reloj = Handler(Looper.getMainLooper())
    private var esperaId: String? = null   // login con tarjeta en curso
    private var hasta = 0L                 // límite local por si se corta internet mientras se espera
    private lateinit var btnTarjeta: Button
    private lateinit var txtEstado: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Sesion.cargar(this)) { abrirPrincipal(); return }
        setContentView(R.layout.activity_login)

        val email = findViewById<EditText>(R.id.email)
        val password = findViewById<EditText>(R.id.password)
        val btn = findViewById<Button>(R.id.btnIngresar)
        btnTarjeta = findViewById(R.id.btnTarjeta)
        txtEstado = findViewById(R.id.txtEstado)

        btn.setOnClickListener {
            if (email.text.isBlank() || password.text.isEmpty()) { toast("Completa email y contraseña"); return@setOnClickListener }
            btn.isEnabled = false
            val cuerpo = JSONObject().put("email", email.text.toString().trim()).put("password", password.text.toString())
            Api.llamar("POST", "/login", cuerpo) { r ->
                btn.isEnabled = true
                if (!r.ok) { toast(r.error()); return@llamar }
                entrar(r.obj())
            }
        }

        // Login con tarjeta: la API espera la próxima pasada por el lector de un sensor de este usuario.
        btnTarjeta.setOnClickListener {
            if (email.text.isBlank()) { toast("Escribe tu email"); return@setOnClickListener }
            btnTarjeta.isEnabled = false
            Api.llamar("POST", "/login/tarjeta", JSONObject().put("email", email.text.toString().trim())) { r ->
                if (isDestroyed) return@llamar
                if (!r.ok) { terminar(r.error(), Color.DKGRAY); return@llamar }
                val o = r.obj()
                esperaId = o.getString("id")
                hasta = SystemClock.elapsedRealtime() + (o.optInt("segundos", 60) + 5) * 1000L
                estado("💳 Acerca tu tarjeta al lector…", Color.DKGRAY)
                consultar()
            }
        }
    }

    private fun consultar() {
        val id = esperaId ?: return
        Api.llamar("GET", "/login/tarjeta/$id") { r ->
            if (isDestroyed || id != esperaId) return@llamar
            val o = if (r.ok) r.obj() else null
            when {
                o?.optString("estado") == "OK" -> { esperaId = null; entrar(o) }
                o?.optString("estado") == "DENEGADO" ->
                    terminar("⛔ Acceso denegado\n${nombreTipo(o.optString("tipo"))} ${o.optString("uid")}", Color.rgb(198, 40, 40))
                // Esperando, o un corte de red momentáneo: se vuelve a preguntar hasta el límite.
                (o?.optString("estado") == "ESPERANDO" || r.code == -1) && SystemClock.elapsedRealtime() < hasta ->
                    reloj.postDelayed(::consultar, 1000)
                else -> terminar(if (r.code == -1) "Sin conexión con el servidor" else r.error(), Color.DKGRAY)
            }
        }
    }

    private fun entrar(o: JSONObject) {
        val u = o.getJSONObject("usuario")
        Sesion.guardar(this, o.getString("token"), u.getString("nombre"), u.getString("rol"))
        abrirPrincipal()
    }

    private fun estado(msg: String, color: Int) {
        txtEstado.text = msg
        txtEstado.setTextColor(color)
        txtEstado.visibility = View.VISIBLE
    }

    private fun terminar(msg: String, color: Int) {
        esperaId = null
        btnTarjeta.isEnabled = true
        estado(msg, color)
    }

    override fun onDestroy() {
        esperaId = null
        reloj.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun abrirPrincipal() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
