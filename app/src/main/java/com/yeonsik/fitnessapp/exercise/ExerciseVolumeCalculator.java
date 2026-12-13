package com.yeonsik.fitnessapp.exercise;

import com.yeonsik.fitness.shared.feature.exercise.model.*;

import com.yeonsik.fitnessapp.data.FitnessRecordContract;
import com.yeonsik.fitness.shared.feature.workout.model.StrengthSetRules;

import java.util.Locale;

/**
 * Central load-accounting contract for anaerobic exercise volume.
 *
 * <p>The entered load remains the user's per-implement/per-side value. Side and implement
 * multipliers are applied only to the derived volume value.</p>
 */
public final class ExerciseVolumeCalculator {
    public static final int DEFAULT_IMPLEMENT_MULTIPLIER = 1;

    private ExerciseVolumeCalculator() {
    }

    public static double calculate(
            String recordType,
            LoadState loadState,
            double weightKg,
            double addedWeightKg,
            int reps,
            String laterality,
            int implementMultiplier
    ) {
        return StrengthSetRules.INSTANCE.volume(FitnessRecordContract.normalizeRecordType(recordType),
                loadState, weightKg, addedWeightKg, reps, laterality, implementMultiplier);
    }

    public static int sideMultiplier(String laterality) {
        return "unilateral".equals(normalize(laterality)) ? 2 : 1;
    }

    public static int normalizeImplementMultiplier(int implementMultiplier) {
        return implementMultiplier > 0 ? implementMultiplier : DEFAULT_IMPLEMENT_MULTIPLIER;
    }

    public static int totalMultiplier(String laterality, int implementMultiplier) {
        return sideMultiplier(laterality) * normalizeImplementMultiplier(implementMultiplier);
    }

    public static String formulaLabel(String laterality, int implementMultiplier) {
        int multiplier = totalMultiplier(laterality, implementMultiplier);
        return multiplier == 1
                ? "중량 × 횟수"
                : "중량 × 횟수 × " + multiplier;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
