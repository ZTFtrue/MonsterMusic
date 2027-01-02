package com.ztftrue.music.ui.play

import android.os.Bundle
import com.ztftrue.music.play.prepareAudioEdit
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.ztftrue.music.MusicViewModel
import com.ztftrue.music.R
import com.ztftrue.music.play.manager.MediaCommands
import com.ztftrue.music.ui.public.BackTopBar

@UnstableApi
@Composable
fun StudioEqPage(
    musicViewModel: MusicViewModel,
    navController: SnapshotStateList<Any>,
) {
    com.ztftrue.music.play.MonitorAudioEdits()
    Scaffold(
        topBar = {
            BackTopBar(navController, stringResource(R.string.studio_peq_tab))
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .navigationBarsPadding()
                .prepareAudioEdit(),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            item {
                StudioPanel(
                    graphicEnabled = musicViewModel.enableEqualizer.value,
                    embeddedTab = true,
                    onDisableGraphicEq = {
                        if (musicViewModel.enableEqualizer.value) {
                            musicViewModel.enableEqualizer.value = false
                            val bundle = Bundle().apply { putBoolean("enable", false) }
                            musicViewModel.browser?.sendCustomCommand(
                                MediaCommands.COMMAND_DSP_ENABLE,
                                bundle
                            )
                        }
                    }
                )
            }
        }
    }
}
