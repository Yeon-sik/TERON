package com.yeonsik.fitnessapp.exercise

import kotlin.jvm.JvmStatic

/** UI-only grouping. The catalog variant remains the exercise identity. */
enum class UiEquipmentCategory(private val key: String, private val label: String) {
    BODYWEIGHT("bodyweight", "맨몸"),
    FREE_WEIGHT("free_weight", "프리웨이트"),
    MACHINE("machine", "머신"),
    CABLE("cable", "케이블"),
    BAND("band", "밴드"),
    OTHER("other", "기타");

    fun id() = key
    fun labelKo() = label

    companion object {
        @JvmStatic
        fun fromEquipmentVariant(value: String?): UiEquipmentCategory = when (value?.trim()?.lowercase()) {
            "bodyweight", "gymnastic_rings" -> BODYWEIGHT
            "dumbbell", "barbell", "kettlebell", "plate", "trap_bar" -> FREE_WEIGHT
            "machine", "smith_machine" -> MACHINE
            "cable" -> CABLE
            "band" -> BAND
            else -> OTHER
        }
    }
}
