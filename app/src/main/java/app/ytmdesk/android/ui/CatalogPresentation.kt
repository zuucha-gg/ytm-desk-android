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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import app.ytmdesk.android.catalog.MusicCollection
import app.ytmdesk.android.catalog.CatalogShelf
import app.ytmdesk.android.catalog.RichSearchSuggestion
import app.ytmdesk.android.catalog.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun HomeSearchBar(
    query: String,
    edit: (String) -> Unit,
    clear: () -> Unit,
    suggest: suspend (String) -> List<String>,
    submit: (String) -> Unit,
    autoFocusNonce: Int = 0,
    compact: Boolean = false,
    history: List<String> = emptyList(),
    onRemoveHistory: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    suggestRich: (suspend (String) -> Pair<List<String>, List<RichSearchSuggestion>>)? = null,
    onPickTrack: (Track) -> Unit = {},
    onPickCollection: (MusicCollection) -> Unit = {},
    onFocusChanged: (Boolean) -> Unit = {},
    clearFocusNonce: Int = 0,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(if (compact) 19.dp else 24.dp)
    var focused by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    var richEntities by remember { mutableStateOf(emptyList<RichSearchSuggestion>()) }
    var voiceUnavailable by remember { mutableStateOf(false) }
    var hummingUnavailable by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { onFocusChanged(false) }
    }
    LaunchedEffect(autoFocusNonce) {
        if (autoFocusNonce > 0) {
            delay(120)
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(clearFocusNonce) {
        if (clearFocusNonce > 0) {
            keyboard?.hide()
            focus.clearFocus()
            focused = false
            onFocusChanged(false)
        }
    }
    val prefix = query.trim()
    LaunchedEffect(prefix, focused) {
        suggestions = emptyList()
        richEntities = emptyList()
        if (focused && prefix.isNotEmpty()) {
            delay(280)
            try {
                if (suggestRich != null) {
                    val (phrases, entities) = suggestRich(prefix)
                    suggestions = phrases
                    richEntities = entities
                } else {
                    suggestions = suggest(prefix)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                suggestions = emptyList()
                richEntities = emptyList()
            }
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
    val launchHumming = {
        hummingUnavailable = try {
            context.startActivity(Intent("com.google.android.googlequicksearchbox.MUSIC_SEARCH")
                .setPackage("com.google.android.googlequicksearchbox"))
            false
        } catch (_: ActivityNotFoundException) { true }
        catch (_: SecurityException) { true }
    }
    val launchVoice = {
        voiceUnavailable = runCatching {
            voiceSearch.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
        }.isFailure
    }
    Column(Modifier.fillMaxWidth().padding(start = if (compact) 12.dp else 16.dp, end = if (compact) 12.dp else 16.dp, bottom = if (compact) 4.dp else 8.dp)) {
      if (compact) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Surface(
              shape = shape,
              color = colors.surface,
              modifier = Modifier.weight(1f).height(38.dp),
          ) {
              Row(
                  Modifier.fillMaxSize().padding(start = 12.dp, end = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                  PlayerIcon(Glyph.Search, null, colors.onSurfaceVariant, 16)
                  Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                      BasicTextField(
                          value = query,
                          onValueChange = edit,
                          singleLine = true,
                          textStyle = TextStyle(color = colors.onSurface, fontSize = 13.sp),
                          cursorBrush = SolidColor(colors.primary),
                          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                          keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                          modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged {
                              focused = it.isFocused
                              onFocusChanged(it.isFocused)
                          },
                      )
                      if (query.isEmpty()) {
                          Text(
                              LocalDeskStrings.current("搜索歌曲、歌手或歌单"),
                              color = colors.onSurfaceVariant,
                              fontSize = 13.sp,
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis,
                          )
                      }
                  }
                  if (query.isNotEmpty()) {
                      Box(Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = clear), contentAlignment = Alignment.Center) {
                          PlayerIcon(Glyph.Close, "清除搜索", colors.onSurfaceVariant, 15)
                      }
                  } else {
                      Box(Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = launchVoice), contentAlignment = Alignment.Center) {
                          PlayerIcon(Glyph.Mic, "语音搜索", colors.onSurfaceVariant, 16)
                      }
                      Surface(
                          onClick = launchHumming,
                          shape = RoundedCornerShape(12.dp),
                          color = colors.secondaryContainer.copy(alpha = 0.85f),
                      ) {
                          Text(
                              LocalDeskStrings.current("哼唱识曲"),
                              fontSize = 11.sp,
                              color = colors.onSecondaryContainer,
                              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                          )
                      }
                  }
              }
          }
          if (query.isNotBlank()) {
              FilledTonalButton(
                  onClick = { runSearch() },
                  modifier = Modifier.height(36.dp),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
              ) { Text(LocalDeskStrings.current("搜索"), fontSize = 12.sp) }
          }
        }
        if (voiceUnavailable) Text(LocalDeskStrings.current("设备没有可用的语音输入服务。"), color = colors.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
        if (hummingUnavailable) Text(LocalDeskStrings.current("此设备的 Google App 未提供哼唱识曲。"), color = colors.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
      } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
          TextField(
              value = query,
              onValueChange = edit,
              modifier = Modifier.weight(1f).focusRequester(focusRequester).onFocusChanged {
                  focused = it.isFocused
                  onFocusChanged(it.isFocused)
              },
              placeholder = { Text(LocalDeskStrings.current("搜索歌曲、歌手或歌单")) },
              singleLine = true,
              shape = shape,
              leadingIcon = { PlayerIcon(Glyph.Search, null, colors.onSurfaceVariant, 19) },
              trailingIcon = {
                  if (query.isNotEmpty()) PlayerButton(Glyph.Close, "清除搜索", colors.onSurfaceVariant, onClick = clear)
                  else PlayerButton(Glyph.Mic, "语音搜索", colors.onSurfaceVariant, onClick = launchVoice)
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
            TextButton(onClick = launchHumming) { Text(LocalDeskStrings.current("哼唱识曲 · Google")) }
            if (hummingUnavailable) Text(LocalDeskStrings.current("此设备的 Google App 未提供哼唱识曲。"), color = colors.onSurfaceVariant)
        }
      }
      val matchedHistory = remember(prefix, history) {
          if (prefix.isEmpty()) history.take(if (compact) 10 else 8)
          else history.filter { it.contains(prefix, ignoreCase = true) }.take(if (compact) 2 else 3)
      }
      val filteredSuggestions = remember(suggestions, matchedHistory) {
          val histSet = matchedHistory.map { it.lowercase() }.toSet()
          suggestions.filterNot { it.lowercase() in histSet }.take(if (compact) 3 else 5)
      }
      val visibleEntities = remember(richEntities, compact) {
          richEntities.take(if (compact) 2 else 3)
      }
      if (focused && (matchedHistory.isNotEmpty() || filteredSuggestions.isNotEmpty() || (prefix.isNotEmpty() && visibleEntities.isNotEmpty()))) {
          Column(Modifier.fillMaxWidth().padding(top = 4.dp).clip(shape).background(colors.surface)) {
              if (prefix.isEmpty() && matchedHistory.isNotEmpty()) {
                  Row(
                      Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = if (compact) 4.dp else 6.dp, bottom = 2.dp),
                      verticalAlignment = Alignment.CenterVertically,
                  ) {
                      Text(
                          LocalDeskStrings.current("搜索历史"),
                          fontSize = 11.sp,
                          color = colors.onSurfaceVariant,
                          modifier = Modifier.weight(1f),
                      )
                      TextButton(
                          onClick = onClearHistory,
                          modifier = Modifier.height(26.dp),
                          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                      ) { Text(LocalDeskStrings.current("清空"), fontSize = 11.sp) }
                  }
                  if (compact) {
                      LazyRow(
                          Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
                          horizontalArrangement = Arrangement.spacedBy(6.dp),
                          verticalAlignment = Alignment.CenterVertically,
                      ) {
                          items(matchedHistory, key = { "sh:$it" }) { item ->
                              Surface(
                                  shape = RoundedCornerShape(14.dp),
                                  color = colors.surfaceVariant.copy(alpha = 0.7f),
                              ) {
                                  Row(
                                      Modifier.clickable { runSearch(item) }.padding(start = 9.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                      verticalAlignment = Alignment.CenterVertically,
                                      horizontalArrangement = Arrangement.spacedBy(5.dp),
                                  ) {
                                      PlayerIcon(Glyph.History, null, colors.onSurfaceVariant, 13)
                                      RawText(item, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                                      Box(
                                          Modifier.size(20.dp).clip(RoundedCornerShape(10.dp)).clickable { onRemoveHistory(item) },
                                          contentAlignment = Alignment.Center,
                                      ) {
                                          PlayerIcon(Glyph.Close, "删除", colors.onSurfaceVariant, 12)
                                      }
                                  }
                              }
                          }
                      }
                  } else {
                      matchedHistory.forEach { item ->
                          Row(
                              Modifier.fillMaxWidth().clickable { runSearch(item) }.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                              verticalAlignment = Alignment.CenterVertically,
                              horizontalArrangement = Arrangement.spacedBy(10.dp),
                          ) {
                              PlayerIcon(Glyph.History, null, colors.onSurfaceVariant, 16)
                              RawText(item, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                              Box(
                                  Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).clickable { onRemoveHistory(item) },
                                  contentAlignment = Alignment.Center,
                              ) {
                                  PlayerIcon(Glyph.Close, "删除", colors.onSurfaceVariant, 14)
                              }
                          }
                      }
                  }
              } else {
                  visibleEntities.forEach { entity ->
                      val isArtist = entity.collection?.isArtist == true
                      Row(
                          Modifier.fillMaxWidth().clickable {
                              keyboard?.hide()
                              focus.clearFocus()
                              entity.track?.let(onPickTrack) ?: entity.collection?.let(onPickCollection)
                          }.padding(horizontal = 12.dp, vertical = if (compact) 5.dp else 7.dp),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(10.dp),
                      ) {
                          val artSize = if (compact) 32.dp else 38.dp
                          val artShape = if (isArtist) CircleShape else RoundedCornerShape(6.dp)
                          Box(
                              Modifier.size(artSize).clip(artShape).background(colors.surfaceVariant),
                              contentAlignment = Alignment.Center,
                          ) {
                              if (entity.artwork.isNotBlank()) {
                                  AsyncImage(
                                      model = entity.artwork,
                                      contentDescription = null,
                                      modifier = Modifier.fillMaxSize(),
                                      contentScale = ContentScale.Crop,
                                  )
                              } else {
                                  PlayerIcon(Glyph.Cover, null, colors.onSurfaceVariant, 16)
                              }
                          }
                          Column(Modifier.weight(1f)) {
                              RawText(
                                  entity.title,
                                  maxLines = 1,
                                  overflow = TextOverflow.Ellipsis,
                                  fontWeight = FontWeight.Medium,
                                  fontSize = if (compact) 13.sp else 14.sp,
                              )
                              if (entity.subtitle.isNotBlank()) {
                                  RawText(
                                      entity.subtitle,
                                      maxLines = 1,
                                      overflow = TextOverflow.Ellipsis,
                                      color = colors.onSurfaceVariant,
                                      fontSize = if (compact) 11.sp else 12.sp,
                                  )
                              }
                          }
                          Surface(
                              shape = RoundedCornerShape(10.dp),
                              color = colors.secondaryContainer.copy(alpha = 0.7f),
                          ) {
                              Text(
                                  LocalDeskStrings.current(entity.collection?.category ?: "歌曲"),
                                  fontSize = 10.sp,
                                  color = colors.onSecondaryContainer,
                                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                              )
                          }
                      }
                  }
                  if (visibleEntities.isNotEmpty() && (matchedHistory.isNotEmpty() || filteredSuggestions.isNotEmpty())) {
                      HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.25f))
                  }
                  matchedHistory.forEach { item ->
                      Row(
                          Modifier.fillMaxWidth().clickable { runSearch(item) }.padding(start = 14.dp, end = 6.dp, top = if (compact) 5.dp else 8.dp, bottom = if (compact) 5.dp else 8.dp),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(10.dp),
                      ) {
                          PlayerIcon(Glyph.History, null, colors.onSurfaceVariant, 16)
                          RawText(item, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = if (compact) 13.sp else 14.sp)
                          Box(
                              Modifier.size(26.dp).clip(RoundedCornerShape(13.dp)).clickable { onRemoveHistory(item) },
                              contentAlignment = Alignment.Center,
                          ) {
                              PlayerIcon(Glyph.Close, "删除", colors.onSurfaceVariant, 13)
                          }
                      }
                  }
                  filteredSuggestions.forEach { suggestion ->
                      Row(
                          Modifier.fillMaxWidth().clickable { runSearch(suggestion) }.padding(horizontal = 14.dp, vertical = if (compact) 6.dp else 9.dp),
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(12.dp),
                      ) {
                          PlayerIcon(Glyph.Search, null, colors.onSurfaceVariant, 16)
                          RawText(suggestion, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = if (compact) 13.sp else 14.sp)
                      }
                  }
              }
          }
      }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeRecommendationShelf(
    shelf: CatalogShelf,
    play: (Track, List<Track>) -> Unit,
    open: (MusicCollection) -> Unit,
    cardWidthDp: Int = 144,
    compact: Boolean = false,
) {
    val ctxMenu = LocalContextMenu.current
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    Column {
        BrowseSectionTitle(shelf.title, compact = compact)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
            items(shelf.tracks, key = { "track:${it.id}" }) { track ->
                Column(
                    modifier = Modifier.width(cardWidthDp.dp).clip(RoundedCornerShape(if (compact) 11.dp else 14.dp)).combinedClickable(
                        onClick = { play(track, shelf.tracks) },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            ctxMenu.openTrack(track, null)
                        },
                    ).padding(2.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp),
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(if (compact) 10.dp else 12.dp))
                        .background(colors.surfaceVariant)
                        .border(1.dp, colors.outlineVariant.copy(alpha = 0.18f), RoundedCornerShape(if (compact) 10.dp else 12.dp)),
                        contentAlignment = Alignment.Center) {
                        PlayerIcon(Glyph.Play, null, colors.onSurfaceVariant, if (compact) 22 else 28)
                        if (track.artwork.isNotBlank())
                            AsyncImage(track.artwork, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
                    }
                    RawText(track.title, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
                        style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold)
                    RawText(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            items(shelf.collections, key = { "collection:${it.key}" }) { item ->
                CollectionTile(item, Modifier.width(cardWidthDp.dp)) { open(item) }
            }
        }
    }
}

@Composable
internal fun BrowseSectionTitle(title: String, compact: Boolean = false) {
    Text(
        title,
        Modifier.padding(top = if (compact) 2.dp else 8.dp, bottom = if (compact) 4.dp else 8.dp),
        fontSize = if (compact) 15.sp else 20.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
internal fun CollectionShelf(
    rows: List<MusicCollection>,
    title: String,
    open: (MusicCollection) -> Unit,
    cardWidthDp: Int = 144,
    compact: Boolean = false,
) {
    Column {
        BrowseSectionTitle(title, compact = compact)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
            items(rows, key = { it.key }) { item ->
                CollectionTile(item, Modifier.width(cardWidthDp.dp)) { open(item) }
            }
        }
        Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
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
