package com.answersolutions.runandread.ui.article

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.answersolutions.runandread.data.model.Article
import com.answersolutions.runandread.data.model.ArticleLink

/** "From Link": the user pastes a link, sees the page and adds its article as a book. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArticleImportScreen(
    onNavigateBack: () -> Unit,
    onArticleSelected: (Article) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val page = remember { ArticlePage(context, scope) }
    var link by rememberSaveable { mutableStateOf("") }

    fun open() {
        focusManager.clearFocus()
        val url = ArticleLink.first(link)
        if (url == null) {
            page.refuse("This does not look like a web link.")
        } else {
            link = url
            page.open(url)
        }
    }

    fun paste() {
        link = clipboardText(context).trim()
        open()
    }

    LaunchedEffect(page) {
        // The usual way here is with a link just copied. After a rotation the link is kept.
        val copied = link.ifEmpty { clipboardText(context) }
        if (ArticleLink.first(copied) != null) {
            link = copied
            open()
        }
    }
    DisposableEffect(page) { onDispose { page.close() } }
    BackHandler {
        val webView = page.webView
        if (webView?.canGoBack() == true) webView.goBack() else onNavigateBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("From Link") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            OutlinedTextField(
                value = link,
                onValueChange = { link = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Link to an article") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { open() }),
                trailingIcon = {
                    IconButton(onClick = { paste() }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste")
                    }
                }
            )
            HorizontalDivider()
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val webView = page.webView
                if (webView != null) {
                    key(webView) {
                        AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
                    }
                } else if (page.phase == ArticlePhase.Idle) {
                    Text(
                        "Copy a link to an article, then tap the paste button.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }
            if (page.phase != ArticlePhase.Idle) {
                HorizontalDivider()
                StatusBar(page.phase, onRetry = { open() }, onArticleSelected = onArticleSelected)
            }
        }
    }
}

@Composable
private fun StatusBar(
    phase: ArticlePhase,
    onRetry: () -> Unit,
    onArticleSelected: (Article) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 76.dp)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when (phase) {
            ArticlePhase.Idle -> Unit
            ArticlePhase.Loading -> {
                CircularProgressIndicator(Modifier.size(24.dp))
                Text("Looking for the article...")
            }

            is ArticlePhase.Ready -> {
                Column(Modifier.weight(1f)) {
                    Text(
                        phase.article.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${phase.wordCount} words, about ${phase.article.listeningMinutes()} min",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (phase.article.approximate) {
                        Text(
                            "The text may include menus or comments.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                Button(onClick = { onArticleSelected(phase.article) }) { Text("Add") }
            }

            ArticlePhase.NoText -> Text(
                "No article found on this page. If it asks you to sign in or accept cookies, do it here.",
                style = MaterialTheme.typography.bodyMedium
            )

            is ArticlePhase.Failed -> {
                Text(phase.message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onRetry) { Text("Try Again") }
            }
        }
    }
}

private fun clipboardText(context: Context): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = clipboard.primaryClip?.takeIf { it.itemCount > 0 } ?: return ""
    // A link may be copied as text or as a Uri.
    return clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
}
