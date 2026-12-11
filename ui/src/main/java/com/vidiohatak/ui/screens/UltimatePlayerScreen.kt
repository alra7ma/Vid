package com.vidiohatak.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vidiohatak.player.UltimateAudioPlayer
import com.vidiohatak.player.UltimateVideoPlayer
import com.vidiohatak.ui.components.PlaylistPickerDialog
import com.vidiohatak.ui.viewmodel.LibraryAndPlayerViewModel

@Composable
fun UltimatePlayerScreen(
    mediaUri: String,
    title: String,
    isAudioOnly: Boolean,
    playlistId: String? = null,
    initialSeekMs: Long? = null,
    libraryViewModel: LibraryAndPlayerViewModel,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val metadataRecords by libraryViewModel.metadataRecords.collectAsStateWithLifecycle()
    val bookmarks by libraryViewModel.bookmarks.collectAsStateWithLifecycle()
    val playlists by libraryViewModel.playlists.collectAsStateWithLifecycle()

    val (queue, initialIndex) = remember(mediaUri, isAudioOnly, playlistId) {
        libraryViewModel.resolvePlaybackQueue(
            targetUri = mediaUri,
            targetTitle = title,
            isAudio = isAudioOnly,
            playlistId = playlistId
        )
    }

    var activeTitle by remember(title) { mutableStateOf(title) }
    var playlistTargetUri by remember { mutableStateOf<String?>(null) }

    playlistTargetUri?.let { targetUri ->
        PlaylistPickerDialog(
            mediaUri = targetUri,
            isAudioDefault = isAudioOnly,
            playlists = playlists,
            onSelectPlaylist = { plId -> libraryViewModel.addUriToPlaylist(plId, targetUri) },
            onCreatePlaylist = { name, audio -> libraryViewModel.createPlaylist(name, audio, targetUri) },
            onDeletePlaylist = libraryViewModel::deletePlaylist,
            onDismiss = { playlistTargetUri = null }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        SubScreenHeader(title = activeTitle, onBack = onBack)
        Spacer(Modifier.height(8.dp))

        if (isAudioOnly) {
            UltimateAudioPlayer(
                playlist = queue,
                initialIndex = initialIndex,
                savedPositionForUri = { uri ->
                    metadataRecords.firstOrNull { it.uriString == uri }?.lastPositionMs ?: 0L
                },
                onSavePlaybackPosition = libraryViewModel::savePlaybackPosition,
                onAddToLocalPlaylist = { uri -> playlistTargetUri = uri },
                onCurrentTrackChanged = { track ->
                    activeTitle = track.title
                    libraryViewModel.markOpened(track.uri)
                },
                onMessage = onShowMessage
            )
        } else {
            UltimateVideoPlayer(
                playlist = queue,
                initialIndex = initialIndex,
                initialSeekMs = initialSeekMs,
                savedPositionForUri = { uri ->
                    metadataRecords.firstOrNull { it.uriString == uri }?.lastPositionMs ?: 0L
                },
                bookmarksForUri = { uri ->
                    bookmarks.filter { it.mediaUri == uri }.sortedBy { it.positionMs }
                },
                onSavePlaybackPosition = libraryViewModel::savePlaybackPosition,
                onAddBookmark = libraryViewModel::addBookmark,
                onDeleteBookmark = libraryViewModel::deleteBookmark,
                onAddToLocalPlaylist = { uri -> playlistTargetUri = uri },
                onCurrentTrackChanged = { track ->
                    activeTitle = track.title
                    libraryViewModel.markOpened(track.uri)
                },
                onMessage = onShowMessage
            )
        }
    }
}
