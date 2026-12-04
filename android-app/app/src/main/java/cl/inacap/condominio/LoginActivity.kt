package cl.inacap.condominio

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import org.json.JSONObject

class LoginActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Sesion.cargar(this)) { abrirPrincipal(); return }
        setContentView(R.layout.activity_login)

        val email = findViewById<EditText>(R.id.email)
        val password = findViewById<EditText>(R.id.password)
        val btn = findViewById<Button>(R.id.btnIngresar)

        btn.setOnClickListener {
            if (email.text.isBlank() || password.text.isEmpty()) { toast("Completa email y contraseña"); return@setOnClickListener }
            btn.isEnabled = false
            val cuerpo = JSONObject().put("email", email.text.toString().trim()).put("password", password.text.toString())
            Api.llamar("POST", "/login", cuerpo) { r ->
                btn.isEnabled = true
                if (!r.ok) { toast(r.error()); return@llamar }
                val o = r.obj()
                val u = o.getJSONObject("usuario")
                Sesion.guardar(this, o.getString("token"), u.getString("nombre"), u.getString("rol"))
                abrirPrincipal()
            }
        }
    }

    private fun abrirPrincipal() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
