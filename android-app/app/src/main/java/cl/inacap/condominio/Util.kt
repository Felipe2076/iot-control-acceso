package cl.inacap.condominio

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

fun Activity.toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

/** TARJETA -> "Tarjeta", LLAVERO -> "Llavero"; sin tipo = UID no registrado. */
fun nombreTipo(tipo: String?) = when (tipo) { "TARJETA" -> "Tarjeta"; "LLAVERO" -> "Llavero"; else -> "No registrado" }

/** Ejecuta [ok] si la API respondió bien; si el token venció vuelve al login; si no, muestra el error. */
fun Activity.siOk(r: Api.Respuesta, ok: () -> Unit) {
    if (isDestroyed) return
    when {
        r.code == 401 -> {
            Sesion.cerrar(this)
            startActivity(Intent(this, LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        }
        r.ok -> ok()
        else -> toast(r.error())
    }
}

data class Campo(val hint: String, val tipo: Int = InputType.TYPE_CLASS_TEXT, val valor: String = "")

/** Diálogo con varios campos de texto; entrega los valores en el mismo orden. */
fun Activity.formulario(titulo: String, campos: List<Campo>, alGuardar: (List<String>) -> Unit) {
    val dp = resources.displayMetrics.density.toInt()
    val caja = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(20 * dp, 8 * dp, 20 * dp, 0)
    }
    val edits = campos.map { c ->
        EditText(this).apply { hint = c.hint; inputType = c.tipo; setText(c.valor) }.also { caja.addView(it) }
    }
    AlertDialog.Builder(this)
        .setTitle(titulo)
        .setView(caja)
        .setPositiveButton("Guardar") { _, _ -> alGuardar(edits.map { it.text.toString() }) }
        .setNegativeButton("Cancelar", null)
        .show()
}

/** Lista de opciones; entrega el índice elegido. */
fun Activity.elegir(titulo: String, opciones: List<String>, alElegir: (Int) -> Unit) {
    AlertDialog.Builder(this).setTitle(titulo).setItems(opciones.toTypedArray()) { _, i -> alElegir(i) }.show()
}

fun Activity.confirmar(msg: String, alAceptar: () -> Unit) {
    AlertDialog.Builder(this).setMessage(msg)
        .setPositiveButton("Sí") { _, _ -> alAceptar() }
        .setNegativeButton("No", null).show()
}
