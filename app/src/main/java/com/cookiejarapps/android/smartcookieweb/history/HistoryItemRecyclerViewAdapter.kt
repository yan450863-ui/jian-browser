package com.cookiejarapps.android.smartcookieweb.history

import android.content.Context
import android.view.View
import androidx.core.view.isVisible
import com.cookiejarapps.android.smartcookieweb.databinding.BookmarkPreviewBinding
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui.BookmarkLibrary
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
import mozilla.components.support.ktx.kotlin.tryGetHostFromUrl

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

    override fun getItemViewType(position: Int) = when (getItem(position)) {
        is HistoryRow.Day -> TYPE_DAY
        is HistoryRow.Site -> if (getItem(position).let { it is HistoryRow.Site && it.preview }) TYPE_PREVIEW else TYPE_ENTRY
        is HistoryRow.Entry -> TYPE_ENTRY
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
            is HistoryRow.Site -> if (holder is PreviewHolder) bindPreview(holder,row) else bindSite(holder as EntryHolder,row)
            is HistoryRow.Entry -> bindVisit(holder as EntryHolder, row)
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

    private fun bindPreview(holder: PreviewHolder, row: HistoryRow.Site) = with(holder.binding) {
        holder.load?.cancel()
        val visit = row.latest
        val context = root.context
        root.background = JianChromeStyle.shape(context,0xff444444.toInt(),16)
        root.clipToOutline = true
        root.layoutParams = root.layoutParams.apply { height = JianChromeStyle.dp(context,146) }
        titleTextView.text = visit.displayTitle()
        urlTextView.text = stamp(visit,row.zone) + " · " + subtitle(row)
        imageButton.setImageResource(R.drawable.jian_chrome_history)
        imageButton.setColorFilter(context.getColor(R.color.jian_browser_library_ink))
        sitePreview.setImageDrawable(null)
        sitePreview.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xff989898.toInt(),0xff343434.toInt()))
        expandPreview.isVisible = false
        expandMark.background = JianChromeStyle.shape(context,0x44101820,6)
        var large = false
        expandPreview.contentDescription = "放大预览"
        expandPreview.setOnClickListener {
            large = !large
            root.layoutParams = root.layoutParams.apply { height = JianChromeStyle.dp(context,if (large) 230 else 146) }
            expandPreview.contentDescription = if (large) "收起预览" else "放大预览"
        }
        holder.load = scope.launch {
            val image = withContext(Dispatchers.IO) { HistoryImages.load(visit.url) ?: BookmarkLibrary.load(context,visit.url) }
            sitePreview.setImageBitmap(image)
            expandPreview.isVisible = image != null
        }
        root.setOnClickListener { onOpen(visit) }
        root.setOnLongClickListener { onMenu(visit); true }
        dropdownBookmark.contentDescription = context.getString(R.string.jian_history_more,visit.displayTitle())
        dropdownBookmark.setOnClickListener { onMenu(visit) }
        expandButton(previewHistoryExpand,row)
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is PreviewHolder) holder.load?.cancel()
        super.onViewRecycled(holder)
    }

    private class PreviewHolder(val binding: BookmarkPreviewBinding): RecyclerView.ViewHolder(binding.root) {
        var load: Job? = null
    }

    private fun bindVisit(holder: EntryHolder, row: HistoryRow.Entry) {
        val visit = row.visit
        val title = visit.displayTitle()
        with(holder.binding) {
            historyExpand.isVisible = false
            historyIcon.visibility = View.INVISIBLE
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

    private class EntryHolder(val binding: HistoryListItemBinding) : RecyclerView.ViewHolder(binding.root)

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

internal fun VisitInfo.displayTitle(): String =
    title?.takeIf { it.isNotBlank() } ?: url.tryGetHostFromUrl()?.takeIf { it.isNotBlank() } ?: url
