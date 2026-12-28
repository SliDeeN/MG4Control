package com.mg4.control.bluetooth

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Téléphones déjà connectés au démarrage du service (2026-12-18, journal SWI133 du jour).
 *
 * La liste n'était tenue que par les événements reçus depuis le démarrage : après une mise à jour
 * ou un redémarrage du service, un téléphone déjà connecté n'y était pas, et « Téléphone
 * connecté », le profil Bluetooth au READY et le journal Android Auto le croyaient absent.
 */
class BtSeedTest {

    @After fun vider() {
        BluetoothProfileManager.getConnectedMacs().forEach { BluetoothProfileManager.onDeviceDisconnected(it) }
    }

    @Test
    fun `les appareils appaires deja connectes entrent dans la liste`() {
        val ajoutes = BluetoothProfileManager.retenirConnectes(listOf(
            "94:45:60:7D:9C:6A" to true, "5C:33:7B:ED:E8:12" to false, "11:22:33:44:55:66" to null))
        assertEquals(setOf("94:45:60:7D:9C:6A"), ajoutes)
        assertEquals(setOf("94:45:60:7D:9C:6A"), BluetoothProfileManager.getConnectedMacs())
    }

    @Test
    fun `rien n'est retire de ce que les evenements ont deja appris`() {
        BluetoothProfileManager.onDeviceConnected("5C:33:7B:ED:E8:12")
        BluetoothProfileManager.retenirConnectes(listOf("5C:33:7B:ED:E8:12" to false, "94:45:60:7D:9C:6A" to true))
        assertEquals(setOf("5C:33:7B:ED:E8:12", "94:45:60:7D:9C:6A"), BluetoothProfileManager.getConnectedMacs())
    }

    @Test
    fun `aucun appareil lisible, liste inchangee`() {
        assertEquals(emptySet<String>(), BluetoothProfileManager.retenirConnectes(emptyList()))
        assertEquals(emptySet<String>(), BluetoothProfileManager.getConnectedMacs())
    }
}
