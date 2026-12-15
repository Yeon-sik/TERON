package com.yeonsik.fitnessapp.exercise;

import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart;
import com.yeonsik.fitness.shared.feature.routine.ui.CatalogChoice;
import com.yeonsik.fitness.shared.feature.routine.ui.CatalogFilters;
import com.yeonsik.fitness.shared.feature.routine.ui.CatalogGroup;
import com.yeonsik.fitness.shared.feature.routine.ui.CatalogIndex;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Family-first search projection for the runtime exercise picker. */
public final class RuntimeExercisePicker {
    private final RuntimeExerciseCatalog catalog;
    private final CatalogIndex index;

    public RuntimeExercisePicker(RuntimeExerciseCatalog catalog) {
        this.catalog = catalog == null ? RuntimeExerciseCatalog.empty() : catalog;
        List<CatalogChoice> choices = new ArrayList<>();
        for (RuntimeExerciseFamily family : this.catalog.families) {
            for (RuntimeExercisePreset preset : family.presets) {
                List<String> exact = new ArrayList<>();
                for (String alias : preset.searchAliases) {
                    if (this.catalog.isExplicitSearchAlias(alias, preset.presetId)) exact.add(alias);
                }
                choices.add(new CatalogChoice(
                        preset.presetId, preset.displayName(), preset.displayName(), text(preset.nameEn),
                        text(family.defaultUiPart), text(preset.primarySubPart), text(preset.primarySubPartNameKo),
                        text(preset.equipmentVariantId), family.familyId, text(family.nameKo), text(family.nameEn),
                        preset.searchAliases, exact));
            }
        }
        index = new CatalogIndex(choices);
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    public List<FamilyResult> search(String query) {
        return search(Filter.forQuery(query));
    }

    public List<FamilyResult> search(Filter filter) {
        Filter applied = filter == null ? Filter.empty() : filter;
        CatalogFilters filters = new CatalogFilters(applied.query, applied.bodyPart,
                applied.primarySubPart, applied.equipmentCategory);
        List<FamilyResult> results = new ArrayList<>();
        for (CatalogGroup group : index.search(filters, applied.lastPerformedAtByPreset, applied.sortOrder == SortOrder.RECENT)) {
            List<RuntimeExercisePreset> presets = new ArrayList<>();
            for (CatalogChoice choice : group.getChoices()) {
                presets.add(catalog.preset(choice.getId()));
            }
            results.add(new FamilyResult(catalog.family(group.getId()), Collections.unmodifiableList(presets),
                    group.getScore(), group.getLastPerformedAt(), group.getSortName()));
        }
        return Collections.unmodifiableList(results);
    }

    public List<RuntimeExercisePreset> presetsForFamily(String familyId, String query) {
        for (FamilyResult result : search(query)) {
            if (result.family.familyId.equals(familyId)) {
                return result.presets;
            }
        }
        return Collections.emptyList();
    }

    /** A one-preset family can be selected without opening a variant dialog. */
    public RuntimeExercisePreset directPresetForFamily(String familyId, String query) {
        List<RuntimeExercisePreset> presets = presetsForFamily(familyId, query);
        return presets.size() == 1 ? presets.get(0) : null;
    }

    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    public static String compactKey(String value) {
        return normalize(value).replace(" ", "").replace("-", "").replace("_", "");
    }

    public enum SortOrder {
        RECENT,
        NAME
    }

    public static final class Filter {
        public final String query;
        public final BodyPart bodyPart;
        public final String primarySubPart;
        public final UiEquipmentCategory equipmentCategory;
        public final SortOrder sortOrder;
        public final Map<String, String> lastPerformedAtByPreset;

        public Filter(
                String query,
                BodyPart bodyPart,
                String primarySubPart,
                UiEquipmentCategory equipmentCategory,
                SortOrder sortOrder,
                Map<String, String> lastPerformedAtByPreset
        ) {
            this.query = query == null ? "" : query;
            this.bodyPart = bodyPart;
            this.primarySubPart = primarySubPart;
            this.equipmentCategory = equipmentCategory;
            this.sortOrder = sortOrder == null ? SortOrder.RECENT : sortOrder;
            this.lastPerformedAtByPreset = lastPerformedAtByPreset == null
                    ? Collections.emptyMap() : lastPerformedAtByPreset;
        }

        public static Filter empty() {
            return new Filter("", null, null, null, SortOrder.RECENT,
                    Collections.emptyMap());
        }

        public static Filter forQuery(String query) {
            return new Filter(query, null, null, null, SortOrder.RECENT,
                    Collections.emptyMap());
        }
    }

    public static final class FamilyResult {
        public final RuntimeExerciseFamily family;
        public final List<RuntimeExercisePreset> presets;
        public final int matchScore;
        public final String lastPerformedAt;
        public final String sortName;

        private FamilyResult(
                RuntimeExerciseFamily family,
                List<RuntimeExercisePreset> presets,
                int matchScore,
                String lastPerformedAt,
                String sortName
        ) {
            this.family = family;
            this.presets = presets;
            this.matchScore = matchScore;
            this.lastPerformedAt = lastPerformedAt;
            this.sortName = sortName;
        }

    }
}
