package dev.sonder.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.sonder.mobile.data.AlbumDto
import dev.sonder.mobile.data.HomeDto
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.data.TrackDto
import dev.sonder.mobile.ui.theme.SonderTokens
import java.util.Calendar

@Composable
fun HomeScreen(
    serverName: String,
    repository: LibraryRepository,
    onOpenAlbum: (Long) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onPlayTracks: (List<TrackDto>, Int) -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var home by remember { mutableStateOf<HomeDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(repository) {
        loading = true
        error = null
        runCatching { repository.home() }
            .onSuccess {
                home = it
                loading = false
            }
            .onFailure {
                error = it.message ?: "Unable to load library"
                loading = false
            }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(SonderTokens.Canvas),
        contentPadding = PaddingValues(top = 20.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(SonderTokens.Ok),
                        )
                        Text(
                            text = serverName,
                            style = MaterialTheme.typography.bodySmall,
                            color = SonderTokens.Ink2,
                        )
                    }
                    TextButton(onClick = onDisconnect) {
                        Text("Disconnect", color = SonderTokens.Ink3)
                    }
                }
                Text(
                    text = timeOfDayGreeting(),
                    style = MaterialTheme.typography.displayLarge,
                )
            }
        }

        if (loading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = SonderTokens.Ink)
                }
            }
        } else if (error != null) {
            item {
                Text(
                    text = error.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = SonderTokens.Error,
                    modifier = Modifier.padding(horizontal = 18.dp),
                )
            }
        } else {
            val data = home ?: return@LazyColumn

            if (data.recentAlbums.isNotEmpty()) {
                item {
                    AlbumShelf(
                        title = "Recently Played",
                        albums = data.recentAlbums,
                        artUrlOf = { repository.artUrl(it) },
                        onOpenAlbum = onOpenAlbum,
                    )
                }
            }

            if (data.recentlyAddedAlbums.isNotEmpty()) {
                item {
                    AlbumShelf(
                        title = "Recently Added",
                        albums = data.recentlyAddedAlbums,
                        artUrlOf = { repository.artUrl(it) },
                        onOpenAlbum = onOpenAlbum,
                    )
                }
            }

            if (data.favoriteTracks.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Favorites", style = MaterialTheme.typography.titleLarge)
                        data.favoriteTracks.take(6).forEachIndexed { idx, track ->
                            TrackListRow(
                                track = track,
                                artUrl = repository.artUrl(track.artHash),
                                onClick = { onPlayTracks(data.favoriteTracks, idx) },
                            )
                        }
                    }
                }
            }

            if (data.playlists.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Playlists", style = MaterialTheme.typography.titleLarge)
                        data.playlists.forEach { pl ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(SonderTokens.Soft)
                                    .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(12.dp))
                                    .clickable { onOpenPlaylist(pl.id) }
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(pl.name, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "${pl.itemCount} tracks",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumShelf(
    title: String,
    albums: List<AlbumDto>,
    artUrlOf: (String?) -> String?,
    onOpenAlbum: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(albums, key = { it.id }) { album ->
                Column(
                    modifier = Modifier
                        .width(148.dp)
                        .clickable { onOpenAlbum(album.id) },
                ) {
                    CoverArtBox(
                        artUrl = artUrlOf(album.artHash),
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = album.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = album.artist ?: "Unknown Artist",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun CoverArtBox(
    artUrl: String?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(SonderTokens.Soft)
            .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (artUrl != null) {
            AsyncImage(
                model = artUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text("♪", color = SonderTokens.Ink3)
        }
    }
}

private fun timeOfDayGreeting(): String {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Late night listening"
    }
}
