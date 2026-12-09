package com.necis.itscgestion

import android.content.Context

/** Serveur ITSC Gestion mémorisé sur le téléphone (demandé une seule fois). */
object ServerStore {
    private const val PREFS = "itsc_serveur"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hote(c: Context): String = prefs(c).getString("hote", "") ?: ""
    fun port(c: Context): Int = prefs(c).getInt("port", 8450)
    fun https(c: Context): Boolean = prefs(c).getBoolean("https", false)

    /** Adresse de base (ex. http://192.168.1.10:8450) ou null si aucun serveur n'est enregistré. */
    fun base(c: Context): String? {
        val h = hote(c)
        if (h.isEmpty()) return null
        return base(https(c), h, port(c))
    }

    fun base(https: Boolean, hote: String, port: Int): String =
        (if (https) "https://" else "http://") + hote + ":" + port

    fun enregistrer(c: Context, https: Boolean, hote: String, port: Int) {
        prefs(c).edit().putString("hote", hote).putInt("port", port).putBoolean("https", https).apply()
    }

    /** Oublie le serveur (le prochain lancement redemande l'adresse). L'hôte reste proposé à la saisie. */
    fun oublier(c: Context) {
        val p = prefs(c)
        val h = p.getString("hote", "") ?: ""
        p.edit().putString("hote_precedent", h).remove("hote").apply()
    }

    fun precedent(c: Context): String = prefs(c).getString("hote_precedent", "") ?: ""
}
