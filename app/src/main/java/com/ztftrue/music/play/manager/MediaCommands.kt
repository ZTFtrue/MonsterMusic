package com.ztftrue.music.play.manager

import android.os.Bundle
import androidx.media3.session.SessionCommand

object MediaCommands {
    val SAVED_QUEUE = SessionCommand("queue.SAVED", Bundle.EMPTY)
    // DSP & Effects
    val COMMAND_CHANGE_PITCH = SessionCommand("dsp.CHANGE_PITCH", Bundle.EMPTY)
    val COMMAND_CHANGE_Q = SessionCommand("dsp.CHANGE_Q", Bundle.EMPTY)
    val COMMAND_DSP_ENABLE = SessionCommand("dsp.ENABLE", Bundle.EMPTY)
    val COMMAND_BASS_BOOST_ENABLE = SessionCommand("dsp.BASS_BOOST_ENABLE", Bundle.EMPTY)
    val COMMAND_BASS_BOOST_STRENGTH = SessionCommand("dsp.BASS_BOOST_STRENGTH", Bundle.EMPTY)
    val COMMAND_PREAMP_ENABLE = SessionCommand("dsp.PREAMP_ENABLE", Bundle.EMPTY)
    val COMMAND_PREAMP_GAIN = SessionCommand("dsp.PREAMP_GAIN", Bundle.EMPTY)
    val COMMAND_VIRTUALIZER_ENABLE = SessionCommand("dsp.VIRTUALIZER_ENABLE", Bundle.EMPTY)
    val COMMAND_VIRTUALIZER_STRENGTH = SessionCommand("dsp.VIRTUALIZER_STRENGTH", Bundle.EMPTY)

    // DSP
    val COMMAND_DSP_SET_BAND = SessionCommand("dsp.SET_BAND", Bundle.EMPTY)
    val COMMAND_DSP_FLATTEN = SessionCommand("dsp.FLATTEN", Bundle.EMPTY)
    val COMMAND_DSP_SET_BANDS = SessionCommand("dsp.SET_BANDS", Bundle.EMPTY)
    val COMMAND_DSP_SET_PRESET = SessionCommand("dsp.SET_PRESET", Bundle.EMPTY)
    val COMMAND_SET_SHOW_PITCH_FINE = SessionCommand("dsp.SET_SHOW_PITCH_FINE", Bundle.EMPTY)
    val COMMAND_SET_SHOW_SPEED_FINE = SessionCommand("dsp.SET_SHOW_SPEED_FINE", Bundle.EMPTY)
    val COMMAND_SET_TRACK_EFFECT_ENABLE = SessionCommand("dsp.SET_TRACK_EFFECT_ENABLE", Bundle.EMPTY)
    val COMMAND_RESET_TRACK_EFFECT = SessionCommand("dsp.RESET_TRACK_EFFECT", Bundle.EMPTY)
    val COMMAND_AUDIO_EFFECT_UPDATE = SessionCommand("dsp.AUDIO_EFFECT_UPDATE", Bundle.EMPTY)
    val COMMAND_RESET_LIMITER = SessionCommand("dsp.RESET_LIMITER", Bundle.EMPTY)

    // Echo
    val COMMAND_ECHO_ENABLE = SessionCommand("echo.ENABLE", Bundle.EMPTY)
    val COMMAND_ECHO_SET_DELAY = SessionCommand("echo.SET_DELAY", Bundle.EMPTY)
    val COMMAND_ECHO_SET_DECAY = SessionCommand("echo.SET_DECAY", Bundle.EMPTY)
    val COMMAND_ECHO_SET_FEEDBACK = SessionCommand("echo.SET_FEEDBACK", Bundle.EMPTY)

    // Reverb
    val COMMAND_REVERB_ENABLE = SessionCommand("reverb.ENABLE", Bundle.EMPTY)
    val COMMAND_REVERB_SET_PARAMS = SessionCommand("reverb.SET_PARAMS", Bundle.EMPTY)

    // Chorus
    val COMMAND_CHORUS_ENABLE = SessionCommand("chorus.ENABLE", Bundle.EMPTY)
    val COMMAND_CHORUS_SET_PARAMS = SessionCommand("chorus.SET_PARAMS", Bundle.EMPTY)

    // Flanger
    val COMMAND_FLANGER_ENABLE = SessionCommand("flanger.ENABLE", Bundle.EMPTY)
    val COMMAND_FLANGER_SET_PARAMS = SessionCommand("flanger.SET_PARAMS", Bundle.EMPTY)

    // Polyphony
    val COMMAND_POLYPHONY_ENABLE = SessionCommand("polyphony.ENABLE", Bundle.EMPTY)
    val COMMAND_POLYPHONY_SET_PARAMS = SessionCommand("polyphony.SET_PARAMS", Bundle.EMPTY)

    // Delay Effect
    val COMMAND_DELAY_ENABLE = SessionCommand("delay.ENABLE", Bundle.EMPTY)
    val COMMAND_DELAY_SET_PARAMS = SessionCommand("delay.SET_PARAMS", Bundle.EMPTY)

    val COMMAND_SEARCH = SessionCommand("app.SEARCH", Bundle.EMPTY)

    val COMMAND_SET_AUTO_HANDLE_AUDIO_FOCUS =
        SessionCommand("app.SET_AUTO_HANDLE_AUDIO_FOCUS", Bundle.EMPTY)


