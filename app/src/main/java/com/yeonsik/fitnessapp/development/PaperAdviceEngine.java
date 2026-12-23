package com.yeonsik.fitnessapp.development;

import com.yeonsik.fitness.shared.feature.development.TrainingEvidenceCard;
import com.yeonsik.fitness.shared.feature.development.TrainingEvidenceRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Android-only safety, nutrition and optional inputs retain their ordering around the shared rules. */
public final class PaperAdviceEngine {
    private static final int MAX_ADVICE = 5;
    private static final TrainingEvidenceRules RULES = TrainingEvidenceRules.INSTANCE;

    private static PaperAdvice fromShared(TrainingEvidenceCard card) {
        return new PaperAdvice(card.getAdviceId(), card.getCategory(), card.getTitleKo(), card.getObservationKo(),
                card.getRecommendationKo(), card.getLimitationKo(), card.getConfidence(),
                PaperAdvice.Status.valueOf(card.getStatus()), card.getEvidenceRefs());
    }

    /** DB를 직접 읽지 않고 정규화 snapshot만 평가한다. */
    public List<PaperAdvice> evaluate(PaperAdviceInput input) {
        if (input == null) return Collections.emptyList();
        List<PaperAdvice> advice = new ArrayList<>();
        if (!input.hasRecentData()) {
            advice.add(fromShared(RULES.insufficient(true)));
            return advice;
        }

        // 통증은 논문 평균효과보다 우선하는 앱 안전 gate이며, 진단이나 운동 허가를 하지 않는다.
        if (Boolean.TRUE.equals(input.painReported)) {
            advice.add(new PaperAdvice(
                    "SAFETY_PAIN_001", "safety", "통증 기록이 있어 일반 조언을 제한합니다",
                    "현재 입력에 통증 보고가 포함되어 있어 평균적인 훈련·회복 효과를 그대로 적용할 수 없습니다.",
                    "통증을 유발하는 동작과 강도를 줄이거나 중단하고, 지속·악화·기능 저하가 있으면 의료 전문가의 평가를 받으세요.",
                    "이 엔진은 통증의 원인, 부상 여부, 운동 가능 여부를 판단하지 않습니다.", "unknown",
                    PaperAdvice.Status.SAFETY_REVIEW, Collections.emptyList()
            ));
            return advice;
        }

        addSleepAdvice(input, advice);
        addProteinAdvice(input, advice);
        addWeightRateAdvice(input, advice);
        addFailureAdvice(input, advice);
        addColdWaterAdvice(input, advice);
        if (advice.isEmpty() && input.goal.isEmpty()) {
            advice.add(fromShared(RULES.missingGoal()));
        }
        return advice.size() <= MAX_ADVICE
                ? Collections.unmodifiableList(advice)
                : Collections.unmodifiableList(new ArrayList<>(advice.subList(0, MAX_ADVICE)));
    }

    private static void addSleepAdvice(PaperAdviceInput input, List<PaperAdvice> advice) {
        TrainingEvidenceCard recovery = RULES.recovery(
                input.sleepHours, input.sleepRecordedDays, input.lowEnergyOrReadinessDays);
        if (recovery != null) advice.add(fromShared(recovery));
    }

