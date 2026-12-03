package com.coda.player.navigation

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/**
 * Extracts audio URIs from incoming Android VIEW / SEND / SEND_MULTIPLE intents.
 */
object IntentAudioExtractor {

    fun extractAudioUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val collected = LinkedHashSet<Uri>()

        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let(collected::add)
            }
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let(collected::add)
                extractClipDataUris(intent, collected)
                intent.data?.let(collected::add)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.forEach { uri -> if (uri != null) collected.add(uri) }
                extractClipDataUris(intent, collected)
            }
        }

        return collected.toList()
    }

    private fun extractClipDataUris(intent: Intent, out: MutableSet<Uri>) {
        val clip = intent.clipData ?: return
        for (i in 0 until clip.itemCount) {
            clip.getItemAt(i)?.uri?.let(out::add)
        }
    }
}
