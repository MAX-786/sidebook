package io.github.max786.sidebook.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.max786.sidebook.R
import io.github.max786.sidebook.ui.kit.Icons
import io.github.max786.sidebook.ui.kit.SbIconButton
import io.github.max786.sidebook.ui.theme.Theme
import io.github.max786.sidebook.ui.theme.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The work of others that is part of the app, and the terms it comes with. */
@Composable
fun LicencesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val paragraphs by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            context.resources.openRawResource(R.raw.licences).bufferedReader().use { it.readText() }.split(Regex("\n\\s*\n"))
        }
    }
    Column(
        Modifier.fillMaxSize().background(Theme.colors.sheet)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SbIconButton(Icons.Back, "Back", onBack)
            Text("Licences", style = Type.title, modifier = Modifier.padding(start = 6.dp).semantics { heading() })
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 24.dp).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            items(paragraphs) { paragraph ->
                val isHeading = paragraph.startsWith("# ")
                Text(
                    paragraph.removePrefix("# "),
                    style = if (isHeading) Type.name else Type.bodySoft,
                    color = if (isHeading) Theme.colors.ink else Theme.colors.inkSoft,
                    modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(top = if (isHeading) 26.dp else 0.dp, bottom = 12.dp)
                        .then(if (isHeading) Modifier.semantics { heading() } else Modifier),
                )
            }
        }
    }
}
