package org.soscore.app

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/**
 * A file another app asked soscore to open: [uri], from Files, an email or Drive, say; whether soscore may save back
 * to it ([canSave]); and whether it can be found again after soscore closes ([lasting]), when the app that sent it
 * gave lasting permission. [id] tells two requests for the same file apart, so each opens it.
 */
class Received(val uri: Uri, val canSave: Boolean, val lasting: Boolean, val id: Long = System.nanoTime()) {
    companion object {
        /**
         * The file [intent] asks soscore to open: the data of `ACTION_VIEW`, or the stream of `ACTION_SEND`; or null
         * for any other intent, such as the launcher's.
         */
        fun uriOf(intent: Intent?): Uri? = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
    }
}
