package at.bernhardberger.tvhplayer.touch.ui

import at.bernhardberger.tvhplayer.settings.VideoScalingPreset
import at.bernhardberger.tvhplayer.touch.R

internal val VideoScalingPreset.labelRes: Int
    get() = when (this) {
        VideoScalingPreset.DEVICE -> R.string.settings_scaling_device
        VideoScalingPreset.NATURAL -> R.string.settings_scaling_natural
        VideoScalingPreset.CRISP -> R.string.settings_scaling_crisp
        VideoScalingPreset.SHARP -> R.string.settings_scaling_sharp
        VideoScalingPreset.ENHANCED -> R.string.settings_scaling_enhanced
    }

internal val VideoScalingPreset.summaryRes: Int
    get() = when (this) {
        VideoScalingPreset.DEVICE -> R.string.settings_scaling_device_summary
        VideoScalingPreset.NATURAL -> R.string.settings_scaling_natural_summary
        VideoScalingPreset.CRISP -> R.string.settings_scaling_crisp_summary
        VideoScalingPreset.SHARP -> R.string.settings_scaling_sharp_summary
        VideoScalingPreset.ENHANCED -> R.string.settings_scaling_enhanced_summary
    }
