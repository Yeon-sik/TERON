package com.yeonsik.fitnessapp.feature.home.ui

/** Results are checked again on the main thread, including already queued publications. */
internal class HomeActivityRequestGate {
    private var nextToken = 0L
    @Volatile private var active: Pair<Long, HomeActivityRequestIdentity>? = null

    @Synchronized fun begin(identity: HomeActivityRequestIdentity): Long {
        val token = ++nextToken
        active = token to identity
        return token
    }

    @Synchronized fun invalidate() { active = null }
    fun accepts(token: Long, identity: HomeActivityRequestIdentity) = active == (token to identity)
}
