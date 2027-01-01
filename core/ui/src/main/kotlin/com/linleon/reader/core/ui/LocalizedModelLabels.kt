package com.linleon.reader.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.linleon.reader.model.EdgeDragAction
import com.linleon.reader.model.HeadingDetectionMode
import com.linleon.reader.model.HeadingPreset
import com.linleon.reader.model.ImageOpenGesture
import com.linleon.reader.model.LocalAiBackend
import com.linleon.reader.model.LocalAiCatalog
import com.linleon.reader.model.LocalAiModelSpec
import com.linleon.reader.model.ReaderAction
import com.linleon.reader.model.ReaderActionCategory
import com.linleon.reader.model.TapZonePreset
import com.linleon.reader.model.VolumeKeyAction

@Composable
fun ReaderActionCategory.localizedLabel(): String =
    when (this) {
        ReaderActionCategory.NAVIGATION -> stringResource(R.string.gesture_cat_navigation)
        ReaderActionCategory.CONTROLS -> stringResource(R.string.gesture_cat_controls)
        ReaderActionCategory.AUDIO_AND_MODE -> stringResource(R.string.gesture_cat_audio)
        ReaderActionCategory.NONE -> stringResource(R.string.label_disabled)
    }

@Composable
fun ReaderAction.localizedLabel(): String =
    when (this) {
        ReaderAction.NONE -> stringResource(R.string.gesture_action_none)
        ReaderAction.PREVIOUS_PAGE -> stringResource(R.string.gesture_action_prev_page)
        ReaderAction.NEXT_PAGE -> stringResource(R.string.gesture_action_next_page)
        ReaderAction.PREVIOUS_CHAPTER -> stringResource(R.string.gesture_action_prev_chapter)
        ReaderAction.NEXT_CHAPTER -> stringResource(R.string.gesture_action_next_chapter)
        ReaderAction.TOGGLE_MENU -> stringResource(R.string.gesture_action_toggle_menu)
        ReaderAction.OPEN_CHAPTERS -> stringResource(R.string.gesture_action_open_contents)
        ReaderAction.OPEN_STYLE -> stringResource(R.string.gesture_action_open_style)
        ReaderAction.OPEN_SEARCH -> stringResource(R.string.gesture_action_open_search)
        ReaderAction.TOGGLE_BOOKMARK -> stringResource(R.string.gesture_action_toggle_bookmark)
        ReaderAction.OPEN_VOICE -> stringResource(R.string.gesture_action_open_voice)
        ReaderAction.TOGGLE_FOCUS_MODE -> stringResource(R.string.gesture_action_focus_mode)
        ReaderAction.TOGGLE_FULLSCREEN -> stringResource(R.string.gesture_action_fullscreen)
    }

@Composable
fun ReaderAction.localizedShortLabel(): String =
    when (this) {
        ReaderAction.NONE -> stringResource(R.string.gesture_action_none)
        ReaderAction.PREVIOUS_PAGE -> stringResource(R.string.gesture_action_prev_page_short)
        ReaderAction.NEXT_PAGE -> stringResource(R.string.gesture_action_next_page_short)
        ReaderAction.PREVIOUS_CHAPTER -> stringResource(R.string.gesture_action_prev_chapter_short)
        ReaderAction.NEXT_CHAPTER -> stringResource(R.string.gesture_action_next_chapter_short)
        ReaderAction.TOGGLE_MENU -> stringResource(R.string.reader_layout_menu)
        ReaderAction.OPEN_CHAPTERS -> stringResource(R.string.reader_nav_contents)
        ReaderAction.OPEN_STYLE -> stringResource(R.string.gesture_action_open_style_short)
        ReaderAction.OPEN_SEARCH -> stringResource(R.string.reader_control_search)
        ReaderAction.TOGGLE_BOOKMARK -> stringResource(R.string.reader_control_bookmark)
        ReaderAction.OPEN_VOICE -> stringResource(R.string.gesture_action_open_voice_short)
        ReaderAction.TOGGLE_FOCUS_MODE -> stringResource(R.string.gesture_action_focus_mode_short)
        ReaderAction.TOGGLE_FULLSCREEN -> stringResource(R.string.gesture_action_fullscreen_short)
    }

@Composable
fun EdgeDragAction.localizedLabel(): String =
    when (this) {
        EdgeDragAction.NONE -> stringResource(R.string.label_disabled)
        EdgeDragAction.BRIGHTNESS -> stringResource(R.string.reader_theme_brightness)
        EdgeDragAction.EXTRA_DIM -> stringResource(R.string.settings_extra_dim)
        EdgeDragAction.FONT_SIZE -> stringResource(R.string.reader_font_size)
    }

@Composable
fun EdgeDragAction.localizedShortLabel(): String =
    when (this) {
        EdgeDragAction.NONE -> stringResource(R.string.label_off)
        EdgeDragAction.BRIGHTNESS -> stringResource(R.string.gesture_edge_brightness_short)
        EdgeDragAction.EXTRA_DIM -> stringResource(R.string.gesture_edge_dim_short)
        EdgeDragAction.FONT_SIZE -> "Aa"
    }

