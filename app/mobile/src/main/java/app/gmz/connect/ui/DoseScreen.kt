// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gmz.connect.AppGraph
import app.gmz.connect.R
import app.gmz.connect.protocol.BodyRegion
import app.gmz.connect.protocol.Level
import app.gmz.connect.protocol.Tissue
import app.gmz.connect.util.DoseFormat
import app.gmz.connect.util.Format

/** The total dose as effective dose per region of the body and per tissue. */
@Composable
fun DoseScreen(graph: AppGraph) {
    val live by graph.device.live.collectAsStateWithLifecycle()
    val settings by graph.device.settings.collectAsStateWithLifecycle()
    val dose = doseFormat(settings)
    val total = (live?.dose ?: 0f).toDouble()
    val limit = (settings?.alarmDose ?: 35).toDouble()
    val levels = LocalLevels.current
    var asking by rememberSaveable { mutableStateOf(false) }

    Page(stringResource(R.string.tab_dose)) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.total_dose), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        val value = dose.dose(total)
                        Text(value.number, Modifier.alignByBaseline(), style = MaterialTheme.typography.displayMedium)
                        Text(" " + value.unit, Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { asking = true }) { Icon(Icons.Reset, stringResource(R.string.reset_dose), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Spacer(Modifier.height(12.dp))
            Bar((total / limit).toFloat(), levels.main(shareLevel((total / limit).toFloat())), 10)
            Spacer(Modifier.height(8.dp))
            Hint(stringResource(R.string.share_of_limit, Format.percent(total / limit, locale()), dose.limit(limit.toInt()).toString()))
        }
        Panel {
            Text(stringResource(R.string.effective_dose), style = MaterialTheme.typography.titleMedium)
            Hint(stringResource(R.string.effective_dose_text))
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(0.42f), contentAlignment = Alignment.Center) {
                    BodyFigure({ regionLevel(total * it.share / limit) }, Modifier.widthIn(max = 150.dp).fillMaxWidth().aspectRatio(0.46f))
                }
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(0.58f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (region in BodyRegion.entries) RegionCard(region, total * region.share, limit, dose)
                }
            }
        }
        SectionTitle(stringResource(R.string.tissues))
        Panel {
            Hint(stringResource(R.string.tissues_text))
            Spacer(Modifier.height(8.dp))
            for (tissue in Tissue.entries) TissueRow(tissue, total, dose)
        }
        Hint(stringResource(R.string.not_a_dosimeter), Modifier.padding(horizontal = 6.dp), MaterialTheme.typography.bodySmall)
    }
    if (asking) {
        ConfirmDialog(stringResource(R.string.reset_dose), stringResource(R.string.reset_text), stringResource(R.string.reset), onDismiss = { asking = false }) { graph.device.reset("dose") }
    }
}

private fun regionLevel(share: Double) = shareLevel(share.toFloat())

@Composable
private fun regionName(region: BodyRegion) = stringResource(
    when (region) {
        BodyRegion.HEAD -> R.string.region_head
        BodyRegion.UPPER -> R.string.region_upper
        BodyRegion.LOWER -> R.string.region_lower
    },
)

@Composable
private fun RegionCard(region: BodyRegion, value: Double, limit: Double, dose: DoseFormat) {
    val levels = LocalLevels.current
    val level = regionLevel(value / limit)
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(levels.container(level)).padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
    ) {
        Text(regionName(region), style = MaterialTheme.typography.labelLarge, color = levels.text(level))
        Row {
            val q = dose.dose(value)
            FitText(q.number, Modifier.weight(1f, fill = false).alignByBaseline(), MaterialTheme.typography.headlineSmall.digits().copy(color = levels.text(level)))
            Text(" " + q.unit, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = levels.text(level))
        }
        Text(stringResource(R.string.share_of_dose, Format.percent(region.share, locale())), style = MaterialTheme.typography.bodySmall, color = levels.text(level))
    }
}