    private static void addProteinAdvice(PaperAdviceInput input, List<PaperAdvice> advice) {
        // Recorded dates alone say nothing about nutrient coverage. Missing amounts are a
        // lower bound, so they cannot demonstrate insufficient total intake.
        if (input.proteinEvidence == null
                || input.proteinEvidence.getProteinKnownMealCount() == 0
                || input.proteinEvidence.getProteinMissingMealCount() > 0
                || input.proteinEvidence.getProteinUnknownProvenanceMealCount() > 0
                || input.proteinEvidence.getProteinCompleteDays() < input.proteinWindowDays) return;
        boolean estimated = input.proteinEvidence.getProteinEstimatedMealCount() > 0;
        boolean belowReviewPoint = input.proteinGPerKg != null
                && input.proteinRecordedDays >= input.proteinWindowDays
                && input.resistanceTrainingSessionsPerWeek > 0
                && input.proteinGPerKg < 1.6d;
        boolean relevantGoal = input.hasGoal("hypertrophy") || input.hasGoal("lean_gain")
                || input.hasGoal("recomposition") || input.hasGoal("max_strength");
        if (!belowReviewPoint || !relevantGoal) return;
        advice.add(new PaperAdvice(
                "NUT_PRO_001", "nutrition", "총 단백질 섭취량을 검토할 후보가 있습니다",
                String.format("현재 %s 단백질은 %.2fg/kg/day이며 목표는 %s입니다.",
                        estimated ? "추정값이 포함된" : "기록값 기반", input.proteinGPerKg, input.goal),
                "식단 기록의 누락과 에너지 섭취를 먼저 확인한 뒤 총 단백질을 높일 수 있는지 검토하세요. 보충제만으로 해결한다고 가정하지 않습니다.",
                "1.6g/kg/day는 meta-analysis의 평균적 포화점 추정치에 가깝고 개인의 절대 최소량이나 보장된 목표량이 아닙니다.",
                estimated ? "low" : "high",
                estimated ? PaperAdvice.Status.INFORMATIONAL : PaperAdvice.Status.ACTIONABLE,
                Arrays.asList("08#1", "08#2")
        ));
    }

    private static void addWeightRateAdvice(PaperAdviceInput input, List<PaperAdvice> advice) {
        TrainingEvidenceCard change = RULES.weightRate(input.goal, input.weeklyWeightChangePct, true);
        if (change != null) advice.add(fromShared(change));
    }

    private static void addFailureAdvice(PaperAdviceInput input, List<PaperAdvice> advice) {
        boolean relevantGoal = input.hasGoal("hypertrophy") || input.hasGoal("max_strength");
        if (!relevantGoal || input.failureSetsRatio == null || input.failureSetsRatio <= 0.5d) return;
        advice.add(new PaperAdvice(
                "TRAIN_FAIL_001", "training", "모든 세트를 실패까지 수행하는지 점검하세요",
                String.format("실패 세트 비율이 %.0f%%로 기록되었습니다.", input.failureSetsRatio * 100d),
                "반복 실패를 필수조건으로 보지 말고, 주요 세트의 수행 품질·RIR·다음 세션 회복을 함께 확인하세요.",
                "실패훈련 연구의 효과는 목표·볼륨·훈련경력에 따라 달라지며 특정 비율을 보편적 금지선으로 확정하지 않습니다.",
                "high", PaperAdvice.Status.INFORMATIONAL, Arrays.asList("02#3", "01#3")
        ));
    }

    private static void addColdWaterAdvice(PaperAdviceInput input, List<PaperAdvice> advice) {
        boolean adaptationGoal = input.hasGoal("hypertrophy") || input.hasGoal("lean_gain")
                || input.hasGoal("recomposition");
        if (!adaptationGoal || !Boolean.TRUE.equals(input.coldWaterImmediatelyPostResistance)) return;
        advice.add(new PaperAdvice(
                "REC_COLD_003", "recovery", "근비대 목표에서 운동 직후 냉수욕은 기본값으로 두지 마세요",
                "저항운동 직후 냉수욕이 반복되는 것으로 입력되었습니다.",
                "장기 적응이 목표라면 이를 기본 회복법으로 자동 추천하지 말고, 경기 간 회복·열 스트레스 등 별도 목적과 trade-off를 확인하세요.",
                "특정 protocol의 소규모 연구이며 CWI의 모든 상황·모든 사람에게 장기 저하를 확정하지 않습니다.",
                "moderate", PaperAdvice.Status.INFORMATIONAL, Arrays.asList("09#9", "09#10")
        ));
    }

}
