package io.github.gloriouslegacy.ytdownloader.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gloriouslegacy.ytdownloader.R
import io.github.gloriouslegacy.ytdownloader.rules.QueueInput
import io.github.gloriouslegacy.ytdownloader.ui.Texts

/** 받는 중 항목(F17): 제목, 큰 퍼센트와 속도·남은 시간, 진행 바, 단계·포맷·`2/5`, [건너뛰기]. */
@Composable
fun RunningItem(
    row: QueueRowUi,
    progress: RowProgress,
    onAction: (MainAction) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("queue-row-running")) {
        Text(
            row.title,
            maxLines = TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge,
        )
        ProgressNumbers(progress)
        ProgressBar(progress.fraction)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (progress.percent != null) MetaText(stringResource(Texts.stage(progress.stage)), Modifier.testTag("row-stage"))
                FormatTag(row.format)
                progress.count?.let { MetaText(it, Modifier.testTag("row-playlist-count")) }
            }
            CommandButton("btn-row-skip", R.string.queue_skip, QueueInput.Skip(row.id), onAction)
        }
    }
}

/** 퍼센트가 없으면(시작 전·변환 중) 그 자리에 단계 글자를 같은 줄 높이로 넣어 아래 목록이 움직이지 않게 한다. */
@Composable
private fun ProgressNumbers(progress: RowProgress) {
    val rate = listOfNotNull(progress.speed, progress.eta?.let { stringResource(R.string.queue_eta, it) })
    // 기본 줄 높이(64)는 퍼센트 글꼴의 실제 높이(67)보다 작아 단계 글자와 높이가 달라진다.
    val big =
        MaterialTheme.typography.displayLarge
            .tabular()
            .copy(lineHeight = 72.sp)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.Bottom) {
        Text(
            progress.percent ?: stringResource(Texts.stage(progress.stage)),
            Modifier.testTag(if (progress.percent != null) "row-progress-percent" else "row-stage"),
            color = MaterialTheme.colorScheme.primary,
            style = if (progress.percent != null) big else big.copy(fontSize = MaterialTheme.typography.headlineMedium.fontSize),
        )
        Column(Modifier.weight(1f).testTag("row-progress-text"), horizontalAlignment = Alignment.End) {
            rate.forEach { Text(it, style = MaterialTheme.typography.bodyLarge.tabular()) }
        }
    }
}

/** fraction 이 null 이면 불확정. 값이 바뀔 때마다 TalkBack 이 읽지 않게 진행 바 시맨틱은 지우고, 값은 퍼센트 글자로만 읽힌다. */
@Composable
private fun ProgressBar(fraction: Float?) {
    val modifier =
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(8.dp)
            .clearAndSetSemantics { testTag = "row-progress-bar" }
    if (fraction == null) LinearProgressIndicator(modifier) else LinearProgressIndicator({ fraction }, modifier)
}

private fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")
