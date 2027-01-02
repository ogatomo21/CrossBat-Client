package net.ogatomo.crossbat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val topics = listOf("端末一覧", "履歴", "送信項目")
private val titles = listOf("充電が必要な端末は？", "いつ、どれだけ減った？", "送る情報は自分で選択")
private val descriptions = listOf(
    "スマホやPCの残量と充電状態を、同じアカウントでまとめて確認できます。",
    "Web版のグラフで、過去24時間や7日間の残量の変化をたどれます。",
    "ログインしたら、この端末から送る項目を選びます。登録後も変更できます。"
)

@Composable
fun Welcome(busy: Boolean, login: () -> Unit) {
    val pager = rememberPagerState { topics.size }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("いつでも、残量をひと目で。", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text("スマホやPCのバッテリーを、ひとつの画面で確認。", style = MaterialTheme.typography.bodyLarge)
                Text("Googleでログインして、この端末の送信項目を選択します。", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = login, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = !busy, shape = MaterialTheme.shapes.extraLarge) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp).clearAndSetSemantics {}, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("ログイン処理中")
                    } else Text("Googleでログイン")
                }
            }
        }
        Text("CrossBatでできること", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            topics.forEachIndexed { i, title ->
                SegmentedButton(
                    selected = pager.currentPage == i,
                    onClick = { scope.launch { pager.animateScrollToPage(i) } },
                    shape = SegmentedButtonDefaults.itemShape(i, topics.size),
                    enabled = !busy,
                    icon = {}
                ) { Text(title, style = MaterialTheme.typography.labelMedium) }
            }
        }
        HorizontalPager(
            state = pager,
            pageSpacing = 16.dp,
            verticalAlignment = Alignment.Top,
            userScrollEnabled = !busy
        ) { page ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    titles[page],
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    descriptions[page],
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = colors.surfaceContainerLow
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("表示例", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        when (page) {
                            0 -> WelcomeBatteryPreview()
                            1 -> WelcomeHistoryPreview()
                            else -> WelcomePrivacyPreview()
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${pager.currentPage + 1} / ${topics.size}",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.semantics {
                    contentDescription = "全${topics.size}ページ中${pager.currentPage + 1}ページ目"
                }
            )
        }

    }
}

@Composable
private fun WelcomeBatteryPreview() {
    val colors = MaterialTheme.colorScheme
    listOf("スマホ" to 82, "ノートPC" to 16).forEach { (label, level) ->
        val low = level < 20
        Surface(
            shape = MaterialTheme.shapes.large,
            color = if (low) colors.errorContainer else colors.surfaceContainerHighest,
            contentColor = if (low) colors.onErrorContainer else colors.onSurface
        ) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.titleMedium)
                        if (low) Text("残量わずか", style = MaterialTheme.typography.labelSmall)
                    }
                    Text("$level%", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                LinearProgressIndicator(
                    progress = { level / 100f },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clearAndSetSemantics {},
                    color = if (low) colors.error else colors.primary,
                    trackColor = if (low) colors.onErrorContainer.copy(alpha = .16f) else colors.surfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WelcomeHistoryPreview() {
    val colors = MaterialTheme.colorScheme
    Text("スマホの残量", style = MaterialTheme.typography.titleMedium)
    Canvas(
        Modifier.fillMaxWidth().height(112.dp).semantics {
            contentDescription = "24時間の表示例。残量が減少し、充電によって回復するグラフ"
        }
    ) {
        repeat(3) { i ->
            val y = size.height * i / 2
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y))
        }
        val line = Path()
        listOf(.1f, .22f, .24f, .45f, .61f, .7f, .28f, .12f, .18f).forEachIndexed { i, y ->
            if (i == 0) line.moveTo(0f, y * size.height)
            else line.lineTo(size.width * i / 8, size.height * y)
        }
        drawPath(line, colors.primary, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("24時間前", style = MaterialTheme.typography.labelMedium)
        Text("現在", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun WelcomePrivacyPreview() {
    val colors = MaterialTheme.colorScheme
    listOf("バッテリー残量", "充電状態", "Wi-Fiの電波強度").forEachIndexed { i, label ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = if (i < 2) colors.primaryContainer else colors.surfaceContainerHighest,
                contentColor = if (i < 2) colors.onPrimaryContainer else colors.onSurfaceVariant
            ) {
                Text(
                    if (i < 2) "送信する" else "送信しない",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
