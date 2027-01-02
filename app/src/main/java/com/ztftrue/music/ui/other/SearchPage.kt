package com.ztftrue.music.ui.other

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.ui.home.AlbumGridView
import com.ztftrue.music.ui.home.ArtistsGridView
import com.ztftrue.music.ui.public.BackButton
import com.ztftrue.music.ui.public.Bottom
import com.ztftrue.music.ui.public.TracksListView
import com.ztftrue.music.utils.PlayListType
import com.ztftrue.music.utils.ScrollDirectionType
import com.ztftrue.music.utils.model.AnyListBase


/**
 * Composable function for the Search screen.
 * Handles user input for search, displays search results (tracks, albums, artists).
 */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchPage(
    musicViewModel: MusicViewModel,
    navController: SnapshotStateList<Any>,
    // Inject SearchScreenViewModel using viewModel() helper with a factory
    searchScreenViewModel: SearchScreenViewModel = viewModel(
        factory = SearchScreenViewModelFactory(musicViewModel)
    )
) {
    // Collect state from the ViewModel
    val keywords by searchScreenViewModel.keywords.collectAsState()
//    val tracksList by searchScreenViewModel.tracksList.collectAsState()
//    val albumsList by searchScreenViewModel.albumsList.collectAsState()
//    val artistList by searchScreenViewModel.artistList.collectAsState()
    var modeList by remember { mutableStateOf(AnyListBase(-1, PlayListType.None)) }

    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val windowInfo = LocalWindowInfo.current
    val density = LocalDensity.current
    val containerWidthDp = with(density) { windowInfo.containerSize.width.toDp() }
    val width = (containerWidthDp / 2.5f).coerceIn(130.dp, 200.dp) + 85.dp
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(navController) },
                title = {
                    OutlinedTextField(
                        value = keywords,
                        onValueChange = { searchScreenViewModel.onKeywordsChange(it) },
                        shape = RoundedCornerShape(14.dp),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.enter_text_to_search),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        keyboardOptions = KeyboardOptions.Default.copy(
                            imeAction = ImeAction.Search,
                            keyboardType = KeyboardType.Text
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                focusRequester.freeFocus()
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 12.dp)
                            .focusRequester(focusRequester),
                        colors = TextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            cursorColor = MaterialTheme.colorScheme.primary,
                            focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                            unfocusedIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
                        ),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        singleLine = true
                    )
                }
            )
        },
        bottomBar = { Bottom(musicViewModel, navController) },
        content = { paddingValues ->
            // Determine if "No music" message should be shown
            val hasResults =
                searchScreenViewModel._albumsList.isNotEmpty()
                        || searchScreenViewModel._artistList.isNotEmpty()
                        || searchScreenViewModel._tracksList.isNotEmpty()
            // Show message if keywords are not empty, longer than 1 character, and no results are found
            val showNoMusicMessage = keywords.isNotEmpty() && !hasResults && keywords.length > 1

            if (showNoMusicMessage) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(horizontal = 16.dp), // Add some horizontal padding for text
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.no_music),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            } else if (hasResults) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    TracksListView(
                        musicViewModel = musicViewModel,
                        playList = modeList,
                        tracksList = searchScreenViewModel._tracksList,
                        showIndicator = remember {
                            mutableStateOf(true)
                        },
                        header = {
                        if (searchScreenViewModel._albumsList.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.album, ""),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Box(
                                modifier = Modifier
                                    .height(width)
                                    .background(MaterialTheme.colorScheme.secondary)
                                    .fillMaxWidth()
                            ) {
                                AlbumGridView(
                                    musicViewModel = musicViewModel,
                                    navController = navController,
                                    albumListDefault = searchScreenViewModel._albumsList,
                                    scrollDirection = ScrollDirectionType.GRID_HORIZONTAL
                                )
                            }

                            HorizontalDivider(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(color = MaterialTheme.colorScheme.onBackground)
                            )
                        }
                        if (searchScreenViewModel._artistList.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.artist, ""),
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Box(
                                modifier = Modifier
                                    .height(width)
                                    .background(MaterialTheme.colorScheme.secondary)
                                    .fillMaxWidth()
                            ) {
                                ArtistsGridView(
                                    musicViewModel = musicViewModel,
                                    navController = navController,
                                    artistListDefault = searchScreenViewModel._artistList,
                                    scrollDirection = ScrollDirectionType.GRID_HORIZONTAL
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(color = MaterialTheme.colorScheme.onBackground)
                            )
                        }
                    }
                )
            }
        }
    },
)
}
