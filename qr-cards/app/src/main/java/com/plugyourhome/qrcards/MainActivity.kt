package com.plugyourhome.qrcards

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

class CardsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = CardStore(app)

    val cards = mutableStateListOf<LinkCard>().apply { addAll(store.load()) }
    val loading = mutableStateListOf<Long>()
    val lastEmitText = androidx.compose.runtime.mutableStateOf("")

    init { cards.firstOrNull()?.let { store.activeUrl = it.url } }

    /** Diagnostic: show when the HCE service was last queried by a reader. */
    fun refreshLastEmit() {
        val t = store.lastEmitTime
        lastEmitText.value = if (t > 0) {
            val time = android.text.format.DateFormat.getTimeFormat(getApplication())
                .format(java.util.Date(t))
            "✅ QR Cards interrogé en NFC à $time → ${store.lastEmitUrl}"
        } else {
            "ℹ️ Aucune interrogation NFC de QR Cards détectée"
        }
    }

    private fun persist() = store.save(cards.toList())
    private fun idx(id: Long) = cards.indexOfFirst { it.id == id }

    /** The card shown on screen — its URL is what NFC emits. */
    fun setActive(url: String) { store.activeUrl = url }

    fun addCard(url: String, labelOverride: String = "") {
        val clean = url.trim()
        if (clean.isBlank()) return
        val id = System.currentTimeMillis()
        val card = LinkCard(id = id, url = normalize(clean), title = labelOverride)
        cards.add(card)
        persist()
        if (cards.size == 1) setActive(card.url)
        fetchMeta(id)
    }

    fun refresh(id: Long) = fetchMeta(id)

    fun delete(id: Long) {
        val wasActive = cards.firstOrNull { it.id == id }?.url
        cards.removeAll { it.id == id }
        persist()
        if (store.activeUrl == wasActive) setActive(cards.firstOrNull()?.url ?: "")
    }

    fun setLabel(id: Long, label: String) {
        val i = idx(id); if (i >= 0) { cards[i] = cards[i].copy(title = label); persist() }
    }

    /** Persist QR position (fractions) and size (fraction of card width). */
    fun setQrLayout(id: Long, x: Float, y: Float, scale: Float) {
        val i = idx(id)
        if (i >= 0) {
            cards[i] = cards[i].copy(
                qrX = x.coerceIn(0f, 1f),
                qrY = y.coerceIn(0f, 1f),
                qrScale = scale.coerceIn(0.25f, 0.8f),
            )
            persist()
        }
    }

    /** Use an image picked by the user from the phone. */
    fun setUserImage(id: Long, uri: Uri) {
        viewModelScope.launch {
            val path = OgFetcher.copyUserImage(getApplication(), id, uri) ?: return@launch
            val i = idx(id)
            if (i >= 0) { cards[i] = cards[i].copy(imagePath = path, userImage = true); persist() }
        }
    }

    private fun fetchMeta(id: Long) {
        val card = cards.firstOrNull { it.id == id } ?: return
        if (loading.contains(id)) return
        loading.add(id)
        viewModelScope.launch {
            val og = OgFetcher.fetch(card.url)
            // keep a user-chosen image; otherwise take the downloaded preview
            val path = if (card.userImage) card.imagePath
            else og.imageUrl?.let { OgFetcher.downloadImage(getApplication(), id, it) }
            val i = idx(id)
            if (i >= 0) {
                val cur = cards[i]
                cards[i] = cur.copy(
                    title = if (cur.title.isBlank()) og.title else cur.title,
                    imagePath = path ?: cur.imagePath,
                )
                persist()
            }
            loading.remove(id)
        }
    }

    private fun normalize(u: String): String =
        if (u.startsWith("http://") || u.startsWith("https://")) u else "https://$u"
}

class MainActivity : ComponentActivity() {
    private val vm: CardsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { QrCardsTheme { MainScreen(vm) } }
    }

    // While QR Cards is on screen, make it the preferred card so another phone/reader
    // always reads OUR NDEF URL (not PayPal or any other HCE app on the phone).
    override fun onResume() {
        super.onResume()
        vm.refreshLastEmit()
        val adapter = NfcAdapter.getDefaultAdapter(this) ?: return
        runCatching {
            CardEmulation.getInstance(adapter)
                .setPreferredService(this, ComponentName(this, NdefHceService::class.java))
        }
    }

    override fun onPause() {
        super.onPause()
        val adapter = NfcAdapter.getDefaultAdapter(this) ?: return
        runCatching { CardEmulation.getInstance(adapter).unsetPreferredService(this) }
    }
}
