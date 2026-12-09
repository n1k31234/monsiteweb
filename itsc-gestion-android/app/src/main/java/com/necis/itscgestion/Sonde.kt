package com.necis.itscgestion

import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Tests de joignabilité des serveurs (à lancer hors du fil principal). */
object Sonde {

    private fun ouvrir(adresse: String, delaiConnexion: Int, delaiLecture: Int, accepterTout: Boolean): HttpURLConnection {
        val cx = URL(adresse).openConnection() as HttpURLConnection
        if (accepterTout && cx is HttpsURLConnection) {
            // Serveur local à certificat auto-signé : accepté seulement pour le serveur local du magasin.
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
        cx.connectTimeout = delaiConnexion
        cx.readTimeout = delaiLecture
        cx.requestMethod = "GET"
        cx.setRequestProperty("Accept", "application/json")
        return cx
    }

    /**
     * Serveur ITSC Gestion (réseau local) : retourne sa version, "" si le serveur répond mais n'est
     * pas ITSC Gestion, null s'il est injoignable.
     */
    fun serveur(base: String, delaiConnexion: Int = 5000, delaiLecture: Int = 7000): String? {
        return try {
            val cx = ouvrir("$base/api/systeme/etat", delaiConnexion, delaiLecture, true)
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

    /** Relais d'accès distant : true s'il répond (/api/sante), false sinon. */
    fun relais(url: String, delaiConnexion: Int = 6000, delaiLecture: Int = 8000): Boolean {
        return try {
            val cx = ouvrir("$url/api/sante", delaiConnexion, delaiLecture, false)
            val ok = cx.responseCode == 200
            cx.disconnect()
            ok
        } catch (e: Exception) {
            false
        }
    }
}
