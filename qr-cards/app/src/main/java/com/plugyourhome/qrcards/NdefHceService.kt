package com.plugyourhome.qrcards

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

/**
 * Emulates an NFC Forum Type 4 Tag carrying one NDEF URI record, so another NFC
 * phone (or a reader) that taps this one reads the active card's URL and opens it.
 *
 * Reader sequence we answer:
 *   1. SELECT application  (AID D2760000850101)
 *   2. SELECT CC file      (E103)  -> READ BINARY
 *   3. SELECT NDEF file    (E104)  -> READ BINARY (NLEN, then message)
 *
 * Parsing is lenient: some readers append an Le byte to SELECT, or send Le=00
 * meaning "up to 256" on READ BINARY. Those variants must not break the flow.
 */
class NdefHceService : HostApduService() {

    private var selectedNdef = false

    override fun processCommandApdu(apdu: ByteArray?, extras: Bundle?): ByteArray {
        if (apdu == null || apdu.size < 2) return SW_ERROR
        val cla = apdu[0].toInt() and 0xFF
        val ins = apdu[1].toInt() and 0xFF

        // SELECT
        if (cla == 0x00 && ins == 0xA4) {
            val p1 = apdu[2].toInt() and 0xFF
            // SELECT by name (our application AID)
            if (p1 == 0x04) {
                selectedNdef = false
                // Diagnostic: record that a reader reached OUR service, and with which URL.
                val store = CardStore(applicationContext)
                store.lastEmitTime = System.currentTimeMillis()
                store.lastEmitUrl = store.activeUrl.ifBlank { "(vide)" }
                return SW_OK
            }
            // SELECT by file id: data holds the 2-byte file id at [5],[6]
            if (p1 == 0x00 && apdu.size >= 7) {
                val fid = (apdu[5].toInt() and 0xFF shl 8) or (apdu[6].toInt() and 0xFF)
                return when (fid) {
                    0xE103 -> { selectedNdef = false; SW_OK }
                    0xE104 -> { selectedNdef = true; SW_OK }
                    else -> SW_FILE_NOT_FOUND
                }
            }
            return SW_OK
        }

        // READ BINARY
        if (cla == 0x00 && ins == 0xB0) {
            val offset = (apdu[2].toInt() and 0xFF shl 8) or (apdu[3].toInt() and 0xFF)
            val le = if (apdu.size >= 5) {
                val raw = apdu[4].toInt() and 0xFF
                if (raw == 0) 256 else raw
            } else 256
            val file = if (selectedNdef) ndefFile() else CC_FILE
            if (offset >= file.size) return SW_END_OF_FILE
            val end = minOf(offset + le, file.size)
            return file.copyOfRange(offset, end) + SW_OK
        }

        return SW_INS_NOT_SUPPORTED
    }

    override fun onDeactivated(reason: Int) { selectedNdef = false }

    /** NDEF file = 2-byte length (NLEN) followed by the NDEF message. */
    private fun ndefFile(): ByteArray {
        val url = CardStore(applicationContext).activeUrl.ifBlank { "https://plug-your-home.com" }
        val msg = ndefUriMessage(url)
        return byteArrayOf((msg.size shr 8).toByte(), (msg.size and 0xFF).toByte()) + msg
    }

    private fun ndefUriMessage(url: String): ByteArray {
        val (prefix, rest) = shorten(url)
        val payload = byteArrayOf(prefix) + rest.toByteArray(Charsets.UTF_8)
        // MB=1 ME=1 SR=1 TNF=001 (well known); type length 1; payload length (SR); type 'U'
        return byteArrayOf(0xD1.toByte(), 0x01, payload.size.toByte(), 0x55) + payload
    }

    private fun shorten(url: String): Pair<Byte, String> = when {
        url.startsWith("https://www.") -> 0x02.toByte() to url.removePrefix("https://www.")
        url.startsWith("http://www.") -> 0x01.toByte() to url.removePrefix("http://www.")
        url.startsWith("https://") -> 0x04.toByte() to url.removePrefix("https://")
        url.startsWith("http://") -> 0x03.toByte() to url.removePrefix("http://")
        else -> 0x00.toByte() to url
    }

    companion object {
        private val SW_OK = byteArrayOf(0x90.toByte(), 0x00)
        private val SW_FILE_NOT_FOUND = byteArrayOf(0x6A, 0x82.toByte())
        private val SW_END_OF_FILE = byteArrayOf(0x6A, 0x82.toByte())
        private val SW_INS_NOT_SUPPORTED = byteArrayOf(0x6D, 0x00)
        private val SW_ERROR = byteArrayOf(0x6F, 0x00)

        // Capability Container: NDEF file E104, max size 0x0400, read free, no write.
        private val CC_FILE = byteArrayOf(
            0x00, 0x0F, 0x20, 0x00, 0x3B, 0x00, 0x34,
            0x04, 0x06, 0xE1.toByte(), 0x04, 0x04, 0x00, 0x00, 0xFF.toByte()
        )
    }
}
