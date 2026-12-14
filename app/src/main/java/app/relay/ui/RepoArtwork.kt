package app.relay.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.relay.data.Repo
import app.relay.data.RepoIcons

@Composable
fun RepoArtwork(repo: Repo, modifier: Modifier = Modifier, packageName: String? = null) {
    val context = LocalContext.current.applicationContext
    val iconUpdates = remember(repo.ref) { RepoIcons.archiveChanges(repo.ref) }
    val revision by iconUpdates.collectAsState(initial = 0L)
    val bitmap by key(repo.ref, packageName, context) {
        produceState<Bitmap?>(null, revision) { value = RepoIcons.load(context, repo.ref, packageName) }
    }
    val artwork = remember(bitmap) { bitmap?.asImageBitmap() }
    val palette = MaterialTheme.colorScheme
    val outline = LocalRelayIconStyle.current == RelayIconStyle.OUTLINE
    Box(
        modifier.clip(RoundedCornerShape(24)).background(
            if (artwork == null && !outline) palette.secondaryContainer else palette.surfaceContainerHigh,
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (artwork != null) {
            Image(artwork, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        } else {
            Canvas(Modifier.fillMaxSize(0.52f)) {
                val unit = size.minDimension
                val color = if (outline) palette.onSurfaceVariant else palette.onSecondaryContainer
                val origin = Offset((size.width - unit) / 2, (size.height - unit) / 2)
                val stroke = Stroke(unit * 0.065f)
                val radius = CornerRadius(unit * 0.18f)
                drawRoundRect(color, origin + Offset(unit * .095f, unit * .095f), Size(unit * .81f, unit * .81f),
                    radius, style = stroke)
                for (x in listOf(.34f, .55f)) for (y in listOf(.34f, .55f)) {
                    drawRoundRect(color, origin + Offset(unit * x, unit * y), Size(unit * .12f, unit * .12f),
                        CornerRadius(unit * .025f), style = if (outline) Stroke(unit * .031f) else androidx.compose.ui.graphics.drawscope.Fill)
                }
            }
        }
    }
}
