package com.yeonsik.fitness.shared.feature.workout.model

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState

/** The field order and units in the strength editor are part of its recording contract. */
enum class StrengthRecordType(val id: String, val label: String) {
    WEIGHT_REPS("weight_reps", "중량 · 반복"),
    REPS_ONLY("reps_only", "반복"),
    TIME("time", "시간"),
    WEIGHT_TIME("weight_time", "중량 · 시간"),
    ASSISTED("assisted_weight_reps", "보조 중량 · 반복"),
    ADDED("bodyweight_added_weight_reps", "체중 + 추가 중량 · 반복");

    val timed get() = this == TIME || this == WEIGHT_TIME
    val hasMassColumn get() = this != REPS_ONLY && this != TIME
    val manualLoadChoices get() = when (this) {
        ADDED -> listOf(LoadState.BODYWEIGHT, LoadState.ADDED_WEIGHT)
        ASSISTED -> listOf(LoadState.ASSISTED, LoadState.BAND_ASSISTED)
        else -> emptyList()
    }

    companion object {
        val options: List<StrengthRecordType> get() = entries
        fun fromId(id: String?): StrengthRecordType =
            entries.firstOrNull { it.id == id } ?: WEIGHT_REPS
    }
}

val LoadState.displayNameKo: String get() = when (this) {
    LoadState.BODYWEIGHT -> "체중"
    LoadState.EXTERNAL_LOAD -> "외부 중량"
    LoadState.ADDED_WEIGHT -> "추가 중량"
    LoadState.ASSISTED -> "보조"
    LoadState.BAND_ASSISTED -> "밴드 보조"
    LoadState.BAND_RESISTED -> "밴드 저항"
}

object StrengthSetRules {
    fun read(
        type: StrengthRecordType, state: LoadState?, load: String, reps: String, duration: String,
        rir: String, unit: MassUnit, originalText: String, originalLoad: Double?, originalKg: Double?,
        completed: Boolean
    ): WorkoutSetInput? {
        val hasMass = type.hasMassColumn && state != LoadState.BODYWEIGHT
        val ordinary = OrdinarySetRules.read(if (hasMass) load else "", if (type.timed) "" else reps,
            if (type.timed) "" else rir, unit, originalText, originalLoad, originalKg) ?: return null
        val seconds = if (type.timed && duration.isNotBlank()) {
            duration.trim().toIntOrNull()?.takeIf { it >= 0 } ?: return null
        } else null
        val effective = state ?: when (type) {
            StrengthRecordType.ASSISTED -> LoadState.ASSISTED
            StrengthRecordType.ADDED -> if ((ordinary.weightKg ?: 0.0) > 0.0) LoadState.ADDED_WEIGHT else LoadState.BODYWEIGHT
            StrengthRecordType.WEIGHT_REPS -> LoadState.EXTERNAL_LOAD
            else -> null
        }
        val assistance = effective == LoadState.ASSISTED || effective == LoadState.BAND_ASSISTED
        val added = effective == LoadState.ADDED_WEIGHT
        return WorkoutSetInput(ordinary.weightKg.takeUnless { assistance || added }, ordinary.reps, seconds,
            null, ordinary.weightKg.takeIf { assistance }, ordinary.weightKg.takeIf { added }, ordinary.rir,
            null, completed, effective, ordinary.inputLoad, unit.takeIf { ordinary.inputLoad != null })
    }

    /** The stored load is per side/implement. Apply its multipliers only to derived volume. */
    fun volume(recordType: String, state: LoadState?, weightKg: Double, addedKg: Double,
               reps: Int, laterality: String?, implementMultiplier: Int): Double {
        val type = StrengthRecordType.fromId(recordType)
        if (type != StrengthRecordType.WEIGHT_REPS && type != StrengthRecordType.ADDED &&
            !(type == StrengthRecordType.ASSISTED && state == LoadState.ADDED_WEIGHT)) return 0.0
        val effective = state ?: when {
            type == StrengthRecordType.ADDED && addedKg > 0 -> LoadState.ADDED_WEIGHT
            type == StrengthRecordType.WEIGHT_REPS -> LoadState.EXTERNAL_LOAD
            else -> LoadState.BODYWEIGHT
        }
        val load = when (effective) {
            LoadState.EXTERNAL_LOAD -> weightKg
            LoadState.ADDED_WEIGHT -> addedKg
            else -> return 0.0
        }
        if (reps <= 0 || !load.isFinite() || load < 0.0) return 0.0
        val sides = if (laterality?.trim().equals("unilateral", ignoreCase = true)) 2 else 1
        return load * reps * sides * implementMultiplier.coerceAtLeast(1)
    }
}
