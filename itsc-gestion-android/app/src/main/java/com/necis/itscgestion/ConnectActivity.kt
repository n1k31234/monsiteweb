package com.necis.itscgestion

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Premier écran : adresse IP et port du serveur ITSC Gestion.
 * La connexion est testée avant d'être enregistrée ; ensuite l'écran n'est plus montré.
 */
class ConnectActivity : Activity() {

    private lateinit var champHote: EditText
    private lateinit var champPort: EditText
    private lateinit var caseHttps: CheckBox
    private lateinit var bouton: Button
    private lateinit var progression: ProgressBar
    private lateinit var message: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Serveur déjà connu : on ouvre directement le logiciel (page de connexion habituelle).
        val change = intent.getBooleanExtra(EXTRA_CHANGER, false)
        if (!change && ServerStore.base(this) != null) {
            ouvrirLogiciel()
            return
        }

        setContentView(R.layout.activity_connect)
        window.statusBarColor = android.graphics.Color.parseColor("#073B5E")
        champHote = findViewById(R.id.champ_hote)
        champPort = findViewById(R.id.champ_port)
        caseHttps = findViewById(R.id.case_https)
        bouton = findViewById(R.id.bouton_connecter)
        progression = findViewById(R.id.progression)
        message = findViewById(R.id.message)

        champHote.setText(ServerStore.hote(this).ifEmpty { ServerStore.precedent(this) })
        champPort.setText(ServerStore.port(this).toString())
        caseHttps.isChecked = ServerStore.https(this)

        bouton.setOnClickListener { tester() }
        champPort.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { tester(); true } else false
        }
    }

    private fun ouvrirLogiciel() {
        startActivity(Intent(this, WebActivity::class.java))
        finish()
    }

    private fun montrer(texte: String, ok: Boolean) {
        message.text = texte
        message.setTextColor(if (ok) Color.parseColor("#1F6B30") else Color.parseColor("#8E2A1C"))
        message.visibility = View.VISIBLE
    }

    /** Accepte « 192.168.1.10 », « http://192.168.1.10:8450/ », « serveur.local »… */
    private fun nettoyerHote(brut: String): Pair<String, Int?> {
        var h = brut.trim().removePrefix("http://").removePrefix("https://").substringBefore('/').trim()
        var port: Int? = null
        if (h.count { it == ':' } == 1) {
            port = h.substringAfter(':').toIntOrNull()
            h = h.substringBefore(':')
        }
        return Pair(h, port)
    }

    private fun tester() {
        val (hote, portSaisi) = nettoyerHote(champHote.text.toString())
        if (hote.isEmpty()) { montrer(getString(R.string.err_host), false); return }
        val port = portSaisi ?: champPort.text.toString().trim().toIntOrNull()
        if (port == null || port < 1 || port > 65535) { montrer(getString(R.string.err_port), false); return }
        val https = caseHttps.isChecked

        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(champHote.windowToken, 0)
        bouton.isEnabled = false
        progression.visibility = View.VISIBLE
        montrer(getString(R.string.testing), true)

        Thread {
            val resultat = sonder(ServerStore.base(https, hote, port))
            runOnUiThread {
                bouton.isEnabled = true
                progression.visibility = View.GONE
                when {
                    resultat == null -> montrer(getString(R.string.err_unreachable), false)
                    resultat.isEmpty() -> montrer(getString(R.string.err_not_itsc), false)
                    else -> {
                        ServerStore.enregistrer(this, https, hote, port)
                        montrer(getString(R.string.ok_found, resultat), true)
                        message.postDelayed({ ouvrirLogiciel() }, 700)
                    }
                }
            }
        }.start()
    }

    /**
     * Interroge /api/systeme/etat. Retourne la version du serveur si c'est bien ITSC Gestion,
     * "" si le serveur répond mais n'est pas ITSC Gestion, null si injoignable.
     */
    private fun sonder(base: String): String? {
        return try {
            val cx = URL("$base/api/systeme/etat").openConnection() as HttpURLConnection
            if (cx is HttpsURLConnection) {
                // Serveur local à certificat auto-signé : accepté uniquement pour ce test.
                val tout = arrayOf<TrustManager>(object : X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
                    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                })
                val ctx = SSLContext.getInstance("TLS")
                ctx.init(null, tout, SecureRandom())
                cx.sslSocketFactory = ctx.socketFactory
                cx.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
            }
            cx.connectTimeout = 5000
            cx.readTimeout = 7000
            cx.requestMethod = "GET"
            cx.setRequestProperty("Accept", "application/json")
            val code = cx.responseCode
            val corps = (if (code in 200..299) cx.inputStream else cx.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            cx.disconnect()
            if (code == 200 && corps.contains("\"installe\"")) {
                Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(corps)?.groupValues?.get(1) ?: "?"
            } else ""
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        const val EXTRA_CHANGER = "changer_serveur"
    }
}
