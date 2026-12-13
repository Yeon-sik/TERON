package com.yeonsik.fitness.shared.feature.workout.model

/** Only relationships and completion flags travel through this model. Storage owns the load and units. */
data class WorkoutStructureRow(val id: String, val typeId: String?, val parentId: String?, val completed: Boolean) {
    val type: WorkoutSetType get() = WorkoutSetType.fromId(typeId)
}

data class WorkoutStructureMember(
    val id: String, val name: String, val groupId: String?, val groupTypeId: String?, val rows: List<WorkoutStructureRow>
)

object WorkoutStructureEdits {
    const val DEFAULT_REST_SECONDS = 90

    fun restDuration(seconds: Int?): Int = seconds?.takeIf { it >= 0 } ?: DEFAULT_REST_SECONDS

    fun validNote(text: String): String? = text.takeIf { it.length <= WORKOUT_NOTE_MAX_LENGTH }?.trim()

    fun changeType(rows: List<WorkoutStructureRow>, id: String, type: WorkoutSetType): List<WorkoutStructureRow>? {
        if (rows.none { it.id == id && it.parentId == null }) return null
        return rows.map { row -> when {
            row.id == id -> row.copy(typeId = type.id)
            row.parentId == id && type != WorkoutSetType.DROP -> row.copy(typeId = null, parentId = null)
            else -> row
        } }
    }

    fun addDrop(rows: List<WorkoutStructureRow>, sourceId: String, newId: String): List<WorkoutStructureRow>? {
        val source = rows.find { it.id == sourceId } ?: return null
        if (source.type == WorkoutSetType.WARMUP || rows.any { it.id == newId }) return null
        val root = source.parentId ?: source.id
        if (rows.none { it.id == root && it.parentId == null && it.type != WorkoutSetType.WARMUP }) return null
        val insertion = rows.indexOfLast { it.id == root || it.parentId == root } + 1
        return rows.map { if (it.id == root) it.copy(typeId = WorkoutSetType.DROP.id) else it }.toMutableList().apply {
            add(insertion, WorkoutStructureRow(newId, WorkoutSetType.DROP.id, root, false))
        }
    }

    fun remove(rows: List<WorkoutStructureRow>, id: String): List<WorkoutStructureRow>? {
        val index = rows.indexOfFirst { it.id == id }
        if (!OrdinarySetRules.canRemove(rows.size, index + 1L, index == 0)) return null
        val promoted = rows.firstOrNull { it.parentId == id }?.id
        return rows.filterNot { it.id == id }.map { row ->
            if (row.parentId == id) row.copy(parentId = promoted?.takeUnless { it == row.id }) else row
        }
    }

    /** Merging groups preserves order. Unlinking dissolves a single remaining member. */
    fun link(members: List<WorkoutStructureMember>, id: String, partnerId: String?, type: WorkoutExerciseGroupType,
             newGroupId: String): List<WorkoutStructureMember>? {
        val active = members.firstOrNull { it.id == id } ?: return null
        val old = active.groupId
        if (partnerId == null) {
            val dissolve = old != null && members.count { it.groupId == old && it.id != id } < 2
            return members.map { if (it.id == id || (dissolve && it.groupId == old))
                it.copy(groupId = null, groupTypeId = null) else it }
        }
        if (id == partnerId) return null
        val partner = members.firstOrNull { it.id == partnerId } ?: return null
        val merged = partner.groupId ?: old ?: newGroupId
        return members.map { if (it.id == id || it.id == partnerId || (old != null && it.groupId == old) ||
            (partner.groupId != null && it.groupId == partner.groupId)) it.copy(groupId = merged, groupTypeId = type.id) else it }
    }

    fun advance(members: List<WorkoutStructureMember>, activeId: String, completedId: String): WorkoutSetAdvance {
        val active = members.firstOrNull { it.id == activeId } ?: return WorkoutSetAdvance()
        val completed = active.rows.firstOrNull { it.id == completedId } ?: return WorkoutSetAdvance()
        val root = completed.parentId?.let { p -> active.rows.find { it.id == p && it.parentId == null } } ?: completed
        if (active.rows.any { it.id != completedId && !it.completed &&
                (it.id == root.id || (root.parentId == null && it.parentId == root.id)) }) return WorkoutSetAdvance(startRest = false)
        if (completed.type == WorkoutSetType.WARMUP || active.groupId == null) return WorkoutSetAdvance()
        val group = members.filter { it.groupId == active.groupId }
        if (group.size < 2) return WorkoutSetAdvance()
        val index = group.indexOfFirst { it.id == activeId }
        fun unfinished(member: WorkoutStructureMember) = member.rows.any {
            !it.completed && it.type != WorkoutSetType.WARMUP && it.id != completedId
        }
        val next = group.drop(index + 1).firstOrNull(::unfinished)
        if (next != null) return WorkoutSetAdvance(next.id, startRest = false)
        return WorkoutSetAdvance(group.take(index + 1).firstOrNull(::unfinished)?.id, startRest = true)
    }
}
