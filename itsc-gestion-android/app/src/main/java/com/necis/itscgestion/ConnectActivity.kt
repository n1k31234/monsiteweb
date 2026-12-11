package com.necis.itscgestion

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import com.google.zxing.integration.android.IntentIntegrator

/**
 * Premier écran : serveur du magasin (réseau local) et/ou accès à distance (relais + lien d'appairage du DG).
 * Les réglages sont testés avant d'être enregistrés ; ensuite l'écran n'est plus montré.
 */
class ConnectActivity : Activity() {

    private lateinit var champHote: EditText
    private lateinit var champPort: EditText
    private lateinit var caseHttps: CheckBox
    private lateinit var champRelais: EditText
    private lateinit var champLien: EditText
    private lateinit var bouton: Button
    private lateinit var progression: ProgressBar
    private lateinit var message: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Réglages déjà connus : on ouvre directement le logiciel (page de connexion habituelle).
        val change = intent.getBooleanExtra(EXTRA_CHANGER, false)
        if (!change && ServerStore.configure(this)) {
            ouvrirLogiciel()
            return
        }

        setContentView(R.layout.activity_connect)
        window.statusBarColor = Color.parseColor("#073B5E")
        champHote = findViewById(R.id.champ_hote)
        champPort = findViewById(R.id.champ_port)
        caseHttps = findViewById(R.id.case_https)
        champRelais = findViewById(R.id.champ_relais)
        champLien = findViewById(R.id.champ_lien)
        bouton = findViewById(R.id.bouton_connecter)
        progression = findViewById(R.id.progression)
        message = findViewById(R.id.message)

        champHote.setText(ServerStore.hote(this))
        champPort.setText(ServerStore.port(this).toString())
        caseHttps.isChecked = ServerStore.https(this)
        champRelais.setText(ServerStore.relais(this))
        champLien.setText(ServerStore.appairage(this).let { if (it.isEmpty()) "" else ServerStore.relais(this) + "/#" + it })

        findViewById<Button>(R.id.bouton_scanner).setOnClickListener {
            IntentIntegrator(this)
                .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                .setBeepEnabled(false)
                .setOrientationLocked(false)
                .setPrompt("")
                .initiateScan()
        }
        bouton.setOnClickListener { tester() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val r = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (r != null) {
            val contenu = r.contents
            if (contenu != null) remplirLien(contenu.trim())
            return
        }
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
    }

    /** Un lien d'appairage « https://relais/#ajout=… » renseigne aussi l'adresse du relais. */
    private fun remplirLien(lien: String) {
        champLien.setText(lien)
        val (relais, _) = decouperLien(lien)
        if (relais.isNotEmpty() && champRelais.text.toString().isBlank()) champRelais.setText(relais)
    }

    private fun ouvrirLogiciel() {
        startActivity(Intent(this, WebActivity::class.java))
        finish()
    }

    private fun montrer(texte: String, ok: Boolean) {
        message.text = texte
        message.setTextColor(Color.parseColor(if (ok) "#1F6B30" else "#8E2A1C"))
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

    /** « https://relais.exemple.com/#ajout=XYZ » -> ("https://relais.exemple.com", "ajout=XYZ"). */
    private fun decouperLien(brut: String): Pair<String, String> {
        val l = brut.trim()
        val i = l.indexOf("#ajout=")
        if (i < 0) return Pair("", "")
        val relais = l.substring(0, i).trimEnd('/')
        val jeton = l.substring(i + 1).takeWhile { !it.isWhitespace() }
        return Pair(relais, jeton)
    }

    private fun adresseRelaisValide(r: String) =
        (r.startsWith("https://") || r.startsWith("http://")) && r.length > 10 && r.length <= 200 && !r.contains(' ')

    private fun tester() {
        // --- Réseau local (facultatif) ---
        val brutHote = champHote.text.toString()
        var local: Triple<Boolean, String, Int>? = null
        if (brutHote.isNotBlank()) {
            val (hote, portSaisi) = nettoyerHote(brutHote)
            if (hote.isEmpty()) { montrer(getString(R.string.err_host), false); return }
            val port = portSaisi ?: champPort.text.toString().trim().toIntOrNull()
            if (port == null || port < 1 || port > 65535) { montrer(getString(R.string.err_port), false); return }
            local = Triple(caseHttps.isChecked, hote, port)
        }

        // --- Accès distant (facultatif) ---
        var relais = champRelais.text.toString().trim().trimEnd('/')
        var appairage = ""
        val lienBrut = champLien.text.toString().trim()
        if (lienBrut.isNotEmpty()) {
            val (r, j) = decouperLien(lienBrut)
            if (j.isEmpty()) { montrer(getString(R.string.err_pair), false); return }
            appairage = j
            if (relais.isEmpty()) relais = r
        }
        if (relais.isNotEmpty() && !adresseRelaisValide(relais)) { montrer(getString(R.string.err_relay_url), false); return }
        if (local == null && relais.isEmpty()) { montrer(getString(R.string.err_need_one), false); return }

        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(champHote.windowToken, 0)
        bouton.isEnabled = false
        progression.visibility = View.VISIBLE
        montrer(getString(R.string.testing), true)

        val relaisFinal = relais
        val appairageFinal = appairage
        val local0 = local
        Thread {
            var localFinal = local0
            // 0.63 — Android ne sait pas résoudre les noms « xxx.local » : si l'adresse saisie ne répond pas (nom .local,
            // ancienne adresse IP), on cherche le serveur sur le réseau du téléphone et on enregistre son adresse IP.
            localFinal?.let { l ->
                if (Sonde.serveur(ServerStore.base(l.first, l.second, l.third)) == null) {
                    val ip = Decouverte.chercher(l.third, l.first, l.second)
                    if (ip != null) localFinal = Triple(l.first, ip, l.third)
                }
            }
            val localCherche = localFinal
            // Le serveur local peut être injoignable simplement parce que le téléphone est hors du magasin :
            // seul un « serveur qui répond mais n'est pas ITSC » est une erreur ; le reste est signalé.
            val versionLocale = localCherche?.let { Sonde.serveur(ServerStore.base(it.first, it.second, it.third)) }
            val relaisOk = if (relaisFinal.isNotEmpty()) Sonde.relais(relaisFinal) else true
            runOnUiThread {
                bouton.isEnabled = true
                progression.visibility = View.GONE
                val lignes = ArrayList<String>()
                var bloquant = false
                if (localCherche != null) {
                    when {
                        versionLocale == null -> {
                            if (relaisFinal.isEmpty()) { lignes.add(getString(R.string.err_unreachable)); bloquant = true }
                            else lignes.add(getString(R.string.warn_local))
                        }
                        versionLocale.isEmpty() -> { lignes.add(getString(R.string.err_not_itsc)); bloquant = true }
                        else -> lignes.add(getString(R.string.ok_local, versionLocale))
                    }
                }
                if (relaisFinal.isNotEmpty()) {
                    if (relaisOk) lignes.add(getString(R.string.ok_relay))
                    else { lignes.add(getString(R.string.err_relay)); if (localCherche == null || versionLocale == null) bloquant = true }
                }
                if (bloquant) {
                    montrer(lignes.joinToString("\n\n"), false)
                } else {
                    ServerStore.enregistrer(this, localCherche, relaisFinal, appairageFinal)
                    lignes.add(getString(R.string.ok_saved))
                    montrer(lignes.joinToString("\n\n"), true)
                    message.postDelayed({ ouvrirLogiciel() }, 1200)
                }
            }
        }.start()
    }

    companion object {
        const val EXTRA_CHANGER = "changer_serveur"
    }
}
