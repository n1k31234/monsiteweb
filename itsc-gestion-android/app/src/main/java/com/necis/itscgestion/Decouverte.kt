package com.necis.itscgestion

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Retrouve le serveur ITSC Gestion sur le réseau local quand son adresse IP a changé
 * (le routeur lui a donné une autre adresse, le PC a redémarré…) : le téléphone teste les 254 adresses
 * de son propre réseau sur le port du logiciel et garde la première qui répond comme ITSC Gestion.
 */
object Decouverte {

    /** Adresse IPv4 du téléphone sur un réseau privé (Wi-Fi), sinon null (données mobiles seules). */
    fun monAdresse(): String? {
        return try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni") }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }?.hostAddress
        } catch (e: Exception) { null }
    }

    /** Cherche le serveur sur le réseau du téléphone ; retourne son adresse IP (ex. 192.168.1.23) ou null. À lancer hors du fil principal. */
    fun chercher(port: Int, https: Boolean, ancienne: String = ""): String? {
        val moi = monAdresse() ?: return null
        val prefixe = moi.substringBeforeLast('.') + "."
        val ordre = (1..254).map { prefixe + it }.filter { it != moi }
            .sortedBy { if (ancienne.isNotEmpty() && it == ancienne) 0 else 1 }
        val pool = Executors.newFixedThreadPool(48)
        try {
            val taches = ordre.map { h ->
                Callable { if (Sonde.serveur(ServerStore.base(https, h, port), 700, 1500)?.isNotEmpty() == true) h else null }
            }
            val fin = System.currentTimeMillis() + 20000
            val termine = java.util.concurrent.ExecutorCompletionService<String?>(pool)
            taches.forEach { termine.submit(it) }
            repeat(taches.size) {
                val reste = fin - System.currentTimeMillis()
                if (reste <= 0) return null
                val r = termine.poll(reste, TimeUnit.MILLISECONDS) ?: return null
                val h = r.get()
                if (h != null) return h
            }
            return null
        } finally {
            pool.shutdownNow()
        }
    }
}
