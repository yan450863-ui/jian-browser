package com.cookiejarapps.android.smartcookieweb.history

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import mozilla.components.concept.storage.VisitInfo

internal sealed interface HistoryRow {
    data class Site(val host: String, val latest: VisitInfo, val count: Int, val expanded: Boolean, val preview: Boolean, val zone: ZoneId) : HistoryRow
    data class Day(val date: LocalDate, val label: DayLabel) : HistoryRow
    data class Entry(val visit: VisitInfo, val zone: ZoneId, val preview: Boolean = false) : HistoryRow

    enum class DayLabel { TODAY, YESTERDAY, DATE }
}

internal class HistorySearchQuery(val text: String) {
    private val terms = text.split(Whitespace).filter(String::isNotEmpty)
    val isEmpty get() = terms.isEmpty()

    fun matches(visit: VisitInfo): Boolean = terms.all { term ->
        visit.title?.contains(term, ignoreCase = true) == true || visit.url.contains(term, ignoreCase = true)
    }

    private companion object {
        val Whitespace = Regex("[\\s\\p{Z}]+")
    }
}

internal fun buildHistoryRows(visits: List<VisitInfo>, filter: HistorySearchQuery, now: ZonedDateTime): List<HistoryRow> {
    val today = now.toLocalDate()
    val yesterday = today.minusDays(1)
    var previousDay: LocalDate? = null
    return buildList {
        for (visit in visits) {
            if (!filter.matches(visit)) continue

            val day = Instant.ofEpochMilli(visit.visitTime).atZone(now.zone).toLocalDate()
            if (day != previousDay) {
                val label = when (day) {
                    today -> HistoryRow.DayLabel.TODAY
                    yesterday -> HistoryRow.DayLabel.YESTERDAY
                    else -> HistoryRow.DayLabel.DATE
                }
                add(HistoryRow.Day(day, label))
                previousDay = day
            }
            add(HistoryRow.Entry(visit, now.zone))
        }
    }
}

// Input is newest first. Linked grouping keeps the last visited website at the top across dates.
internal fun buildSiteRows(visits: List<VisitInfo>, filter: HistorySearchQuery, now: ZonedDateTime,
                           expanded: String?, preview: Boolean): List<HistoryRow> {
    val groups = visits.asSequence().filter(filter::matches).groupBy { visit ->
        runCatching { java.net.URI(visit.url).host?.lowercase()?.removePrefix("www.") }.getOrNull() ?: visit.url
    }
    val latest = groups.values.map { it.first() }
    val byUrl = groups.entries.associateBy { it.value.first().url }
    return buildList {
        for (row in buildHistoryRows(latest,HistorySearchQuery(""),now)) {
            if (row !is HistoryRow.Entry) { add(row); continue }
            val (host, pages) = byUrl.getValue(row.visit.url)
            val open = host == expanded && pages.size > 1
            add(HistoryRow.Site(host,row.visit,pages.size,open,preview,now.zone))
            if (open) for (index in 1 until pages.size) add(HistoryRow.Entry(pages[index],now.zone,preview))
        }
    }
}