@Composable
private fun TissueRow(tissue: Tissue, total: Double, dose: DoseFormat) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row {
                Text(stringResource(tissueName(tissue)), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(Format.decimal(tissue.weight, 2, locale()), style = MaterialTheme.typography.bodyMedium.digits(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(5.dp))
            Bar((tissue.weight / 0.12).toFloat(), MaterialTheme.colorScheme.primary, 5)
        }
        Text(
            dose.dose(total * tissue.weight).toString(), Modifier.width(98.dp), style = MaterialTheme.typography.bodyLarge.digits(),
            textAlign = TextAlign.End, maxLines = 1,
        )
    }
}

private fun tissueName(tissue: Tissue) = when (tissue) {
    Tissue.BONE_MARROW -> R.string.tissue_bone_marrow
    Tissue.COLON -> R.string.tissue_colon
    Tissue.LUNGS -> R.string.tissue_lungs
    Tissue.STOMACH -> R.string.tissue_stomach
    Tissue.BREAST -> R.string.tissue_breast
    Tissue.REMAINDER -> R.string.tissue_remainder
    Tissue.GONADS -> R.string.tissue_gonads
    Tissue.BLADDER -> R.string.tissue_bladder
    Tissue.OESOPHAGUS -> R.string.tissue_oesophagus
    Tissue.LIVER -> R.string.tissue_liver
    Tissue.THYROID -> R.string.tissue_thyroid
    Tissue.SKIN -> R.string.tissue_skin
    Tissue.BONE_SURFACE -> R.string.tissue_bone_surface
    Tissue.BRAIN -> R.string.tissue_brain
    Tissue.SALIVARY_GLANDS -> R.string.tissue_salivary
}

@Composable
fun Bar(share: Float, color: Color, height: Int, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(share.coerceIn(0f, 1f), tween(500), label = "bar")
    Box(modifier.fillMaxWidth().height(height.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        if (shown > 0) Box(Modifier.fillMaxWidth(shown).height(height.dp).clip(CircleShape).background(color))
    }
}

/** A person made of round shapes, in three parts: head, upper and lower body. */
@Composable
private fun BodyFigure(level: (BodyRegion) -> Level, modifier: Modifier) {
    val levels = LocalLevels.current
    val colors = BodyRegion.entries.map { animateColorAsState(levels.main(level(it)), tween(600), label = "region").value }
    Canvas(modifier) {
        // Drawn on a grid of 100 x 217
        val factor = minOf(size.width / 100f, size.height / 217f)
        val shift = Offset((size.width - 100 * factor) / 2, (size.height - 217 * factor) / 2)
        scale(factor, factor, Offset.Zero) {
            fun bar(x: Float, y: Float, w: Float, h: Float, r: Float) = Path().apply { addRoundRect(RoundRect(Rect(Offset(x, y), Size(w, h)), CornerRadius(r))) }
            fun draw(path: Path, color: Color) = drawPath(path.apply { translate(shift / factor) }, color)

            draw(Path().apply { addOval(Rect(Offset(50f, 19f), 17.5f)) }, colors[0])
            // Shoulders and arms in one piece, chest between them
            val arms = bar(14f, 42f, 72f, 78f, 17f)
            val gaps = Path.combine(PathOperation.Union, bar(27.5f, 63f, 4f, 70f, 2f), bar(68.5f, 63f, 4f, 70f, 2f))
            val belly = Path().apply { addRect(Rect(31.5f, 112f, 68.5f, 130f)) }
            draw(Path.combine(PathOperation.Difference, Path.combine(PathOperation.Difference, arms, gaps), belly), colors[1])
            val hips = bar(31.5f, 115f, 37f, 100f, 9f)
            val gap = bar(48f, 136f, 4f, 90f, 2f)
            draw(Path.combine(PathOperation.Difference, hips, gap), colors[2])
        }
    }
}
