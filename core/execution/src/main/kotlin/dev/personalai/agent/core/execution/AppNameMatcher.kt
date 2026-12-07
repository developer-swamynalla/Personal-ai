package dev.personalai.agent.core.execution

/** An installed, launchable app. */
data class InstalledApp(val label: String, val packageName: String)

/** Resolves a spoken/typed app name ("whatsapp", "You Tube") to an installed package. */
class AppNameMatcher {

    sealed interface Result {
        data class Match(val app: InstalledApp) : Result
        data class Ambiguous(val options: List<InstalledApp>) : Result
        data object NoMatch : Result
    }

    fun match(query: String, apps: List<InstalledApp>): Result {
        val q = squash(query)
        if (q.isEmpty()) return Result.NoMatch
        val tiers = listOf<(InstalledApp) -> Boolean>(
            { squash(it.label) == q },
            { squash(it.label).startsWith(q) || q.startsWith(squash(it.label)) && squash(it.label).length >= 4 },
            { squash(it.label).contains(q) && q.length >= 4 },
            { it.packageName.lowercase().split('.').any { seg -> seg == q } },
        )
        for (tier in tiers) {
            val hits = apps.filter(tier).distinctBy { it.packageName }
            when {
                hits.size == 1 -> return Result.Match(hits.single())
                hits.size > 1 -> return Result.Ambiguous(hits.sortedBy { it.label.length }.take(5))
            }
        }
        return Result.NoMatch
    }

    private fun squash(s: String) = ElementResolver.norm(s).replace(Regex("[^\\p{L}\\p{N}]"), "")
}
