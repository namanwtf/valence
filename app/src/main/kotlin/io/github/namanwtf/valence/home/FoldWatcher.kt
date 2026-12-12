package io.github.namanwtf.valence.home

import android.app.Activity
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import io.github.namanwtf.valence.core.Fold
import io.github.namanwtf.valence.core.RectDp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The fold inside the home window, from Jetpack WindowManager, in window dp. The window manager pushes changes (no polling);
 * the flow is collected only while the home screen is started.
 */
object FoldWatcher {
    fun folds(activity: Activity): Flow<Fold?> =
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity)
            .map { toFold(it, activity.resources.displayMetrics.density) }
            .distinctUntilChanged()

    fun toFold(info: WindowLayoutInfo, density: Float): Fold? {
        val f = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() ?: return null
        val b = f.bounds
        return Fold(
            bounds = RectDp(b.left / density, b.top / density, b.right / density, b.bottom / density),
            vertical = f.orientation == FoldingFeature.Orientation.VERTICAL,
            halfOpened = f.state == FoldingFeature.State.HALF_OPENED,
            separating = f.isSeparating,
        )
    }
}
