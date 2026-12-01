package app.ytmdesk.android.ui

import app.ytmdesk.android.ui.DeskText as Text
import androidx.compose.material3.Text as RawText

import android.content.Intent
import android.content.ActivityNotFoundException
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import app.ytmdesk.android.catalog.MusicCollection
import app.ytmdesk.android.catalog.CatalogShelf
import app.ytmdesk.android.catalog.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun HomeSearchBar(query: String, edit: (String) -> Unit, clear: () -> Unit,
    suggest: suspend (String) -> List<String>, submit: (String) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    var focused by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    var voiceUnavailable by remember { mutableStateOf(false) }
    var hummingUnavailable by remember { mutableStateOf(false) }
    val prefix = query.trim()
    LaunchedEffect(prefix, focused) {
        suggestions = emptyList()
        if (focused && prefix.isNotEmpty()) {
            delay(300)
            suggestions = try { suggest(prefix) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { emptyList() }
        }
    }
    fun runSearch(value: String = query) {
        if (value.isBlank()) return
        keyboard?.hide()
        focus.clearFocus()
        submit(value.trim())
    }
    val voiceSearch = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            ?.take(160)?.let(::runSearch)
    }
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = query,
            onValueChange = edit,
            modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
            placeholder = { Text(LocalDeskStrings.current("搜索歌曲、歌手或歌单")) },
            singleLine = true,
            shape = shape,
            leadingIcon = { PlayerIcon(Glyph.Search, null, colors.onSurfaceVariant, 19) },
            trailingIcon = {
                if (query.isNotEmpty()) PlayerButton(Glyph.Close, "清除搜索", colors.onSurfaceVariant, onClick = clear)
                else PlayerButton(Glyph.Mic, "语音搜索", colors.onSurfaceVariant) {
                    voiceUnavailable = runCatching {
                        voiceSearch.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                    }.isFailure
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { runSearch() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = colors.surface,
                unfocusedContainerColor = colors.surface,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
        )
        if (query.isNotBlank()) TextButton(onClick = { runSearch() }) { Text(LocalDeskStrings.current("搜索")) }
      }
      if (voiceUnavailable) Text(LocalDeskStrings.current("设备没有可用的语音输入服务。"), color = colors.onSurfaceVariant,
          modifier = Modifier.padding(top = 6.dp))
      if (query.isBlank()) {
          TextButton(onClick = {
              hummingUnavailable = try {
                  context.startActivity(Intent("com.google.android.googlequicksearchbox.MUSIC_SEARCH")
                      .setPackage("com.google.android.googlequicksearchbox"))
                  false
              } catch (_: ActivityNotFoundException) { true }
              catch (_: SecurityException) { true }
          }) { Text(LocalDeskStrings.current("哼唱识曲 · Google")) }
          if (hummingUnavailable) Text(LocalDeskStrings.current("此设备的 Google App 未提供哼唱识曲。"), color = colors.onSurfaceVariant)
      }
      if (focused && suggestions.isNotEmpty()) {
          Column(Modifier.fillMaxWidth().padding(top = 4.dp).clip(shape).background(colors.surface)) {
              suggestions.take(5).forEach { suggestion ->
                  Row(Modifier.fillMaxWidth().clickable { runSearch(suggestion) }.padding(horizontal = 14.dp, vertical = 9.dp),
                      verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                      PlayerIcon(Glyph.Search, null, colors.onSurfaceVariant, 16)
                      RawText(suggestion, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  }
              }
          }
      }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeRecommendationShelf(shelf: CatalogShelf, play: (Track, List<Track>) -> Unit, open: (MusicCollection) -> Unit, cardWidthDp: Int = 144) {
    val ctxMenu = LocalContextMenu.current
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    Column {
        BrowseSectionTitle(shelf.title)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(shelf.tracks, key = { "track:${it.id}" }) { track ->
                Column(
                    modifier = Modifier.width(cardWidthDp.dp).clip(RoundedCornerShape(14.dp)).combinedClickable(
                        onClick = { play(track, shelf.tracks) },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            ctxMenu.openTrack(track, null)
                        },
                    ).padding(2.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceVariant)
                        .border(1.dp, colors.outlineVariant.copy(alpha = 0.18f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center) {
                        PlayerIcon(Glyph.Play, null, colors.onSurfaceVariant, 28)
                        if (track.artwork.isNotBlank())
                            AsyncImage(track.artwork, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    }
                    RawText(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    RawText(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            items(shelf.collections, key = { "collection:${it.key}" }) { item ->
                CollectionTile(item, Modifier.width(cardWidthDp.dp)) { open(item) }
            }
        }
    }
}

@Composable
internal fun BrowseSectionTitle(title: String) {
    Text(title, Modifier.padding(top = 8.dp, bottom = 8.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun CollectionShelf(rows: List<MusicCollection>, title: String, open: (MusicCollection) -> Unit, cardWidthDp: Int = 144) {
    Column {
        BrowseSectionTitle(title)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(rows, key = { it.key }) { item ->
                CollectionTile(item, Modifier.width(cardWidthDp.dp)) { open(item) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CollectionTile(item: MusicCollection, modifier: Modifier = Modifier, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ctxMenu = LocalContextMenu.current
    val haptics = LocalHapticFeedback.current
    val isArtist = item.id.startsWith("UC") || item.category.contains("艺人", ignoreCase = true) || item.category.contains("Artist", ignoreCase = true)
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).combinedClickable(
            onClick = open,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                ctxMenu.openCollection(item, open)
            },
        ).padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
        horizontalAlignment = if (isArtist) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        CollectionCover(
            item,
            Modifier.fillMaxWidth().aspectRatio(1f),
            shape = if (isArtist) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(12.dp),
        )
        RawText(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        RawText(item.subtitle.ifBlank { item.category }, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CollectionCover(item: MusicCollection, modifier: Modifier = Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp)) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.clip(shape).background(
        Brush.linearGradient(listOf(colors.primary.copy(alpha = .25f), colors.surfaceVariant))
    ).border(1.dp, colors.outlineVariant.copy(alpha = 0.18f), shape), contentAlignment = Alignment.Center) {
        PlayerIcon(if (item.isAlbum) Glyph.Cover else Glyph.Queue, null, colors.onSurfaceVariant, 28)
        if (item.artwork.isNotBlank())
            AsyncImage(model = item.artwork, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}
