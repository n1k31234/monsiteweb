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

    private lateinit var base: String
    private lateinit var hoteBase: String
    private var portBase: Int = 0
    private var echec = false

    private var selecteurFichiers: ValueCallback<Array<Uri>>? = null
    private var demandeCamera: PermissionRequest? = null

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ServerStore.base(this)
        if (b == null) { choisirAutreServeur(); return }
        base = b
        val u = Uri.parse(base)
        hoteBase = u.host ?: ""
        portBase = if (u.port == -1) (if (u.scheme == "https") 443 else 80) else u.port

        setContentView(R.layout.activity_web)
        window.statusBarColor = android.graphics.Color.parseColor("#073B5E")
        web = findViewById(R.id.web)
        barre = findViewById(R.id.barre)
        erreur = findViewById(R.id.erreur)
        erreurDetail = findViewById(R.id.erreur_detail)

        findViewById<Button>(R.id.bouton_reessayer).setOnClickListener {
            erreur.visibility = View.GONE
            web.loadUrl(base)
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
                val interne = (schema == "http" || schema == "https") && u.host == hoteBase &&
                    (if (u.port == -1) (if (schema == "https") 443 else 80) else u.port) == portBase
                if (interne) return false
                // Lien externe (WhatsApp, e-mail, téléphone, site web…) : ouvert dans l'application adaptée.
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: ActivityNotFoundException) {}
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    echec = true
                    erreurDetail.text = base + "\n" + error.description
                    erreur.visibility = View.VISIBLE
                }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                // Certificat auto-signé d'un serveur local : accepté seulement pour le serveur enregistré.
                if (Uri.parse(error.url).host == hoteBase) handler.proceed() else handler.cancel()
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
            try {
                val nom = URLUtil.guessFileName(url, contenu, mime)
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

        if (savedInstanceState != null) web.restoreState(savedInstanceState) else web.loadUrl(base)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::web.isInitialized) web.saveState(outState)
    }

    override fun onPause() { super.onPause(); if (::web.isInitialized) { web.onPause(); CookieManager.getInstance().flush() } }
    override fun onResume() { super.onResume(); if (::web.isInitialized) web.onResume() }

    override fun onDestroy() {
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) { web.goBack(); return }
        AlertDialog.Builder(this)
            .setTitle(R.string.leave_title)
            .setItems(arrayOf(getString(R.string.change_server), getString(R.string.quit))) { _, quel ->
                if (quel == 0) choisirAutreServeur() else finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun choisirAutreServeur() {
        ServerStore.oublier(this)
        CookieManager.getInstance().removeAllCookies(null)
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
    return ouvre.apply(window, arguments);
  };
})();
""".trimIndent()
    }
}
