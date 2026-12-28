package br.com.jotdown

import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import br.com.jotdown.ui.JotdownApp
import br.com.jotdown.ui.theme.JotdownTheme
import br.com.jotdown.ui.theme.enableLightEdgeToEdge
import br.com.jotdown.util.LocalStylusPredictor
import br.com.jotdown.util.PdfImportUtil
import br.com.jotdown.util.QuickNoteUtil
import br.com.jotdown.util.StylusMotionPredictor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    private var stylusPredictor: StylusMotionPredictor? = null
    private val pendingOpenDocId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableLightEdgeToEdge()
        super.onCreate(savedInstanceState)
        val predictor = StylusMotionPredictor(window.decorView)
        stylusPredictor = predictor
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        setContent {
            CompositionLocalProvider(LocalStylusPredictor provides predictor) {
                JotdownTheme {
                    JotdownApp(
                        initialDocumentId = pendingOpenDocId.value,
                        onInitialDocumentConsumed = { pendingOpenDocId.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return

        val app = application as JotdownApplication
        when (intent.action) {
            ACTION_CREATE_NOTE -> {
                val defaultTitle = getString(R.string.default_notebook_title)
                lifecycleScope.launch(Dispatchers.IO) {
                    val doc = QuickNoteUtil.createNotebook(
                        context = this@MainActivity,
                        repository = app.repository,
                        title = defaultTitle,
                        template = "Pautado"
                    )
                    if (doc != null) {
                        withContext(Dispatchers.Main) {
                            pendingOpenDocId.value = doc.id
                        }
                    }
                }
            }
            Intent.ACTION_VIEW -> {
                val uri = intent.data
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                    ?: return
                lifecycleScope.launch(Dispatchers.IO) {
                    val doc = PdfImportUtil.importFromUri(
                        context = this@MainActivity,
                        repository = app.repository,
                        uri = uri,
                        deduplicate = true
                    )
                    withContext(Dispatchers.Main) {
                        if (doc != null) {
                            pendingOpenDocId.value = doc.id
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                R.string.err_open_external_pdf,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        stylusPredictor?.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    companion object {
        const val ACTION_CREATE_NOTE = "android.intent.action.CREATE_NOTE"
    }
}
