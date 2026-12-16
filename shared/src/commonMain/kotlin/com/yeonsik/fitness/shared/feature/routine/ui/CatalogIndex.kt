package com.yeonsik.fitness.shared.feature.routine.ui

/** Search metadata stays out of saved routines. Only choice IDs cross the save boundary. */
data class CatalogGroup(
    val id: String,
    val name: String,
    val choices: List<CatalogChoice>,
    val score: Int,
    val lastPerformedAt: String?,
    val sortName: String
)

private val spaces = Regex("\\s+")
internal fun normalizedName(value: String) = value.trim().lowercase().replace(spaces, " ")
private fun String.compact() = replace(" ", "").replace("-", "").replace("_", "")

private class SearchTerm(val normalized: String) {
    val compact = normalized.compact()

    fun score(query: SearchTerm): Int = when {
        normalized == query.normalized || compact == query.compact -> 4
        normalized.startsWith(query.normalized) || compact.startsWith(query.compact) -> 3
        query.normalized in normalized || query.compact in compact -> 2
        else -> 0
    }
}

private fun terms(names: List<String>) = names.map(::normalizedName)
    .filter(String::isNotEmpty).distinct().map(::SearchTerm)

private class IndexedChoice(val item: CatalogChoice) {
    val names = terms(item.aliases + item.exactAliases + item.name + item.englishName)
}

private class IndexedFamily(val members: List<IndexedChoice>) {
    private val first = members.first().item
    val name = first.familyName.ifBlank { first.familyEnglishName.ifBlank { first.name } }
    val names = terms(listOf(first.familyName, first.familyEnglishName))
}

/** Both hosts group only the variants that survive the current search and filters. */
class CatalogIndex(catalog: List<CatalogChoice>) {
    private val families = catalog.distinctBy { it.id }.map(::IndexedChoice)
        .groupBy { it.item.familyId }.mapValues { IndexedFamily(it.value) }

    // A unique exact alias outranks substring hits. Ambiguous aliases must not pick an arbitrary ID.
    private val exactIds = buildMap<String, String?> {
        val explicit = mutableMapOf<String, String?>()
        for (family in families.values) for (choice in family.members) {
            val id = choice.item.id
            for (term in choice.names) {
                val key = term.normalized
                put(key, if (key in this && get(key) != id) null else id)
            }
            for (alias in choice.item.exactAliases) {
                val key = normalizedName(alias)
                explicit[key] = if (key in explicit && explicit[key] != id) null else id
            }
        }
        putAll(explicit)
    }

    fun search(filters: CatalogFilters, recent: Map<String, String> = emptyMap()): List<CatalogGroup> =
        search(filters, recent, sortByRecent = true)

    fun search(filters: CatalogFilters, recent: Map<String, String>, sortByRecent: Boolean): List<CatalogGroup> {
        val query = normalizedName(filters.query).takeIf(String::isNotEmpty)?.let(::SearchTerm)
        val exact = query?.let { exactIds[it.normalized] }
        return families.mapNotNull { (id, family) ->
            val eligible = family.members.filter { choice ->
                (exact == null || choice.item.id == exact) && filters.accepts(choice.item)
            }
            if (eligible.isEmpty()) return@mapNotNull null
            val matches = eligible.mapNotNull { choice ->
                val score = if (query == null) 0 else choice.names.maxOfOrNull { it.score(query) } ?: 0
                if (query != null && score == 0) null else choice.item to score
            }.ifEmpty {
                // A family name is a fallback, never a reason to add back excluded variants.
                if (query == null || exact != null || family.names.none { it.score(query) > 0 }) {
                    return@mapNotNull null
                }
                eligible.map { it.item to 1 }
            }
            val ordered = matches.sortedWith(compareByDescending<Pair<CatalogChoice, Int>> { it.second }
                .thenBy { it.first.name.lowercase() })
            val latest = family.members.mapNotNull { recent[it.item.id] }.maxOrNull()
            val sortName = ordered.minBy { it.first.name.lowercase() }.first.name
            CatalogGroup(id, family.name, ordered.map { it.first }, ordered.first().second, latest, sortName)
        }.sortedWith(compareByDescending<CatalogGroup> { it.score }
            .thenByDescending { if (sortByRecent) it.lastPerformedAt else null }
            .thenBy { it.sortName.lowercase() }
            .thenBy { it.name.lowercase() })
    }
}
