package com.necis.itscgestion

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.http.SslError
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONArray
import java.io.File

/**
 * Affiche le logiciel ITSC Gestion (la même interface que sur ordinateur, adaptée au téléphone)
 * dans une vue web plein écran, avec : téléversement de fichiers, caméra (scan de codes),
 * téléchargements, ouverture/partage de PDF (WhatsApp…).
 */
class WebActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var barre: ProgressBar
    private lateinit var erreur: View
    private lateinit var erreurDetail: TextView
    private lateinit var bandeau: TextView

    // Origines autorisées dans la vue web : serveur local du magasin et relais d'accès distant.
    private val origines = ArrayList<Pair<String, Int>>()
    private var hoteLocal = ""
    private var modeLocal = true
    private var secours = false
    private var enChargement = false
    private var courante = ""
    private var echec = false

    private var selecteurFichiers: ValueCallback<Array<Uri>>? = null
    private var demandeCamera: PermissionRequest? = null

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!ServerStore.configure(this)) { choisirAutreServeur(); return }

        setContentView(R.layout.activity_web)
        window.statusBarColor = android.graphics.Color.parseColor("#073B5E")
        web = findViewById(R.id.web)
        barre = findViewById(R.id.barre)
        erreur = findViewById(R.id.erreur)
        erreurDetail = findViewById(R.id.erreur_detail)
        bandeau = findViewById(R.id.bandeau)
        surveillerReseau()

        ServerStore.baseLocale(this)?.let { ajouterOrigine(it); hoteLocal = Uri.parse(it).host ?: "" }
        ServerStore.relais(this).takeIf { it.isNotEmpty() }?.let { ajouterOrigine(it) }

        findViewById<Button>(R.id.bouton_reessayer).setOnClickListener {
            erreur.visibility = View.GONE
            demarrer()
        }
        findViewById<Button>(R.id.bouton_changer).setOnClickListener { choisirAutreServeur() }

        nettoyerPartages()

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = false
            setSupportZoom(false)
            builtInZoomControls = false
            allowFileAccess = false
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = userAgentString + " ITSCAndroid"   // la page de connexion y coche « Rester connecté » d'office
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.addJavascriptInterface(Pont(), "ITSCAndroid")

        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                echec = false
                injecterPont(view)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                injecterPont(view)
                if (!echec) erreur.visibility = View.GONE
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                val schema = u.scheme ?: ""
                if (schema == "blob" || schema == "data" || schema == "about") return false
                val interne = (schema == "http" || schema == "https") && origines.contains(Pair(u.host ?: "", portDe(u)))
                if (interne) return false
                // Lien externe (WhatsApp, e-mail, téléphone, site web…) : ouvert dans l'application adaptée.
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: ActivityNotFoundException) {}
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    // Serveur local injoignable (on n'est plus au magasin) : bascule sur l'accès distant.
                    val urlRelais = ServerStore.urlRelais(this@WebActivity)
                    if (modeLocal && !secours && urlRelais != null) {
                        secours = true
                        ouvrir(urlRelais, false)
                        return
                    }
                    echec = true
                    erreurDetail.text = (request.url?.let { it.scheme + "://" + it.host } ?: "") + "\n" + error.description
                    erreur.visibility = View.VISIBLE
                    relance.removeCallbacks(essai)
                    relance.postDelayed(essai, 15000)
                }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                // Certificat auto-signé d'un serveur local : accepté seulement pour le serveur enregistré.
                if (hoteLocal.isNotEmpty() && Uri.parse(error.url).host == hoteLocal) handler.proceed() else handler.cancel()
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, progress: Int) {
                barre.progress = progress
                barre.visibility = if (progress in 1..99) View.VISIBLE else View.GONE
            }

            override fun onShowFileChooser(
                view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams
            ): Boolean {
                selecteurFichiers?.onReceiveValue(null)
                selecteurFichiers = callback
                return try {
                    startActivityForResult(params.createIntent(), CODE_FICHIER)
                    true
                } catch (e: Exception) {
                    selecteurFichiers = null
                    false
                }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val veutCamera = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                    if (!veutCamera) { request.deny(); return@runOnUiThread }
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                    } else {
                        demandeCamera = request
                        requestPermissions(arrayOf(Manifest.permission.CAMERA), CODE_CAMERA)
                    }
                }
            }
        }

        web.setDownloadListener { url, agent, contenu, mime, _ ->
            if (url.startsWith("blob:")) {
                // Gérés par le pont JavaScript (voir injecterPont).
                return@setDownloadListener
            }
            val nom = URLUtil.guessFileName(url, contenu, mime)
            if (mime.equals("application/pdf", true) || nom.endsWith(".pdf", true)) {
                afficherPdfDepuisUrl(url, agent, nom)
                return@setDownloadListener
            }
            try {
                val r = DownloadManager.Request(Uri.parse(url))
                r.setMimeType(mime)
                r.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                r.addRequestHeader("User-Agent", agent)
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nom)
                (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
                Toast.makeText(this, nom, Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
            }
        }

        demarrer()
    }

    /** Télécharge le PDF dans le cache puis l'affiche directement dans le lecteur intégré. */
    private fun afficherPdfDepuisUrl(url: String, agent: String, nom: String) {
        Toast.makeText(this, nom, Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.setRequestProperty("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                c.setRequestProperty("User-Agent", agent)
                c.connectTimeout = 15000; c.readTimeout = 60000
                val f = File(dossierPartage(), nomSur(nom))
                c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                runOnUiThread { ouvrirPdf(f, nom) }
            } catch (e: Exception) {
                // Repli : téléchargement classique
                runOnUiThread {
                    try {
                        val r = DownloadManager.Request(Uri.parse(url))
                        r.setMimeType("application/pdf")
                        r.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                        r.addRequestHeader("User-Agent", agent)
                        r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nom)
                        (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
                    } catch (_: Exception) { Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show() }
                }
            }
        }.start()
    }

    private fun ouvrirPdf(f: File, nom: String) {
        startActivity(Intent(this, PdfActivity::class.java)
            .putExtra(PdfActivity.EXTRA_FICHIER, f.absolutePath).putExtra(PdfActivity.EXTRA_NOM, nom))
    }

    private fun ajouterOrigine(adresse: String) {
        val u = Uri.parse(adresse)
        origines.add(Pair(u.host ?: "", portDe(u)))
    }

    private fun portDe(u: Uri): Int =
        if (u.port == -1) (if (u.scheme == "https") 443 else 80) else u.port

    /**
     * Choisit où aller : le serveur du magasin s'il répond (téléphone sur le réseau local),
     * sinon l'accès à distance (relais). Reconnaît ainsi tout seul où se trouve l'utilisateur.
     */
    private fun demarrer() {
        if (enChargement) return
        enChargement = true
        secours = false
        barre.visibility = View.VISIBLE
        barre.isIndeterminate = true
        val local = ServerStore.baseLocale(this)
        val relais = ServerStore.urlRelais(this)
        Thread {
            var base = local
            var versLocal = when {
                local == null -> false
                else -> Sonde.serveur(local, 2500, 3500)?.isNotEmpty() == true
            }
            // L'adresse enregistrée ne répond plus : le serveur a peut-être changé d'adresse IP (routeur, redémarrage).
            // On le recherche sur le réseau du téléphone et on retient sa nouvelle adresse.
            if (!versLocal && local != null && Sonde.serveur(local, 3000, 4000)?.isNotEmpty() != true) {
                val trouve = Decouverte.chercher(ServerStore.port(this), ServerStore.https(this), ServerStore.hote(this))
                if (trouve != null) {
                    ServerStore.changerHote(this, trouve)
                    base = ServerStore.baseLocale(this)
                    versLocal = true
                    runOnUiThread { Toast.makeText(this, getString(R.string.serveur_retrouve, trouve), Toast.LENGTH_LONG).show() }
                }
            }
            runOnUiThread {
                enChargement = false
                barre.isIndeterminate = false
                barre.visibility = View.GONE
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (versLocal && base != null) { ajouterOrigine(base); hoteLocal = Uri.parse(base).host ?: ""; ouvrir(base, true) }
                else if (relais != null) ouvrir(relais, false)
                else planifierNouvelEssai()
            }
        }.start()
    }

    // Changement de réseau (retour au magasin, départ, Wi-Fi coupé) : on choisit de nouveau où se connecter, sans attendre
    // un nouveau lancement de l'application.
    private var reseauActuel: android.net.Network? = null
    private val debut = System.currentTimeMillis()
    private val changement = Runnable { if (!isFinishing && !isDestroyed && ServerStore.configure(this)) demarrer() }
    private fun surveillerReseau() {
        val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        try {
            cm.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) { signaler(network) }
                override fun onLost(network: android.net.Network) { signaler(null) }
            })
        } catch (e: Exception) { /* sans surveillance : le choix se refait à chaque ouverture */ }
    }
    private fun signaler(reseau: android.net.Network?) {
        if (reseau == reseauActuel) return
        reseauActuel = reseau
        if (System.currentTimeMillis() - debut < 4000) return      // premier réseau détecté au lancement
        relance.removeCallbacks(changement)
        relance.postDelayed(changement, 2500)                      // attend que la connexion soit stable
    }

    // Serveur injoignable et pas d'accès distant : on réessaie tout seul toutes les 15 secondes (PC qui se réveille,
    // Wi-Fi qui revient…), sans attendre que l'utilisateur appuie sur « Réessayer ».
    private val relance = android.os.Handler(android.os.Looper.getMainLooper())
    private val essai = Runnable { if (!isFinishing && !isDestroyed && echec) demarrer() }
    private fun planifierNouvelEssai() {
        echec = true
        erreurDetail.text = getString(R.string.serveur_injoignable)
        erreur.visibility = View.VISIBLE
        relance.removeCallbacks(essai)
        relance.postDelayed(essai, 15000)
    }

    private fun ouvrir(adresse: String, local: Boolean) {
        modeLocal = local
        courante = adresse
        echec = false
        erreur.visibility = View.GONE
        Toast.makeText(this, if (local) R.string.mode_local else R.string.mode_remote, Toast.LENGTH_SHORT).show()
        // Accès à distance : bandeau permanent, pour savoir que les données viennent du relais (le PC du magasin peut être éteint)
        bandeau.visibility = if (local) View.GONE else View.VISIBLE
        CookieManager.getInstance().flush()
        web.loadUrl(adresse)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::web.isInitialized) web.saveState(outState)
    }

    override fun onPause() { super.onPause(); if (::web.isInitialized) { web.onPause(); CookieManager.getInstance().flush() } }
    override fun onResume() { super.onResume(); if (::web.isInitialized) web.onResume() }

    override fun onDestroy() {
        relance.removeCallbacks(essai)
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) { web.goBack(); return }
        AlertDialog.Builder(this)
            .setTitle(R.string.leave_title)
            .setItems(arrayOf(getString(R.string.change_settings), getString(R.string.quit))) { _, quel ->
                if (quel == 0) choisirAutreServeur() else finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun choisirAutreServeur() {
        startActivity(Intent(this, ConnectActivity::class.java).putExtra(ConnectActivity.EXTRA_CHANGER, true))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == CODE_FICHIER) {
            val resultat = if (resultCode == RESULT_OK)
                WebChromeClient.FileChooserParams.parseResult(resultCode, data) else null
            selecteurFichiers?.onReceiveValue(resultat)
            selecteurFichiers = null
            return
        }
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == CODE_CAMERA) {
            val d = demandeCamera
            demandeCamera = null
            if (d != null) {
                if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED)
                    d.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else d.deny()
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Pont JavaScript : le logiciel crée des fichiers en mémoire (PDF, Excel…) et utilise
    // « navigator.share » pour WhatsApp. Une vue web Android ne sait faire ni l'un ni l'autre :
    // ce pont transmet les fichiers à Android qui les ouvre ou les partage.
    // ---------------------------------------------------------------------------------------------

    private fun injecterPont(v: WebView) {
        v.evaluateJavascript(SCRIPT_PONT, null)
    }

    private fun dossierPartage(): File = File(cacheDir, "partage").apply { mkdirs() }

    private fun nettoyerPartages() {
        val limite = System.currentTimeMillis() - 24L * 3600 * 1000
        dossierPartage().listFiles()?.forEach { if (it.lastModified() < limite) it.delete() }
    }

    private fun nomSur(nom: String): String {
        val n = nom.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "document" }
        return n.take(80)
    }

    private fun ecrire(nom: String, base64: String): File {
        val f = File(dossierPartage(), nomSur(nom))
        f.writeBytes(Base64.decode(base64, Base64.DEFAULT))
        return f
    }

    private fun uriDe(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.fichiers", f)

    private inner class Pont {
        /** Ouvre un fichier généré par le logiciel (PDF, Excel…) avec l'application adaptée. */
        @JavascriptInterface
        fun ouvrir(nom: String, mime: String, donnees: String) {
            val f = try { ecrire(nom, donnees) } catch (e: Exception) { return }
            runOnUiThread {
                val type = mime.ifEmpty { "application/octet-stream" }
                if (type.equals("application/pdf", true) || nom.endsWith(".pdf", true)) { ouvrirPdf(f, nom); return@runOnUiThread }
                val voir = Intent(Intent.ACTION_VIEW).setDataAndType(uriDe(f), type)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    startActivity(voir)
                } catch (_: ActivityNotFoundException) {
                    try {
                        val envoi = Intent(Intent.ACTION_SEND).setType(type)
                            .putExtra(Intent.EXTRA_STREAM, uriDe(f))
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        startActivity(Intent.createChooser(envoi, getString(R.string.share_title)))
                    } catch (_: Exception) {
                        Toast.makeText(this@WebActivity, R.string.no_app, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        /** Lien externe (WhatsApp, site…) : ouvert par l'application du téléphone. */
        @JavascriptInterface
        fun ouvrirExterne(adresse: String) {
            runOnUiThread {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(adresse))) }
                catch (_: Exception) { Toast.makeText(this@WebActivity, R.string.no_app, Toast.LENGTH_LONG).show() }
            }
        }

        /** Accès distant : enregistre le relais et le lien d'appairage du DG sur ce téléphone (sans scanner de QR code). */
        @JavascriptInterface
        fun configurerDistant(lien: String) {
            val i = lien.indexOf("#ajout=")
            if (i < 0) return
            val relais = lien.substring(0, i).trimEnd('/')
            val jeton = lien.substring(i + 1).takeWhile { !it.isWhitespace() }
            if (!(relais.startsWith("https://") || relais.startsWith("http://")) || jeton.length < 8) return
            val local = if (ServerStore.aLocal(this@WebActivity))
                Triple(ServerStore.https(this@WebActivity), ServerStore.hote(this@WebActivity), ServerStore.port(this@WebActivity)) else null
            ServerStore.enregistrer(this@WebActivity, local, relais, jeton)
        }

        /** Équivalent de navigator.share({ files, text }) : feuille de partage Android (WhatsApp…). */
        @JavascriptInterface
        fun partager(texte: String, fichiersJson: String) {
            val liste = try { JSONArray(fichiersJson) } catch (e: Exception) { JSONArray() }
            val uris = ArrayList<Uri>()
            var type = "*/*"
            for (i in 0 until liste.length()) {
                val o = liste.getJSONObject(i)
                try {
                    uris.add(uriDe(ecrire(o.getString("n"), o.getString("d"))))
                    type = if (i == 0) o.optString("m", "*/*").ifEmpty { "*/*" } else "*/*"
                } catch (_: Exception) {}
            }
            runOnUiThread {
                val envoi = if (uris.size > 1) Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                else Intent(Intent.ACTION_SEND).also { if (uris.isNotEmpty()) it.putExtra(Intent.EXTRA_STREAM, uris[0]) }
                envoi.setType(if (uris.isEmpty()) "text/plain" else type)
                if (texte.isNotEmpty()) envoi.putExtra(Intent.EXTRA_TEXT, texte)
                envoi.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                try {
                    startActivity(Intent.createChooser(envoi, getString(R.string.share_title)))
                } catch (_: Exception) {
                    Toast.makeText(this@WebActivity, R.string.no_app, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    companion object {
        private const val CODE_FICHIER = 1001
        private const val CODE_CAMERA = 1002

        private val SCRIPT_PONT = """
(function () {
  if (window.__itscAndroid || !window.ITSCAndroid) return;
  window.__itscAndroid = true;
  function b64(blob) {
    return new Promise(function (ok, ko) {
      var r = new FileReader();
      r.onload = function () { var s = String(r.result); ok(s.substring(s.indexOf(',') + 1)); };
      r.onerror = ko;
      r.readAsDataURL(blob);
    });
  }
  function ext(m) {
    if (m === 'application/pdf') return '.pdf';
    if (m && m.indexOf('spreadsheetml') >= 0) return '.xlsx';
    if (m === 'text/csv') return '.csv';
    if (m && m.indexOf('image/') === 0) return '.' + m.split('/')[1].split(';')[0];
    return '';
  }
  function ouvrirBlob(url, nom) {
    fetch(url).then(function (r) { return r.blob(); }).then(function (b) {
      return b64(b).then(function (d) { ITSCAndroid.ouvrir(nom || ('document' + ext(b.type)), b.type || '', d); });
    });
  }
  // Liens « target=_blank » (ex. « Ouvrir le PDF » du récapitulatif) : la vue web les ignore ; on les traite ici.
  function nomEntete(r, defaut) {
    var cd = r.headers.get('Content-Disposition') || '';
    var m = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(cd);
    return m ? decodeURIComponent(m[1]) : defaut;
  }
  function ouvrirUrl(u) {
    var a = document.createElement('a'); a.href = u; var abs = a.href;
    if (abs.indexOf(location.origin) !== 0) { ITSCAndroid.ouvrirExterne(abs); return; }
    fetch(abs, { credentials: 'include' }).then(function (r) {
      return r.blob().then(function (b) { return { b: b, r: r }; });
    }).then(function (x) {
      if ((x.b.type || '').indexOf('text/html') === 0) { window.location.href = abs; return; }
      return b64(x.b).then(function (d) {
        ITSCAndroid.ouvrir(nomEntete(x.r, 'document' + ext(x.b.type)), x.b.type || '', d);
      });
    });
  }
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest ? e.target.closest('a') : null;
    if (!a || !a.href || a.target !== '_blank' || a.href.indexOf('blob:') === 0) return;
    e.preventDefault(); e.stopPropagation(); ouvrirUrl(a.href);
  }, true);
  navigator.canShare = function (d) { return !!(d && d.files && d.files.length); };
  navigator.share = function (d) {
    var fs = (d && d.files) ? Array.prototype.slice.call(d.files) : [];
    return Promise.all(fs.map(function (f) {
      return b64(f).then(function (x) { return { n: f.name, m: f.type, d: x }; });
    })).then(function (a) { ITSCAndroid.partager(String((d && (d.text || d.url)) || ''), JSON.stringify(a)); });
  };
  var clic = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () {
    if (this.href && this.href.indexOf('blob:') === 0) { ouvrirBlob(this.href, this.download || ''); return; }
    return clic.apply(this, arguments);
  };
  var ouvre = window.open;
  window.open = function (url) {
    if (url && String(url).indexOf('blob:') === 0) { ouvrirBlob(String(url), ''); return null; }
    if (url) { ouvrirUrl(String(url)); return null; }
    return ouvre.apply(window, arguments);
  };
})();
""".trimIndent()
    }
}
