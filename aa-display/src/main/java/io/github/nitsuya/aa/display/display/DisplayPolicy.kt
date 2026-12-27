package io.github.nitsuya.aa.display.display

/** Android KEYCODE_BACK and DPAD_UP through DPAD_CENTER. Never forward transport keys. */
internal fun isNavigationKey(code: Int) = code == 4 || code in 19..23

internal fun hasKeyTarget(sourceId: Int, focusedId: Int?, visible: Boolean) =
    sourceId > 0 && focusedId == sourceId && visible

/** Compare JVM type names to keep the AA compatibility checks testable without Android. */
internal object DisplayParamsPolicy {
    private val prefix = List(9) { "int" } + listOf(
        "float", "int", "float", "android.util.Size", "android.graphics.Rect",
        "android.graphics.Rect", "java.util.List", "com.google.android.gms.car.display.CarDisplayUiFeatures"
    )
    private val masked = prefix + listOf(
        "com.google.android.gms.car.display.CarDisplayBlendedUiConfig", "int"
    )

    // Prefer a regular constructor. AA 18.2.664664 has only a zero-arg constructor
    // and a synthetic 19-parameter constructor with a trailing default argument mask.
    fun rank(types: List<String>, synthetic: Boolean): Int = when {
        !synthetic && types.take(prefix.size) == prefix -> 2
        synthetic && types == masked -> 1
        else -> 0
    }

    fun explicitDpi(mask: Int) = mask and (1 shl 8).inv()
}
