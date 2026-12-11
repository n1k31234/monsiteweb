package com.necis.itscgestion

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Lecteur de PDF intégré : le rapport s'affiche directement à l'écran (sans télécharger ni dépendre d'une
 * autre application). Boutons : partager (WhatsApp…) et ouvrir avec une autre application.
 */
class PdfActivity : Activity() {

    private var rendu: PdfRenderer? = null
    private var descripteur: ParcelFileDescriptor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#073B5E")
        val chemin = intent.getStringExtra(EXTRA_FICHIER)
        val fichier = if (chemin != null) File(chemin) else null
        if (fichier == null || !fichier.exists()) { finish(); return }
        val nom = intent.getStringExtra(EXTRA_NOM) ?: fichier.name

        val racine = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#DDE3E8")) }
        val barre = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#073B5E")); setPadding(16, 8, 16, 8)
        }
        val titre = TextView(this).apply {
            text = nom; setTextColor(Color.WHITE); textSize = 15f; maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val partager = Button(this).apply { text = getString(R.string.share_title); setOnClickListener { envoyer(fichier, true) } }
        val ouvrir = Button(this).apply { text = getString(R.string.ouvrir_avec); setOnClickListener { envoyer(fichier, false) } }
        val fermer = Button(this).apply { text = "✕"; setOnClickListener { finish() } }
        barre.addView(titre); barre.addView(partager); barre.addView(ouvrir); barre.addView(fermer)
        racine.addView(barre, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val pages = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(8, 8, 8, 8) }
        val defil = ScrollView(this).apply { addView(pages) }
        racine.addView(defil, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(racine)

        try {
            val d = ParcelFileDescriptor.open(fichier, ParcelFileDescriptor.MODE_READ_ONLY)
            descripteur = d
            rendu = PdfRenderer(d)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.no_app, Toast.LENGTH_LONG).show(); finish(); return
        }
        val r = rendu ?: return
        val largeur = (resources.displayMetrics.widthPixels - 16).coerceAtLeast(300)
        // Rendu page par page hors du fil principal ; chaque page est ajoutée dès qu'elle est prête.
        Thread {
            for (i in 0 until r.pageCount) {
                try {
                    val bmp = synchronized(r) {
                        val p = r.openPage(i)
                        val h = (largeur.toFloat() * p.height / p.width).toInt()
                        val b = Bitmap.createBitmap(largeur * 2, h * 2, Bitmap.Config.ARGB_8888)
                        b.eraseColor(Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        p.close()
                        b
                    }
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        val v = ImageView(this).apply {
                            setImageBitmap(bmp); adjustViewBounds = true
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).also { it.bottomMargin = 12 }
                        }
                        pages.addView(v)
                    }
                } catch (_: Exception) { break }
            }
        }.start()
    }

    private fun envoyer(f: File, partage: Boolean) {
        val uri = FileProvider.getUriForFile(this, "$packageName.fichiers", f)
        try {
            if (partage) {
                val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(i, getString(R.string.share_title)))
            } else {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_app, Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        try { rendu?.close(); descripteur?.close() } catch (_: Exception) {}
        super.onDestroy()
    }

    companion object {
        const val EXTRA_FICHIER = "fichier"
        const val EXTRA_NOM = "nom"
    }
}
