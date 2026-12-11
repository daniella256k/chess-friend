package dev.chessfriend.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chessfriend.app.AppController
import dev.chessfriend.config.AppSettings
import dev.chessfriend.llm.ProviderKind

/** Models fetched per provider + base URL, kept while the app runs so reopening Settings doesn't refetch. */
private val modelCache = mutableMapOf<String, List<String>>()

/**
 * Model id field with an inline, scrollable list of the provider's models.
 * The list is not a popup, so the text field keeps focus while typing and
 * backspacing; the typed text filters the list (space-separated terms, all must match).
 */
@Composable
internal fun ModelPicker(
    controller: AppController,
    settings: AppSettings,
    kind: ProviderKind,
    baseUrl: String,
    model: String,
    onModel: (String) -> Unit,
) {
    val cacheKey = "${kind.name}|$baseUrl"
    var models by remember(cacheKey) { mutableStateOf(modelCache[cacheKey].orEmpty()) }
    var error by remember(cacheKey) { mutableStateOf<String?>(null) }
    var loading by remember(cacheKey) { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    // null = show the whole list (opened with the button); otherwise the text being typed.
    var query by remember { mutableStateOf<String?>(null) }
    var highlight by remember { mutableIntStateOf(-1) }

    fun load() {
        if (loading) return
        loading = true
        error = null
        controller.listModels({ result ->
            loading = false
            result
                .onSuccess { list -> models = list.distinct().sortedBy { it.lowercase() }; modelCache[cacheKey] = models }
                .onFailure { error = it.message ?: "Could not list models." }
        }, settings)
    }

    fun show(withQuery: String?) {
        query = withQuery
        open = true
        if (models.isEmpty() && error == null) load()
    }

    val terms = query.orEmpty().trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val matches = remember(models, terms) {
        if (terms.isEmpty()) models else models.filter { m -> val l = m.lowercase(); terms.all { it in l } }
    }
    val listState = rememberLazyListState()

    // Start the list at the current model when showing everything; at the top when filtering.
    LaunchedEffect(open, matches) {
        if (!open) return@LaunchedEffect
        val current = if (query == null) matches.indexOf(model) else -1
        highlight = if (current >= 0) current else if (matches.isNotEmpty() && query != null) 0 else -1
        listState.scrollToItem((highlight - 3).coerceAtLeast(0))
    }
    LaunchedEffect(highlight) {
        if (!open || highlight < 0) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val first = visible.firstOrNull()?.index ?: 0
        val last = visible.lastOrNull()?.index ?: 0
        if (highlight < first || highlight >= last) listState.scrollToItem((highlight - 3).coerceAtLeast(0))
    }

    fun pick(m: String) {
        onModel(m)
        open = false
        query = null
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = model,
                onValueChange = { onModel(it); show(it) },
                label = { Text("Model") },
                singleLine = true,
                trailingIcon = {
                    TextButton(onClick = { if (open) open = false else show(null) }) {
                        Text(if (open) "▴" else "▾", fontSize = 16.sp)
                    }
                },
                modifier = Modifier.weight(1f).onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionDown -> {
                            if (!open) show(null) else if (matches.isNotEmpty()) highlight = (highlight + 1).coerceAtMost(matches.lastIndex)
                            true
                        }
                        Key.DirectionUp -> {
                            if (open && matches.isNotEmpty()) { highlight = (highlight - 1).coerceAtLeast(0); true } else false
                        }
                        Key.Enter, Key.NumPadEnter -> {
                            if (open && highlight in matches.indices) { pick(matches[highlight]); true } else false
                        }
                        Key.Escape -> if (open) { open = false; true } else false
                        else -> false
                    }
                },
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(shape = ButtonShape, onClick = { if (open) open = false else show(null) }) {
                // Both labels are laid out, one invisible, so the button keeps the wider one's width.
                Box(contentAlignment = Alignment.Center) {
                    Text("Browse Models", Modifier.alpha(if (open) 0f else 1f))
                    Text("Hide List", Modifier.alpha(if (open) 1f else 0f))
                }
            }
        }

        if (open) {
            val shape = RoundedCornerShape(8.dp)
            Column(
                Modifier.fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                    .background(MaterialTheme.colorScheme.surface, shape)
                    .padding(vertical = 4.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            loading -> "Loading models…"
                            error != null -> error!!
                            terms.isEmpty() -> "${models.size} models"
                            else -> "${matches.size} of ${models.size} models match"
                        },
                        fontSize = 12.sp,
                        color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = !loading, onClick = { load() }) { Text("Refresh", fontSize = 12.sp) }
                }
                if (matches.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().height(300.dp)) {
                        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().padding(end = 10.dp)) {
                            itemsIndexed(matches, key = { _, m -> m }) { i, m ->
                                val selected = m == model
                                Text(
                                    m,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth()
                                        .background(if (i == highlight) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                                        .clickable { pick(m) }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                        VerticalScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd).padding(end = 2.dp))
                    }
                } else if (!loading && error == null && models.isNotEmpty()) {
                    Text("No model matches \"${query.orEmpty().trim()}\". The typed id is still used as is.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }

        Hint(
            if (open) "Type to filter, ↑/↓ to move, Enter to choose, Esc to close."
            else "Type a model id or browse the provider's list.",
        )
    }
}
