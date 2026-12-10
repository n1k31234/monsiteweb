package com.necis.itscgestion

import android.content.Context

/**
 * Réglages mémorisés sur le téléphone (demandés une seule fois) :
 *  - le serveur local (adresse IP + port) : utilisé quand le téléphone est sur le réseau du magasin ;
 *  - le relais (accès distant) + le lien d'appairage du DG : utilisés hors du réseau local.
 */
object ServerStore {
    private const val PREFS = "itsc_serveur"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- Réseau local ----
    fun hote(c: Context): String = prefs(c).getString("hote", "") ?: ""
    fun port(c: Context): Int = prefs(c).getInt("port", 8450)
    fun https(c: Context): Boolean = prefs(c).getBoolean("https", false)
    fun aLocal(c: Context): Boolean = hote(c).isNotEmpty()

    /** Adresse du logiciel sur le réseau du magasin (ex. http://192.168.1.10:8450) ou null. */
    fun baseLocale(c: Context): String? = if (aLocal(c)) base(https(c), hote(c), port(c)) else null

    fun base(https: Boolean, hote: String, port: Int): String =
        (if (https) "https://" else "http://") + hote + ":" + port

    // ---- Accès distant (relais) ----
    fun relais(c: Context): String = prefs(c).getString("relais", "") ?: ""
    fun appairage(c: Context): String = prefs(c).getString("appairage", "") ?: ""
    fun aRelais(c: Context): Boolean = relais(c).isNotEmpty()

    /** Adresse d'ouverture du relais ; le lien d'appairage (clé de lecture du DG) y est joint s'il est connu. */
    fun urlRelais(c: Context): String? {
        val r = relais(c)
        if (r.isEmpty()) return null
        val a = appairage(c)
        return if (a.isNotEmpty()) "$r/#$a" else "$r/"
    }

    fun configure(c: Context): Boolean = aLocal(c) || aRelais(c)

    fun enregistrer(c: Context, local: Triple<Boolean, String, Int>?, relais: String, appairage: String) {
        val e = prefs(c).edit()
        if (local != null) e.putBoolean("https", local.first).putString("hote", local.second).putInt("port", local.third)
        else e.remove("hote")
        e.putString("relais", relais).putString("appairage", appairage)
        e.apply()
    }

    /** Le serveur a changé d'adresse IP : on retient la nouvelle sans toucher au reste. */
    fun changerHote(c: Context, hote: String) { prefs(c).edit().putString("hote", hote).apply() }

    /** Oublie les réglages : le prochain lancement redemande tout (les anciennes valeurs restent proposées). */
    fun oublier(c: Context) {
        val p = prefs(c)
        p.edit().putString("hote_precedent", hote(c)).remove("hote").apply()
    }
}
