package com.yeonsik.fitnessapp.feature.development.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.yeonsik.fitnessapp.core.ui.AppCard
import com.yeonsik.fitnessapp.core.ui.AppSpacing
import com.yeonsik.fitnessapp.core.ui.OrbLoadingStatus
import com.yeonsik.fitnessapp.development.PaperAdvice
import com.yeonsik.fitnessapp.development.PaperAdviceAssessment
import com.yeonsik.fitness.shared.feature.development.TrainingEvidenceRules

private val paperAdviceLoadingMessages = listOf(
    "분석 결과를 정리하고 있어요",
    "연결된 논문 근거를 확인하고 있어요",
    "검토할 조언을 구성하고 있어요"
)

@Composable
internal fun PaperAdviceSection(
    state: PaperAdviceUiState,
    ownerId: String
) {
    when (state) {
        PaperAdviceUiState.Idle -> Text("논문 기반 점검을 준비하는 중입니다.")
        is PaperAdviceUiState.Loading -> {
            if (state.ownerId == ownerId) {
                OrbLoadingStatus(paperAdviceLoadingMessages)
            }
        }
        is PaperAdviceUiState.Error -> {
            if (state.ownerId == ownerId) {
                AppCard(Modifier.fillMaxWidth()) {
                    Text(state.message, Modifier.padding(AppSpacing.card))
                }
            }
        }
        is PaperAdviceUiState.Ready -> {
            if (state.ownerId == ownerId) {
                PaperAdviceAssessmentContent(state.assessment)
            }
        }
    }
}

@Composable
private fun PaperAdviceAssessmentContent(assessment: PaperAdviceAssessment) {
    val input = assessment.input
    AppCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(AppSpacing.card),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.small)
        ) {
            Text("Readiness · 검토 후보", fontWeight = FontWeight.Bold)
            Text("기준일 " + input.referenceDate + " · 최근 관찰 " + input.recentDataDays + "일")
            Text("기록된 source가 없는 입력은 추정하지 않고 미기록으로 남깁니다.")
        }
    }

    if (assessment.advice.isEmpty()) {
        Text("현재 입력에서 표시할 검토 후보가 없습니다.")
    }
    assessment.advice.forEach { advice ->
        PaperAdviceCard(advice)
    }
}

@Composable
private fun PaperAdviceCard(advice: PaperAdvice) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(AppSpacing.card),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.small)
        ) {
            Text(advice.titleKo, fontWeight = FontWeight.Bold)
            Text(TrainingEvidenceRules.statusLine(advice.status.name, advice.category, advice.adviceId))
            Text("관찰된 기록", fontWeight = FontWeight.Bold)
            Text(advice.observationKo)
            Text("근거 참조", fontWeight = FontWeight.Bold)
            if (advice.evidenceRefs.isEmpty()) {
                Text("연결된 source ref가 없습니다.")
            } else {
                Text(advice.evidenceRefs.joinToString(", "))
            }
            Text("제한사항", fontWeight = FontWeight.Bold)
            Text(advice.limitationKo)
            Text("질적 신뢰도 · " + TrainingEvidenceRules.confidenceLabel(advice.confidence))
            Text("검토 후보 · 다음 행동", fontWeight = FontWeight.Bold)
            Text(advice.recommendationKo)
        }
    }
}
