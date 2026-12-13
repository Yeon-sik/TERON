package com.yeonsik.fitnessapp.feature.meal.ui

import com.yeonsik.fitnessapp.core.ui.AppTextButton
import com.yeonsik.fitnessapp.core.ui.FitnessNutrientSubgroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.feature.nutrition.model.PriceTraceBrandRow
import com.yeonsik.fitnessapp.feature.nutrition.ui.PriceTraceBrandSearchState
import com.yeonsik.fitnessapp.feature.nutrition.ui.PriceTraceBrandMatchContext
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.yeonsik.fitnessapp.core.ui.AppButton
import com.yeonsik.fitnessapp.core.ui.AppOutlinedButton
import com.yeonsik.fitnessapp.core.ui.AppSpacing
import com.yeonsik.fitnessapp.core.ui.AppTextField
import com.yeonsik.fitnessapp.data.NutritionUnit
import com.yeonsik.fitnessapp.feature.nutrition.model.NutritionRegistrationKind
import com.yeonsik.fitnessapp.feature.nutrition.model.NutritionConsistencyPolicy

@Composable
internal fun ManualFoodEditor(
    draft: ManualFoodDraft,
    onChange: (ManualFoodDraft) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    saving: Boolean,
    error: String?,
    brandSearch: PriceTraceBrandSearchState? = null,
    onSelectBrand: (PriceTraceBrandRow) -> Unit = {},
    onMoreBrands: () -> Unit = {},
    onRetryBrands: () -> Unit = {},
    onSearchProduct: (() -> Unit)? = null
) {
    var unitMenuOpen by remember { mutableStateOf(false) }
    var showOptional by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    if (draft.registrationKind == NutritionRegistrationKind.PRODUCT && onSearchProduct != null) {
        AppOutlinedButton({ focus.clearFocus(); onSearchProduct() }, Modifier.fillMaxWidth(), enabled = !saving) {
            Text("PriceTrace 제품 검색")
        }
    }
    val next = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) })
    val textOptions = KeyboardOptions(imeAction = ImeAction.Next)
    val numberOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("새 ${draft.registrationKind.label} 등록", style = MaterialTheme.typography.titleMedium)
            Text("재료는 조리 전·후 상태를 포함해 등록하고, 제품은 포장지의 1개 용량을 지정합니다.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            NutritionRegistrationKind.entries.forEach { kind ->
                AppOutlinedButton({ onChange(draft.copy(registrationKind = kind)) }, Modifier.weight(1f),
                    enabled = !saving, selected = draft.registrationKind == kind) { Text(kind.label) }
            }
        }
        AppTextField(draft.name, { onChange(draft.copy(name = it)) }, Modifier.fillMaxWidth(),
            label = { Text("식품명") }, enabled = !saving, keyboardOptions = textOptions, keyboardActions = next)
        AppTextField(draft.brand, { onChange(draft.copy(brand = it)) }, Modifier.fillMaxWidth().testTag("meal-manual-brand"),
            label = { Text("브랜드 (선택)") }, enabled = !saving, keyboardOptions = textOptions, keyboardActions = next)
        if (draft.registrationKind == NutritionRegistrationKind.PRODUCT) {
            draft.priceTraceBrand?.let {
                Text("PriceTrace 연결됨 · ${it.canonicalName}", style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("meal-manual-brand-selected"))
            }
            brandSearch?.let { search ->
                if (search.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                search.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    AppTextButton(onRetryBrands, enabled = !saving) { Text("브랜드 다시 검색") }
                }
                if (search.searched && !search.loading && search.error == null && search.rows.isEmpty()) {
                    Text("검색 결과가 없습니다. 입력한 브랜드로 등록할 수 있습니다.", style = MaterialTheme.typography.bodyMedium)
                }
                Column(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState())
                    .testTag("meal-manual-brand-results"), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    search.rows.forEach { row ->
                        AppOutlinedButton({ focus.clearFocus(); onSelectBrand(row) }, Modifier.fillMaxWidth(), enabled = !saving && !search.loading) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(row.selection.canonicalName, style = MaterialTheme.typography.titleMedium)
                                PriceTraceBrandMatchContext(row)
                            }
                        }
                    }
                    if (search.hasMore) AppTextButton(onMoreBrands, enabled = !saving && !search.loading) { Text("브랜드 더 보기") }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            AppTextField(draft.basisAmount, { onChange(draft.copy(basisAmount = it)) }, Modifier.weight(1f),
                label = { Text("기준량") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
            Box {
                AppOutlinedButton(onClick = { unitMenuOpen = true }, enabled = !saving) {
                    Text("단위 · ${mealQuantityUnitLabel(draft.basisUnit)}")
                }
                DropdownMenu(expanded = unitMenuOpen, onDismissRequest = { unitMenuOpen = false }) {
                    NutritionUnit.options().forEach { unit ->
                        DropdownMenuItem(text = { Text(mealQuantityUnitLabel(unit)) }, onClick = {
                            unitMenuOpen = false
                            onChange(draft.copy(basisUnit = unit, packageUnit = unit))
                        })
                    }
                }
            }
        }
        if (draft.registrationKind == NutritionRegistrationKind.PRODUCT) {
            AppTextField(draft.packageAmount, { onChange(draft.copy(packageAmount = it, packageUnit = draft.basisUnit)) },
                Modifier.fillMaxWidth(), label = { Text("제품 1개 용량 · ${mealQuantityUnitLabel(draft.basisUnit)}") },
                enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
            Text("영양 기준량과 같은 단위로 입력하세요. 한 개 먹기 또는 직접 g·ml 입력이 가능해집니다.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("${draft.basisAmount.ifBlank { "?" }} ${mealQuantityUnitLabel(draft.basisUnit)} 기준 영양정보",
            style = MaterialTheme.typography.bodyMedium)
        Text(NutritionConsistencyPolicy.LABEL_GUIDANCE, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        AppTextField(draft.calories, { onChange(draft.copy(calories = it)) }, Modifier.fillMaxWidth(),
            label = { Text("칼로리 kcal") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
        AppOutlinedButton(onClick = { showOptional = !showOptional }, modifier = Modifier.fillMaxWidth(), enabled = !saving) {
            Text(if (showOptional) "추가 영양정보 접기" else "나트륨·당류·포화지방·트랜스지방 입력 (선택)")
        }
        if (showOptional) {
            Text("모르는 값은 비워 두세요. 0인 경우에는 0을 입력하세요.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AppTextField(draft.carbs, { onChange(draft.copy(carbs = it)) }, Modifier.fillMaxWidth(),
            label = { Text("탄수화물 (총) g") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
        if (showOptional) {
            FitnessNutrientSubgroup("탄수화물", Modifier.fillMaxWidth()) {
                AppTextField(draft.sugars, { onChange(draft.copy(sugars = it)) }, Modifier.fillMaxWidth(),
                    label = { Text("당류 g (선택)") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
            }
        }
        AppTextField(draft.protein, { onChange(draft.copy(protein = it)) }, Modifier.fillMaxWidth(),
            label = { Text("단백질 g") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
        AppTextField(draft.fat, { onChange(draft.copy(fat = it)) }, Modifier.fillMaxWidth(),
            label = { Text("지방 (총) g") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
        if (showOptional) {
            FitnessNutrientSubgroup("지방", Modifier.fillMaxWidth()) {
                AppTextField(draft.saturatedFat, { onChange(draft.copy(saturatedFat = it)) }, Modifier.fillMaxWidth(),
                    label = { Text("포화지방 g (선택)") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
                AppTextField(draft.transFat, { onChange(draft.copy(transFat = it)) }, Modifier.fillMaxWidth(),
                    label = { Text("트랜스지방 g (선택)") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
            }
            AppTextField(draft.sodium, { onChange(draft.copy(sodium = it)) }, Modifier.fillMaxWidth(),
                label = { Text("나트륨 mg (선택)") }, enabled = !saving, keyboardOptions = numberOptions, keyboardActions = next)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
            AppOutlinedButton(onClick = onClose, modifier = Modifier.weight(1f), enabled = !saving) { Text("닫기") }
            AppButton(onClick = onSave, modifier = Modifier.weight(1f), enabled = !saving) {
                Text(if (saving) "등록 중" else "내 식품으로 등록")
            }
        }
    }
}

internal fun mealQuantityUnitLabel(unit: String): String = when (unit) {
    NutritionUnit.SERVING -> "회분"
    "portion" -> "인분"
    "pack" -> "팩"
    else -> unit
}