    // Visualization
    val COMMAND_VISUALIZATION_ENABLE = SessionCommand("vis.ENABLE", Bundle.EMPTY)
    val COMMAND_SET_FFT_ENGINE = SessionCommand("vis.SET_FFT_ENGINE", Bundle.EMPTY)
    val COMMAND_SET_EQUALIZER_TYPE = SessionCommand("dsp.SET_EQUALIZER_TYPE", Bundle.EMPTY)

    // Sleep Timer
    val COMMAND_SET_SLEEP_TIMER = SessionCommand("timer.SET_SLEEP", Bundle.EMPTY)
    val COMMAND_SLEEP_STATE_UPDATE = SessionCommand("timer.SLEEP_STATE", Bundle.EMPTY)

    val COMMAND_VISUALIZATION_CONNECTED = SessionCommand("vis.CONNECTED", Bundle.EMPTY)
    val COMMAND_GET_INITIALIZED_DATA = SessionCommand("vis.GET_INITIALIZED_DATA", Bundle.EMPTY)

    // 命令：通知 Service 可视化组件将要断开/不可见
    val COMMAND_VISUALIZATION_DISCONNECTED = SessionCommand("vis.DISCONNECTED", Bundle.EMPTY)

    val COMMAND_APP_EXIT = SessionCommand("app.EXIT", Bundle.EMPTY)
    val COMMAND_TRACKS_UPDATE = SessionCommand("tracks.UPDATE", Bundle.EMPTY)
    val COMMAND_TRACK_DELETE = SessionCommand("app.TRACK_DELETE", Bundle.EMPTY)
    val COMMAND_PlAY_LIST_CHANGE = SessionCommand("app.PlAY_LIST_CHANGE", Bundle.EMPTY)
    val COMMAND_GET_PLAY_LIST_ITEM = SessionCommand("app.GET_PLAY_LIST_ITEM", Bundle.EMPTY)
    val COMMAND_CLEAR_ALBUM_CACHE = SessionCommand("app.CLEAR_ALBUM_CACHE", Bundle.EMPTY)

    val COMMAND_SORT_QUEUE = SessionCommand("queue.SORT_QUEUE", Bundle.EMPTY)
    val COMMAND_SORT_TRACKS = SessionCommand("queue.SORT_TRACKS", Bundle.EMPTY)

    val COMMAND_CHANGE_PLAYLIST = SessionCommand("queue.CHANGE_PLAYLIST", Bundle.EMPTY)
    val COMMAND_GET_CURRENT_PLAYLIST =
        SessionCommand("queue.GET_CURRENT_PLAYLIST", Bundle.EMPTY)
    val COMMAND_SMART_SHUFFLE = SessionCommand("queue.SMART_SHUFFLE", Bundle.EMPTY)

    // Key for the new playlist

    // Key for the item to start playing from
    const val KEY_START_MEDIA_ID = "key_start_media_id"


    // --- 定义所有 Bundle Key ---
    const val KEY_INDEX = "index"
    const val KEY_VALUE = "value"
    const val KEY_TRACK_ID = "long_id_value"
    const val KEY_ENABLE = "enable"
    const val KEY_DELAY = "delay"
    const val KEY_DECAY = "decay"
    const val KEY_SEARCH_QUERY = "search_query"
    const val KEY_USE_NATIVE_FFT = "use_native_fft"
    const val KEY_EQUALIZER_TYPE = "equalizer_type"
    const val KEY_ROOM_SIZE = "room_size"
    const val KEY_DAMPING = "damping"
    const val KEY_MIX = "mix"
    const val KEY_RATE = "rate"
    const val KEY_DEPTH = "depth"
    const val KEY_FEEDBACK = "feedback"
    const val KEY_SEMITONES = "semitones"
    const val KEY_DETUNE = "detune"
    const val KEY_PRESET = "preset"
    const val KEY_STRENGTH = "strength"
    const val KEY_PREAMP_GAIN = "preamp_gain"

    val COMMAND_CLEAR_QUEUE = SessionCommand("queue.CLEAR", Bundle.EMPTY)

    val COMMAND_REFRESH_ALL = SessionCommand("app.REFRESH_ALL", Bundle.EMPTY)

    // Bit-Perfect USB
    val COMMAND_SET_BIT_PERFECT_ENABLE = SessionCommand("app.SET_BIT_PERFECT_ENABLE", Bundle.EMPTY)
    val COMMAND_GET_BIT_PERFECT_STATUS = SessionCommand("app.GET_BIT_PERFECT_STATUS", Bundle.EMPTY)
    val COMMAND_BIT_PERFECT_STATUS_UPDATE = SessionCommand("app.BIT_PERFECT_STATUS_UPDATE", Bundle.EMPTY)

    const val KEY_BIT_PERFECT_ENABLE = "bit_perfect_enable"
    const val KEY_BIT_PERFECT_ACTIVE = "bit_perfect_active"
    const val KEY_BIT_PERFECT_STATUS = "bit_perfect_status"
    const val KEY_DAC_NAME = "dac_name"
    const val KEY_DAC_SAMPLE_RATES = "dac_sample_rates"

    val COMMAND_UPDATE_REPLAYGAIN = SessionCommand("app.UPDATE_REPLAYGAIN", Bundle.EMPTY)
    val COMMAND_UPDATE_GAPLESS = SessionCommand("app.UPDATE_GAPLESS", Bundle.EMPTY)
    const val KEY_REPLAYGAIN_MODE = "replaygain_mode"
    const val KEY_REPLAYGAIN_PREAMP = "replaygain_preamp"
    const val KEY_GAPLESS_ENABLE = "gapless_enable"

}