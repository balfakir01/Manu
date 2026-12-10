package com.manu.dataguard.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Plain-text summary of the last 7 days: for every app, the trackers it contacted and its other
 * destinations, with server countries. Made for copying into a message or a chat for review.
 * Contains app names and server names only — no personal data or page contents.
 */
object Report {

    private const val OTHER_DESTINATIONS_PER_APP = 25

    fun build(ctx: Context): String {
        val store = EventStore.get(ctx)
        val rules = Rules.get(ctx)
        val home = Geo.homeCountry(ctx)
        val apps = store.apps()
        val sb = StringBuilder()

        sb.appendLine("DATA GUARD REPORT — ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())}")
        sb.appendLine("Covers the last 7 days. Phone's country: ${home ?: "unknown"}.")
        sb.appendLine("Block-all-trackers switch: ${if (rules.blockTrackers) "ON" else "off"}.")
        sb.appendLine(
            "${apps.size} apps · ${apps.sumOf { it.lookups }} lookups · " +
                "${apps.sumOf { it.trackerDomains }} tracker destinations · ${apps.sumOf { it.blocked }} blocked lookups"
        )
        sb.appendLine("Format: domain — owner · kind · times contacted · server country · [blocked count]")
        sb.appendLine()

        // Apps with the most tracker destinations first.
        for (a in apps.sortedWith(compareByDescending<AppSummary> { it.trackerDomains }.thenByDescending { it.lookups })) {
            val domains = store.domainsFor(a.pkg)
            val trackers = domains.filter { it.tracker != null }.sortedByDescending { it.lookups }
            val others = domains.filter { it.tracker == null }.sortedByDescending { it.lookups }

            sb.append("=== ${a.label} (${a.pkg}) — ${a.lookups} lookups, ${a.domains} destinations, ${trackers.size} trackers")
            if (rules.isAppBlocked(a.pkg)) sb.append(" — ALL INTERNET BLOCKED")
            sb.appendLine()
            if (trackers.isNotEmpty()) {
                sb.appendLine("Trackers:")
                for (d in trackers) sb.appendLine("  " + line(d, d.tracker))
            }
            if (others.isNotEmpty()) {
                sb.appendLine("Other destinations:")
                for (d in others.take(OTHER_DESTINATIONS_PER_APP)) sb.appendLine("  " + line(d, null))
                if (others.size > OTHER_DESTINATIONS_PER_APP) {
                    sb.appendLine("  … and ${others.size - OTHER_DESTINATIONS_PER_APP} more")
                }
            }
            sb.appendLine()
        }

        val countries = store.countries()
        if (countries.isNotEmpty()) {
            sb.appendLine("=== Server countries (all apps)")
            for (c in countries) {
                sb.appendLine("  ${c.country} ${Geo.countryName(c.country)}: ${c.lookups} lookups, ${c.domains} servers, ${c.apps} apps, ${c.trackerDomains} trackers")
            }
        }
        if (apps.isEmpty()) sb.appendLine("Nothing recorded yet — leave watching on and use your apps for a while.")
        return sb.toString()
    }

    private fun line(d: DomainSummary, tracker: String?): String = buildString {
        append(d.domain)
        if (tracker != null) append(" — ").append(tracker)
        append(" · ${d.lookups}x")
        append(" · ${d.country ?: "?"}")
        if (d.blocked > 0) append(" · [blocked ${d.blocked}]")
    }
}
