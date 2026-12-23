package com.yeonsik.fitness.shared.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yeonsik.fitness.shared.core.ui.FitnessComposeTokens

enum class SettingsFileAction(val label: String) {
    BACKUP("로컬 백업"), RESTORE("백업 복원"), FLEEK("FLEEK 가져오기"),
    IMPORT("운동 전송 가져오기"), TRANSFER("운동 전송 내보내기"), CSV("CSV 내보내기")
}

@Composable
fun SettingsFileGroups(
    importing: Boolean = false,
    transferring: Boolean = false,
    backupDetail: String = "",
    onAction: (SettingsFileAction) -> Unit
) {
    SettingsExpandableGroup("백업 및 복원", "기록을 파일로 보관하거나 복구") {
        if (backupDetail.isNotBlank()) SettingsSupportingText(backupDetail)
        SettingsAction(SettingsFileAction.BACKUP, onAction)
        SettingsAction(SettingsFileAction.RESTORE, onAction)
    }
    SettingsExpandableGroup("다른 앱 기록 가져오기", "FLEEK · 운동 전송 파일") {
        SettingsAction(SettingsFileAction.FLEEK, onAction, !importing)
        SettingsAction(SettingsFileAction.IMPORT, onAction, !transferring)
    }
    SettingsExpandableGroup("파일 내보내기", "운동 전송 · CSV") {
        SettingsAction(SettingsFileAction.TRANSFER, onAction, !transferring)
        SettingsAction(SettingsFileAction.CSV, onAction)
    }
}

@Composable
fun SettingsAppInformation(appName: String, version: String, includeMeals: Boolean) {
    SettingsExpandableGroup("개인정보 및 앱 정보", "기록 보관 안내 · 버전") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("개인정보·보안", style = MaterialTheme.typography.titleMedium)
            SettingsSupportingText("내 계정의 기록을 관리합니다. 동기화는 직접 실행할 수 있습니다.")
            SettingsSupportingText("비밀번호는 입력 중에도 가려서 표시합니다.")
            SettingsSupportingText("내보낸 파일에는 개인 기록이 포함되니 안전한 곳에 보관하세요.")
        }
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("앱 정보", style = MaterialTheme.typography.titleMedium)
            Text(appName, style = MaterialTheme.typography.bodyMedium)
            SettingsSupportingText("버전 · $version")
            SettingsSupportingText(if (includeMeals) "운동·체중·식단 기록을 로컬 우선으로 관리하는 앱입니다."
                else "운동·체중 기록을 로컬 우선으로 관리하는 앱입니다.")
        }
    }
}

@Composable
private fun SettingsSupportingText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SettingsExpandableGroup(
    title: String,
    summary: String,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FitnessComposeTokens.CARD_RADIUS_DP.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (expanded) "접기" else "펼치기") {
                    expanded = !expanded
                }
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
                .heightIn(min = 64.dp).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                SettingsSupportingText(summary)
            }
            Text(if (expanded) "접기" else "열기", color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge)
        }
        if (expanded) {
            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content
            )
        }
    }
}

@Composable
private fun SettingsAction(action: SettingsFileAction, onClick: (SettingsFileAction) -> Unit, enabled: Boolean = true) {
    OutlinedButton(
        onClick = { onClick(action) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled,
        shape = RoundedCornerShape(FitnessComposeTokens.BUTTON_RADIUS_DP.dp), border = null,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Text(action.label, fontSize = 16.sp, lineHeight = 24.sp)
    }
}
