package dev.hondana.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hondana.app.data.CrashReports
import dev.hondana.app.ui.theme.HondanaTheme

/** Lo que se ve si la app falla. Va en otro proceso ([PROCESS]), porque el de la app ya no sirve. */
class CrashActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val reports = CrashReports(applicationContext)
        reports.markSeen()
        val cause = reports.last().orEmpty().lines().drop(4).firstOrNull().orEmpty()
        setContent {
            HondanaTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Default.BugReport, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.hondana_se_ha_cerrado), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.puedes_compartir_el_informe), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (cause.isNotBlank()) {
                            Card(Modifier.fillMaxWidth()) {
                                Text(cause, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 6, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Button(onClick = { startActivity(reports.shareIntent()) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.compartir_informe)) }
                        OutlinedButton(onClick = ::reopen, Modifier.fillMaxWidth()) { Text(stringResource(R.string.volver_a_abrir)) }
                    }
                }
            }
        }
    }

    private fun reopen() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    companion object {
        /** Sufijo del proceso, como en el manifiesto. */
        const val PROCESS = ":crash"
    }
}
