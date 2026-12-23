package com.yeonsik.fitness.shared.feature.information

import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.body.data.IosBodyMetricsRepository

object InformationWeightWriter {
    @Throws(Exception::class)
    fun insert(nativeId: String, values: Map<String, String>, retry: Boolean) {
        val checked = ActivityInformation.preview("weight", values).values
        IosBodyMetricsRepository().insertReviewedWeight(
            AccountScope("ios-local"), nativeId, checked.getValue("date"), checked.getValue("weight_kg").toDouble(),
            checked["memo"].orEmpty(), retry
        )
    }
}
