package com.example.data.studio

import androidx.compose.ui.geometry.Offset
import kotlin.math.abs

enum class PhotographicStyle(
    val label: String,
    val badge: String,
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val shadows: Float = 0f,
    val highlights: Float = 0f,
    val blackPoint: Float = 0f,
    val vibrance: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val clarity: Float = 0f,
    val vignette: Float = 0f,
    val monochrome: Boolean = false
) {
    ORIGINAL(
        label = "Original",
        badge = "RAW"
    ),
    IPHONE_NATURAL(
        label = "iPhone 17 Natural",
        badge = "i17",
        exposure = 0.05f,
        contrast = 0.14f,
        shadows = 0.22f,
        highlights = -0.18f,
        vibrance = 0.16f,
        warmth = 0.06f,
        clarity = 0.14f
    ),
    RICH_CONTRAST(
        label = "Rich Contrast",
        badge = "i17",
        exposure = -0.02f,
        contrast = 0.34f,
        shadows = -0.14f,
        highlights = -0.10f,
        blackPoint = 0.18f,
        vibrance = 0.24f,
        warmth = 0.05f,
        clarity = 0.22f,
        vignette = 0.18f
    ),
    S26_VIVID(
        label = "S26 Vivid",
        badge = "S26",
        exposure = 0.08f,
        contrast = 0.22f,
        shadows = 0.26f,
        highlights = -0.22f,
        vibrance = 0.42f,
        saturation = 0.14f,
        warmth = 0.04f,
        clarity = 0.28f
    ),
    WARM_GOLD(
        label = "Amber Gold",
        badge = "GOLD",
        exposure = 0.06f,
        contrast = 0.12f,
        shadows = 0.18f,
        highlights = -0.12f,
        vibrance = 0.20f,
        warmth = 0.36f,
        tint = 0.06f,
        clarity = 0.10f,
        vignette = 0.14f
    ),
    COOL_STUDIO(
        label = "Cool Studio",
        badge = "COOL",
        exposure = 0.04f,
        contrast = 0.18f,
        shadows = 0.16f,
        highlights = -0.14f,
        vibrance = 0.12f,
        warmth = -0.28f,
        tint = -0.06f,
        clarity = 0.20f
    ),
    CINEMATIC(
        label = "Cinematic",
        badge = "FILM",
        exposure = -0.03f,
        contrast = 0.26f,
        shadows = -0.06f,
        highlights = -0.24f,
        blackPoint = 0.16f,
        vibrance = 0.16f,
        saturation = -0.08f,
        warmth = 0.14f,
        tint = -0.08f,
        clarity = 0.18f,
        vignette = 0.32f
    ),
    BW_DRAMA(
        label = "B&W Drama",
        badge = "MONO",
        exposure = 0.02f,
        contrast = 0.42f,
        shadows = -0.12f,
        highlights = -0.16f,
        blackPoint = 0.22f,
        clarity = 0.34f,
        vignette = 0.28f,
        monochrome = true
    )
}

enum class BokehStyle(val label: String, val subtitle: String) {
    NATURAL("Natural Bokeh", "Creamy DSLR lens depth"),
    STUDIO_DIM("Studio Light", "Softly dims background"),
    COLOR_POP("B&W Backdrop", "Monochrome background pop")
}

