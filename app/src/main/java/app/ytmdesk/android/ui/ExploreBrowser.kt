package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ytmdesk.android.DeskViewModel
import app.ytmdesk.android.catalog.CatalogPage
import app.ytmdesk.android.catalog.CatalogShelf
import app.ytmdesk.android.catalog.ExploreSection
import app.ytmdesk.android.catalog.MusicCollection
import app.ytmdesk.android.catalog.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ExploreBrowser(
    vm: DeskViewModel,
    section: ExploreSection,
    select: (ExploreSection) -> Unit,
    play: (Track, List<Track>) -> Unit,
    open: (MusicCollection) -> Unit,
    modifier: Modifier,
    compact: Boolean = false,
) {
    var page by remember(section) { mutableStateOf<CatalogPage?>(null) }
    var busy by remember(section) { mutableStateOf(true) }
    var failed by remember(section) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun load(token: String? = null) {
        busy = true
        failed = false
        try {
            val result = vm.explore(section, token)
            val incoming = result.shelves.ifEmpty {
                listOf(CatalogShelf(section.title, result.tracks, result.collections))
                    .filter { it.tracks.isNotEmpty() || it.collections.isNotEmpty() }
            }
            val previous = page?.shelves.orEmpty().takeIf { token != null }.orEmpty()
            page = result.copy(shelves = (previous + incoming).distinct(),
                continuation = result.continuation.takeUnless { it == token })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            busy = false
        }
    }

    LaunchedEffect(section) { load() }
    Column(modifier) {
        CatalogFilters(ExploreSection.entries, section, ExploreSection::title, compact = compact, select = select)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 6.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
        ) {
            itemsIndexed(page?.shelves.orEmpty()) { _, shelf ->
                HomeRecommendationShelf(shelf, play, open, cardWidthDp = if (compact) 108 else 144, compact = compact)
            }
            if (failed) item {
                Text(LocalDeskStrings.current("暂时无法加载，请检查网络后重试。"), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { scope.launch { load(page?.continuation) } }) { Text(LocalDeskStrings.current("重试")) }
            } else if (page?.shelves?.isEmpty() == true) item {
                Text(LocalDeskStrings.current("当前地区暂时没有返回此分类的内容。"))
            }
            if (!failed) page?.continuation?.let { token -> item {
                TextButton(enabled = !busy, onClick = { scope.launch { load(token) } }) { Text(LocalDeskStrings.current("加载更多")) }
            } }
        }
    }
}

@Composable
internal fun <T> CatalogFilters(
    options: List<T>,
    selected: T,
    title: (T) -> String,
    compact: Boolean = false,
    select: (T) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 2.dp else 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { option ->
            FilterChip(
                option == selected,
                onClick = { select(option) },
                shape = RoundedCornerShape(50),
                modifier = if (compact) Modifier.height(30.dp) else Modifier,
                label = { Text(title(option), maxLines = 1, fontSize = if (compact) 12.sp else 13.sp) },
            )
        }
    }
}
