package pl.fiszki.app.ui.words

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.toRoute
import pl.fiszki.app.R
import pl.fiszki.app.ui.common.fiszkiViewModel
import pl.fiszki.app.ui.navigation.WordsRoute

@Composable
fun WordsScreen(
    onAddWord: (deckId: Long?) -> Unit,
    onEditWord: (wordId: Long) -> Unit,
    onOpenDecks: () -> Unit,
    onOpenGenerate: (deckId: Long?) -> Unit,
    onOpenDuplicates: () -> Unit,
) {
    val vm = fiszkiViewModel { c, handle ->
        WordsViewModel(c.wordRepository, c.deckRepository, handle, handle.toRoute<WordsRoute>().deckId)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    WordsContent(
        state = state,
        query = vm.query,
        onQueryChange = vm::onQueryChange,
        onFilterChange = vm::onFilterChange,
        onAddWord = { onAddWord(state.filter.deckIdForNewWord) },
        onEditWord = onEditWord,
        onOpenDecks = onOpenDecks,
        onOpenGenerate = { onOpenGenerate(state.filter.deckIdForNewWord) },
        onOpenDuplicates = onOpenDuplicates,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordsContent(
    state: WordsUiState,
    /** The field's own text, updated synchronously: [WordsUiState.query] lags behind while the list is filtered. */
    query: String = state.query,
    onQueryChange: (String) -> Unit,
    onFilterChange: (WordsFilter) -> Unit,
    onAddWord: () -> Unit,
    onEditWord: (Long) -> Unit,
    onOpenDecks: () -> Unit,
    onOpenGenerate: () -> Unit,
    onOpenDuplicates: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.words_title)) },
                actions = {
                    IconButton(onClick = onOpenDecks) {
                        Icon(Icons.Filled.Folder, contentDescription = stringResource(R.string.words_open_decks))
                    }
                    IconButton(onClick = onOpenGenerate) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = stringResource(R.string.words_generate))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.words_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.words_open_duplicates)) },
                                leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onOpenDuplicates()
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddWord,
                modifier = Modifier.testTag("words_add"),
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.words_add)) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchField(query = query, onQueryChange = onQueryChange)
            FilterRow(state = state, onFilterChange = onFilterChange)
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                state.items.isEmpty() -> EmptyWords(state = state, onAddWord = onAddWord, onOpenGenerate = onOpenGenerate)
                else -> WordList(state = state, onEditWord = onEditWord)
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("words_search"),
        placeholder = { Text(stringResource(R.string.words_search_hint)) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.words_search_clear))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        shape = MaterialTheme.shapes.large,
    )
}

@Composable
private fun FilterRow(state: WordsUiState, onFilterChange: (WordsFilter) -> Unit) {
    val listState = rememberLazyListState()
    val selectedIndex = when (val f = state.filter) {
        WordsFilter.All -> 0
        is WordsFilter.Deck -> state.decks.indexOfFirst { it.deck.id == f.deckId }.let { if (it < 0) -1 else it + 1 }
        WordsFilter.Unassigned -> state.decks.size + 1
    }
    // Opened on a deck (from Paquets), the selected chip may be far right: bring it into view, but
    // leave the row alone when the chip is already fully visible so a tap doesn't shift it.
    LaunchedEffect(selectedIndex, state.decks.size) {
        if (selectedIndex < 0 || state.loading) return@LaunchedEffect
        val info = listState.layoutInfo
        val chip = info.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
        val fullyVisible = chip != null && chip.offset >= info.viewportStartOffset &&
            chip.offset + chip.size <= info.viewportEndOffset
        if (!fullyVisible) listState.animateScrollToItem(selectedIndex)
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().testTag("words_filters"),
    ) {
        item {
            FilterChip(
                selected = state.filter == WordsFilter.All,
                onClick = { onFilterChange(WordsFilter.All) },
                label = { Text(stringResource(R.string.common_all_decks)) },
            )
        }
        items(state.decks, key = { it.deck.id }) { deck ->
            val filter = WordsFilter.Deck(deck.deck.id)
            FilterChip(
                selected = state.filter == filter,
                onClick = { onFilterChange(filter) },
                label = { Text(stringResource(R.string.words_filter_with_count, deck.deck.name, deck.wordCount)) },
            )
        }
        if (state.unassignedCount > 0 || state.filter == WordsFilter.Unassigned) {
            item {
                FilterChip(
                    selected = state.filter == WordsFilter.Unassigned,
                    onClick = { onFilterChange(WordsFilter.Unassigned) },
                    label = {
                        Text(stringResource(R.string.words_filter_with_count, stringResource(R.string.common_no_deck), state.unassignedCount))
                    },
                )
            }
        }
    }
}

@Composable
private fun WordList(state: WordsUiState, onEditWord: (Long) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("words_list"),
        contentPadding = PaddingValues(bottom = 96.dp),
    ) {
        item {
            Text(
                text = if (state.isSearching) {
                    pluralStringResource(R.plurals.words_search_results, state.items.size, state.items.size, state.totalInFilter)
                } else {
                    pluralStringResource(R.plurals.words_count, state.items.size, state.items.size)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        items(state.items, key = { it.word.id }) { item ->
            WordRow(item = item, onClick = { onEditWord(item.word.id) })
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }
    }
}

@Composable
private fun WordRow(item: WordListItem, onClick: () -> Unit) {
    val word = item.word
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = word.plDisplay,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            word.gender?.let { GenderChip(it) }
            KindChip(word.kind)
        }
        Text(
            text = word.fr,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.deckNames.isNotEmpty()) {
            Text(
                text = item.deckNames.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyWords(state: WordsUiState, onAddWord: () -> Unit, onOpenGenerate: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val (title, body) = when {
            state.isSearching -> stringResource(R.string.words_empty_search_title, state.query.trim()) to
                stringResource(R.string.words_empty_search_body)
            state.filter is WordsFilter.Deck -> stringResource(R.string.words_empty_deck_title) to
                stringResource(R.string.words_empty_deck_body)
            state.filter == WordsFilter.Unassigned -> stringResource(R.string.words_empty_unassigned_title) to
                stringResource(R.string.words_empty_unassigned_body)
            else -> stringResource(R.string.words_empty_title) to stringResource(R.string.words_empty_body)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (!state.isSearching && state.filter != WordsFilter.Unassigned) {
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onOpenGenerate) { Text(stringResource(R.string.words_generate)) }
                OutlinedButton(onClick = onAddWord) { Text(stringResource(R.string.words_add)) }
            }
        }
    }
}
