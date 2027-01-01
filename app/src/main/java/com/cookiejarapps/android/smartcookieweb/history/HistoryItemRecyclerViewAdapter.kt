package com.cookiejarapps.android.smartcookieweb.history

import android.content.Context
import android.view.View
import androidx.core.view.isVisible
import com.cookiejarapps.android.smartcookieweb.databinding.BookmarkPreviewBinding
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui.bindPreviewImage
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui.bindSiteIcon
import com.cookiejarapps.android.smartcookieweb.browser.tabs.pageTitle
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import kotlinx.coroutines.*
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.databinding.HistoryDayHeaderBinding
import com.cookiejarapps.android.smartcookieweb.databinding.HistoryListItemBinding
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.TimeZone
import mozilla.components.concept.storage.VisitInfo

internal class HistoryItemRecyclerViewAdapter(
    context: Context,
    private val scope: CoroutineScope,
    private val onToggle: (String) -> Unit,
    private val onOpen: (VisitInfo) -> Unit,
    private val onMenu: (VisitInfo) -> Unit,
) : ListAdapter<HistoryRow, RecyclerView.ViewHolder>(Diff) {
    private val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .withLocale(context.resources.configuration.locales[0])
    private val timeFormat = DateFormat.getTimeFormat(context)

    private val expanded = mutableSetOf<String>()
    override fun getItemViewType(position: Int) = when (val row = getItem(position)) {
        is HistoryRow.Day -> TYPE_DAY
        is HistoryRow.Site -> if (row.preview) TYPE_PREVIEW else TYPE_ENTRY
        is HistoryRow.Entry -> if (row.preview) TYPE_PREVIEW else TYPE_ENTRY
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_DAY) {
            DayHolder(HistoryDayHeaderBinding.inflate(inflater, parent, false))
        } else if (viewType == TYPE_PREVIEW) {
            PreviewHolder(BookmarkPreviewBinding.inflate(inflater,parent,false))
        } else {
            EntryHolder(HistoryListItemBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is HistoryRow.Day -> with((holder as DayHolder).binding.root) {
                when (row.label) {
                    HistoryRow.DayLabel.TODAY -> setText(R.string.jian_history_today)
                    HistoryRow.DayLabel.YESTERDAY -> setText(R.string.jian_history_yesterday)
                    HistoryRow.DayLabel.DATE -> text = dayFormat.format(row.date)
                }
            }
            is HistoryRow.Site -> if (holder is PreviewHolder) bindPreview(holder,row.latest,stamp(row.latest,row.zone) + " · " + subtitle(row),row) else bindSite(holder as EntryHolder,row)
            is HistoryRow.Entry -> if (holder is PreviewHolder) bindPreview(holder,row.visit,stamp(row.visit,row.zone,true) + " · " + row.visit.url.substringAfter("://").substringBefore('?').substringBefore('#'),null) else bindVisit(holder as EntryHolder, row)
        }
    }

    private fun stamp(visit: VisitInfo, zone: java.time.ZoneId, date: Boolean = false): String {
        timeFormat.timeZone = TimeZone.getTimeZone(zone)
        val day = java.time.Instant.ofEpochMilli(visit.visitTime).atZone(zone).toLocalDate()
        val prefix = if (date && day != java.time.LocalDate.now(zone)) day.monthValue.toString()+"/"+day.dayOfMonth+" " else ""
        return prefix + timeFormat.format(Date(visit.visitTime))
    }

    private fun expandButton(view: View, row: HistoryRow.Site) {
        view.isVisible = row.count > 1
        view.rotation = if (row.expanded) 180f else 0f
        view.contentDescription = (if (row.expanded) "收起" else "展开") + "同站记录，共" + row.count + "次访问"
        view.setOnClickListener { onToggle(row.host) }
    }

    private fun subtitle(row: HistoryRow.Site) = (if (row.count > 1) row.count.toString()+" 次 · " else "") + row.host

    private fun bindSite(holder: EntryHolder, row: HistoryRow.Site) {
        bindVisit(holder,HistoryRow.Entry(row.latest,row.zone))
        with(holder.binding) {
            historyIcon.isVisible = true
            historyTime.text = stamp(row.latest,row.zone)
            historyUrl.text = subtitle(row)
            expandButton(historyExpand,row)
        }
    }

    private fun bindPreview(holder: PreviewHolder, visit: VisitInfo, subtitle: String, row: HistoryRow.Site?) = with(holder.binding) {
        holder.load?.cancel()
        holder.icon?.cancel()
        val context = root.context
        root.background = JianChromeStyle.shape(context,0xff444444.toInt(),16)
        root.clipToOutline = true
        caption.titleTextView.text = visit.displayTitle()
        caption.urlTextView.text = subtitle
        expandMark.background = JianChromeStyle.shape(context,0x44101820,6)
        holder.icon = caption.imageButton.bindSiteIcon(scope, visit.url, true)
        holder.load = root.bindPreviewImage(scope, visit.url, expanded, visit.url, true)
        root.setOnClickListener { onOpen(visit) }
        root.setOnLongClickListener { onMenu(visit); true }
        caption.dropdownBookmark.contentDescription = context.getString(R.string.jian_history_more,visit.displayTitle())
        caption.dropdownBookmark.setOnClickListener { onMenu(visit) }
        if (row == null) caption.previewHistoryExpand.isVisible = false else expandButton(caption.previewHistoryExpand,row)
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is PreviewHolder) {
            holder.load?.cancel()
            holder.icon?.cancel()
        }
        if (holder is EntryHolder) holder.icon?.cancel()
        super.onViewRecycled(holder)
    }

    private class PreviewHolder(val binding: BookmarkPreviewBinding): RecyclerView.ViewHolder(binding.root) {
        var load: Job? = null
        var icon: Job? = null
    }

    private fun bindVisit(holder: EntryHolder, row: HistoryRow.Entry) {
        val visit = row.visit
        val title = visit.displayTitle()
        with(holder.binding) {
            historyExpand.isVisible = false
            holder.icon?.cancel()
            holder.icon = historyIcon.bindSiteIcon(scope, visit.url, true)
            historyTitle.text = title
            historyUrl.text = visit.url.substringAfter("://").substringBefore('?').substringBefore('#')
            historyTime.text = stamp(visit,row.zone,true)
            val menuName = root.context.getString(R.string.jian_history_more, title)
            historyMore.contentDescription = menuName
            historyMore.tooltipText = menuName
            root.setOnClickListener { onOpen(visit) }
            root.setOnLongClickListener {
                onMenu(visit)
                true
            }
            historyMore.setOnClickListener { onMenu(visit) }
        }
    }

    private class DayHolder(val binding: HistoryDayHeaderBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            ViewCompat.setAccessibilityHeading(binding.root, true)
        }
    }

    private class EntryHolder(val binding: HistoryListItemBinding) : RecyclerView.ViewHolder(binding.root) {
        var icon: Job? = null
    }

    private object Diff : DiffUtil.ItemCallback<HistoryRow>() {
        override fun areItemsTheSame(oldItem: HistoryRow, newItem: HistoryRow): Boolean = when {
            oldItem is HistoryRow.Site && newItem is HistoryRow.Site -> oldItem.host == newItem.host
            oldItem is HistoryRow.Day && newItem is HistoryRow.Day -> oldItem.date == newItem.date
            oldItem is HistoryRow.Entry && newItem is HistoryRow.Entry ->
                oldItem.visit.url == newItem.visit.url && oldItem.visit.visitTime == newItem.visit.visitTime &&
                    oldItem.visit.visitType == newItem.visit.visitType
            else -> false
        }

        override fun areContentsTheSame(oldItem: HistoryRow, newItem: HistoryRow) = oldItem == newItem
    }

    private companion object {
        const val TYPE_DAY = 0
        const val TYPE_ENTRY = 1
        const val TYPE_PREVIEW = 2
    }
}

internal fun VisitInfo.displayTitle(): String = pageTitle(url, title)