enum class CropAspectRatio(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE_1_1("1:1", 1f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    CLASSIC_3_4("3:4", 3f / 4f),
    WIDE_16_9("16:9", 16f / 9f),
    STORY_9_16("9:16", 9f / 16f)
}

enum class PhotoFrameStyle(val label: String) {
    NONE("No Frame"),
    WHITE_MAT("Gallery White"),
    CINEMA_DARK("Cinema Dark"),
    POLAROID_INSTANT("Polaroid")
}

enum class StampPosition(val label: String) {
    BOTTOM_LEFT("Left"),
    BOTTOM_CENTER("Center"),
    BOTTOM_RIGHT("Right")
}

enum class StudioToolTab(val label: String) {
    REMASTER("Enhance"),
    PORTRAIT("Portrait"),
    STYLES("Styles"),
    ADJUST("Adjust"),
    CROP("Crop"),
    FRAMES("Frame")
}

enum class AdjustGroup(val label: String) {
    LIGHT("Light"),
    COLOR("Color"),
    DETAIL("Detail")
}

enum class AdjustParam(
    val label: String,
    val group: AdjustGroup,
    val minValue: Float,
    val maxValue: Float
) {
    EXPOSURE("Exposure", AdjustGroup.LIGHT, -1f, 1f),
    SHADOWS("Shadows", AdjustGroup.LIGHT, -1f, 1f),
    HIGHLIGHTS("Highlights", AdjustGroup.LIGHT, -1f, 1f),
    CONTRAST("Contrast", AdjustGroup.LIGHT, -1f, 1f),
    BLACK_POINT("Blacks", AdjustGroup.LIGHT, -1f, 1f),

    VIBRANCE("Vibrance", AdjustGroup.COLOR, -1f, 1f),
    SATURATION("Saturation", AdjustGroup.COLOR, -1f, 1f),
    WARMTH("Warmth", AdjustGroup.COLOR, -1f, 1f),
    TINT("Tint", AdjustGroup.COLOR, -1f, 1f),

    CLARITY("Clarity", AdjustGroup.DETAIL, 0f, 1f),
    SHARPNESS("Sharpness", AdjustGroup.DETAIL, 0f, 1f),
    VIGNETTE("Vignette", AdjustGroup.DETAIL, 0f, 1f)
}

data class PhotoEditState(
    // One-tap S26 / iPhone AI Remaster & Smart HDR
    val remasterEnabled: Boolean = false,
    val remasterIntensity: Float = 0.78f,
    val smartHdr: Float = 0f,

    // Pro Portrait Bokeh Blur (f/1.4 - f/16)
    val portraitBlurEnabled: Boolean = false,
    val apertureFStop: Float = 2.0f,
    val bokehStyle: BokehStyle = BokehStyle.NATURAL,
    val edgeSoftness: Float = 0.50f,
    // Normalized [0..1, 0..1] tap focus point; null = auto AI subject mask
    val focusPoint: Offset? = null,

    // Flagship Photographic Styles
    val style: PhotographicStyle = PhotographicStyle.ORIGINAL,
    val styleIntensity: Float = 0.85f,

    // Pro Light, Color & Detail sliders
    val exposure: Float = 0f,
    val shadows: Float = 0f,
    val highlights: Float = 0f,
    val contrast: Float = 0f,
    val blackPoint: Float = 0f,
    val vibrance: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val clarity: Float = 0f,
    val sharpness: Float = 0f,
    val vignette: Float = 0f,

    // Geometry: Crop, Rotate 90°, Flip & Straighten
    val rotationQuarterTurns: Int = 0,
    val straightenDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val cropAspect: CropAspectRatio = CropAspectRatio.ORIGINAL,

    // Gallery Frames & EXIF Date / Watermark Stamp
    val frameStyle: PhotoFrameStyle = PhotoFrameStyle.NONE,
    val showDateStamp: Boolean = false,
    val dateStampText: String = "",
    val customWatermark: String = "",
    val stampPosition: StampPosition = StampPosition.BOTTOM_RIGHT,
    val stampWarmAmber: Boolean = true
) {
    val fStopLabel: String
        get() = if (apertureFStop >= 10f) {
            "f/${apertureFStop.toInt()}"
        } else {
            String.format(java.util.Locale.US, "f/%.1f", apertureFStop)
        }

    fun hasGeometryEdits(): Boolean =
        ((rotationQuarterTurns % 4) + 4) % 4 != 0 ||
            abs(straightenDegrees) > 0.2f ||
            flipHorizontal ||
            flipVertical ||
            cropAspect != CropAspectRatio.ORIGINAL

    fun hasFrameOrStamp(): Boolean =
        frameStyle != PhotoFrameStyle.NONE ||
            (showDateStamp && dateStampText.isNotBlank()) ||
            customWatermark.isNotBlank()

    fun isModified(): Boolean {
        return remasterEnabled ||
            smartHdr > 0.01f ||
            portraitBlurEnabled ||
            style != PhotographicStyle.ORIGINAL ||
            abs(exposure) > 0.01f ||
            abs(shadows) > 0.01f ||
            abs(highlights) > 0.01f ||
            abs(contrast) > 0.01f ||
            abs(blackPoint) > 0.01f ||
            abs(vibrance) > 0.01f ||
            abs(saturation) > 0.01f ||
            abs(warmth) > 0.01f ||
            abs(tint) > 0.01f ||
            clarity > 0.01f ||
            sharpness > 0.01f ||
            vignette > 0.01f ||
            hasGeometryEdits() ||
            hasFrameOrStamp()
    }

    fun valueOf(param: AdjustParam): Float = when (param) {
        AdjustParam.EXPOSURE -> exposure
        AdjustParam.SHADOWS -> shadows
        AdjustParam.HIGHLIGHTS -> highlights
        AdjustParam.CONTRAST -> contrast
        AdjustParam.BLACK_POINT -> blackPoint
        AdjustParam.VIBRANCE -> vibrance
        AdjustParam.SATURATION -> saturation
        AdjustParam.WARMTH -> warmth
        AdjustParam.TINT -> tint
        AdjustParam.CLARITY -> clarity
        AdjustParam.SHARPNESS -> sharpness
        AdjustParam.VIGNETTE -> vignette
    }

    fun withParam(param: AdjustParam, value: Float): PhotoEditState {
        val clamped = value.coerceIn(param.minValue, param.maxValue)
        return when (param) {
            AdjustParam.EXPOSURE -> copy(exposure = clamped)
            AdjustParam.SHADOWS -> copy(shadows = clamped)
            AdjustParam.HIGHLIGHTS -> copy(highlights = clamped)
            AdjustParam.CONTRAST -> copy(contrast = clamped)
            AdjustParam.BLACK_POINT -> copy(blackPoint = clamped)
            AdjustParam.VIBRANCE -> copy(vibrance = clamped)
            AdjustParam.SATURATION -> copy(saturation = clamped)
            AdjustParam.WARMTH -> copy(warmth = clamped)
            AdjustParam.TINT -> copy(tint = clamped)
            AdjustParam.CLARITY -> copy(clarity = clamped)
            AdjustParam.SHARPNESS -> copy(sharpness = clamped)
            AdjustParam.VIGNETTE -> copy(vignette = clamped)
        }
    }
}

data class AutoRemasterMetrics(
    val exposureBoost: Float,
    val shadowLift: Float,
    val highlightRecover: Float,
    val contrastBoost: Float,
    val warmthShift: Float,
    val vibranceBoost: Float,
    val clarityBoost: Float,
    val sharpnessBoost: Float
)

data class SubjectMaskData(
    val width: Int,
    val height: Int,
    val confidences: FloatArray,
    val hasStrongSubject: Boolean,
    val subjectCoverageRatio: Float
)

data class SavedStudioPhoto(
    val uriString: String,
    val displayName: String,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long
)