@Composable
fun VolumeKeyAction.localizedLabel(): String =
    when (this) {
        VolumeKeyAction.SYSTEM_VOLUME -> stringResource(R.string.gesture_vol_system)
        VolumeKeyAction.PAGE_TURN -> stringResource(R.string.gesture_vol_page_turn)
        VolumeKeyAction.CHAPTER_JUMP -> stringResource(R.string.gesture_vol_chapter_jump)
        VolumeKeyAction.BRIGHTNESS -> stringResource(R.string.gesture_vol_brightness)
    }

@Composable
fun ImageOpenGesture.localizedLabel(): String =
    when (this) {
        ImageOpenGesture.SINGLE_TAP -> stringResource(R.string.gesture_image_single_tap)
        ImageOpenGesture.DOUBLE_TAP -> stringResource(R.string.gesture_image_double_tap)
        ImageOpenGesture.LONG_PRESS -> stringResource(R.string.gesture_image_long_press)
        ImageOpenGesture.PINCH_ZOOM -> stringResource(R.string.gesture_image_pinch_zoom)
    }

@Composable
fun TapZonePreset.localizedLabel(): String =
    when (this) {
        TapZonePreset.BALANCED -> stringResource(R.string.gesture_preset_balanced)
        TapZonePreset.RIGHT_HAND -> stringResource(R.string.gesture_preset_right_hand)
        TapZonePreset.LEFT_HAND -> stringResource(R.string.gesture_preset_left_hand)
        TapZonePreset.SIMPLE_NEXT -> stringResource(R.string.gesture_preset_simple_next)
        TapZonePreset.MENU_FOCUS -> stringResource(R.string.gesture_preset_menu_focus)
        TapZonePreset.ALL_MENU -> stringResource(R.string.gesture_preset_all_menu)
        TapZonePreset.GRID_3X3 -> "3×3"
        TapZonePreset.CUSTOM -> stringResource(R.string.gesture_preset_custom)
    }

@Composable
fun LocalAiBackend.localizedLabel(): String =
    when (this) {
        LocalAiBackend.AUTO -> stringResource(R.string.ai_backend_auto)
        LocalAiBackend.AICORE -> stringResource(R.string.ai_backend_aicore)
        LocalAiBackend.LITERT_LM -> stringResource(R.string.ai_backend_litert)
        LocalAiBackend.CLOUD_API -> stringResource(R.string.ai_backend_cloud_api)
        LocalAiBackend.OFF -> stringResource(R.string.ai_backend_off)
    }

@Composable
fun LocalAiModelSpec.localizedDescription(): String =
    when (id) {
        LocalAiCatalog.GEMMA3_1B_ID -> stringResource(R.string.ai_model_gemma3_1b_desc)
        LocalAiCatalog.QWEN3_0_6B_ID -> stringResource(R.string.ai_model_qwen3_06b_desc)
        LocalAiCatalog.QWEN3_5_0_8B_ID -> stringResource(R.string.ai_model_qwen35_08b_desc)
        LocalAiCatalog.QWEN3_5_2B_ID -> stringResource(R.string.ai_model_qwen35_2b_desc)
        LocalAiCatalog.GEMMA4_E2B_ID -> stringResource(R.string.ai_model_gemma4_e2b_desc)
        LocalAiCatalog.QWEN3_5_4B_ID -> stringResource(R.string.ai_model_qwen35_4b_desc)
        LocalAiCatalog.GEMMA4_E4B_ID -> stringResource(R.string.ai_model_gemma4_e4b_desc)
        else -> description
    }

@Composable
fun HeadingPreset.localizedLabel(): String =
    when (this) {
        HeadingPreset.OFF -> stringResource(R.string.headings_preset_off)
        HeadingPreset.AUTO -> stringResource(R.string.headings_preset_auto)
        HeadingPreset.NUMBERED_LINE -> stringResource(R.string.headings_preset_numbered_line)
        HeadingPreset.NUMBER_AND_TITLE -> stringResource(R.string.headings_preset_number_and_title)
        HeadingPreset.ENGLISH_CHAPTER -> stringResource(R.string.headings_preset_english)
        HeadingPreset.CHINESE_CHAPTER -> stringResource(R.string.headings_preset_chinese)
        HeadingPreset.CUSTOM -> stringResource(R.string.headings_preset_custom)
    }

@Composable
fun HeadingDetectionMode.localizedLabel(): String =
    when (this) {
        HeadingDetectionMode.AUTO -> stringResource(R.string.headings_mode_auto)
        HeadingDetectionMode.AI_PATTERN -> stringResource(R.string.headings_mode_ai)
        HeadingDetectionMode.HEURISTICS -> stringResource(R.string.headings_mode_heuristics)
        HeadingDetectionMode.AI_FULL -> stringResource(R.string.headings_mode_ai_full)
        HeadingDetectionMode.OFF -> stringResource(R.string.headings_mode_off)
    }

@Composable
fun HeadingDetectionMode.localizedSubtitle(): String =
    when (this) {
        HeadingDetectionMode.AUTO -> stringResource(R.string.headings_mode_auto_sub)
        HeadingDetectionMode.AI_PATTERN -> stringResource(R.string.headings_mode_ai_sub)
        HeadingDetectionMode.HEURISTICS -> stringResource(R.string.headings_mode_heuristics_sub)
        HeadingDetectionMode.AI_FULL -> stringResource(R.string.headings_mode_ai_full_sub)
        HeadingDetectionMode.OFF -> stringResource(R.string.headings_mode_off_sub)
    }
