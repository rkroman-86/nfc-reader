package com.plugyourhome.qrcards

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

/**
 * Emulates an NFC Forum Type 4 Tag that carries a single NDEF URI record.
 * When another NFC phone taps this one, it reads the active card's URL and opens it —
 * exactly like tapping a printed NFC sticker.
 *
 * The reader drives this sequence (we answer each step):
 *   1. SELECT application  (AID D2760000850101)
 *   2. SELECT CC file      (E103)  -> READ BINARY
 *   3. SELECT NDEF file    (E104)  -> READ BINARY (NLEN, then message)
 */
class NdefHceService : HostApduService() {

    private var selectedNdef = false

    override fun processCommandApdu(apdu: ByteArray?, extras: Bundle?): ByteArray {
        if (apdu == null) return SW_ERROR

        // SELECT by name — the Type 4 NDEF application
        if (apdu.size >= 5 && apdu[0] == 0x00.toByte() && apdu[1] == 0xA4.toByte() &&
            apdu[2] == 0x04.toByte()
        ) {
            selectedNdef = false
            return SW_OK
        }

        // SELECT by file id (00 A4 00 0C 02 <fid hi> <fid lo>)
        if (apdu.size == 7 && apdu[0] == 0x00.toByte() && apdu[1] == 0xA4.toByte() &&
            apdu[2] == 0x00.toByte()
        ) {
            val fid = (apdu[5].toInt() and 0xFF shl 8) or (apdu[6].toInt() and 0xFF)
            return when (fid) {
                0xE103 -> { selectedNdef = false; SW_OK }
                0xE104 -> { selectedNdef = true; SW_OK }
                else -> SW_FILE_NOT_FOUND
            }
        }

        // READ BINARY (00 B0 <offset hi> <offset lo> <le>)
        if (apdu.size >= 5 && apdu[0] == 0x00.toByte() && apdu[1] == 0xB0.toByte()) {
            val offset = (apdu[2].toInt() and 0xFF shl 8) or (apdu[3].toInt() and 0xFF)
            val le = apdu[4].toInt() and 0xFF
            val file = if (selectedNdef) ndefFile() else CC_FILE
            if (offset > file.size) return SW_END_OF_FILE
            val end = minOf(offset + le, file.size)
            return file.copyOfRange(offset, end) + SW_OK
        }

        return SW_INS_NOT_SUPPORTED
    }

    override fun onDeactivated(reason: Int) {
        selectedNdef = false
    }

    /** NDEF file = 2-byte length (NLEN) followed by the NDEF message. */
    private fun ndefFile(): ByteArray {
        val url = CardStore(applicationContext).activeUrl.ifBlank { "https://plug-your-home.com" }
        val msg = ndefUriMessage(url)
        return byteArrayOf((msg.size shr 8).toByte(), (msg.size and 0xFF).toByte()) + msg
    }

    /** A single well-known URI record. */
    private fun ndefUriMessage(url: String): ByteArray {
        val (prefix, rest) = shorten(url)
        val payload = byteArrayOf(prefix) + rest.toByteArray(Charsets.UTF_8)
        // MB=1 ME=1 SR=1 TNF=001 (well known); type length 1; payload length (SR, 1 byte); type 'U'
        return byteArrayOf(
            0xD1.toByte(), 0x01, payload.size.toByte(), 0x55
        ) + payload
    }

    /** NFC Forum URI abbreviation codes keep the record small. */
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
            0x00, 0x0F,              // CCLEN = 15
            0x20,                    // mapping version 2.0
            0x00, 0x3B,             // MLe (max bytes read)
            0x00, 0x34,             // MLc (max bytes write)
            0x04, 0x06,             // NDEF-file control TLV: T=04, L=06
            0xE1.toByte(), 0x04,    // file id E104
            0x04, 0x00,             // max NDEF size = 1024
            0x00,                    // read access: free
            0xFF.toByte()            // write access: none
        )
    }
}
