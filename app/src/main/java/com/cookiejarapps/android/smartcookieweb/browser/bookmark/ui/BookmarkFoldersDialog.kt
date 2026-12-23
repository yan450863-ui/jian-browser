package com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui

import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.items.BookmarkFolderItem
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.items.BookmarkItem
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.repository.BookmarkManager

class BookmarkFoldersDialog(private val context: Context, private val manager: BookmarkManager) {
    private lateinit var mDialog: AlertDialog
    private val mListView: ListView = ListView(context)
    private lateinit var mCurrentFolder: BookmarkFolderItem
    private val mFolderList = ArrayList<BookmarkFolderItem?>()
    private var mExcludeList: Collection<BookmarkItem>? = null
    private var mOnFolderSelectedListener: OnFolderSelectedListener? = null

    private val titleText: TextView

    interface OnFolderSelectedListener {
        fun onFolderSelected(dialog: DialogInterface, folder: BookmarkFolderItem): Boolean
    }

    init {
        fun dp(n: Int) = JianChromeStyle.dp(context, n)
        val top = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(20), dp(12), dp(8), dp(8))
        }
        titleText = TextView(context).apply {
            textSize = 19f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            setTextColor(context.getColor(R.color.jian_browser_ink))
        }
        top.addView(titleText, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(JianChromeStyle.icon(context, R.drawable.jian_chrome_folder_add,
            context.getString(R.string.new_folder_name)) {
            AddBookmarkFolderDialog(context, manager, context.getString(R.string.new_folder_name), mCurrentFolder)
                .setOnClickListener { _, _ -> setFolder(mCurrentFolder) }.show()
        }, LinearLayout.LayoutParams(dp(48), dp(48)))

        mDialog = MaterialAlertDialogBuilder(context)
            .setView(mListView)
            .setCustomTitle(top)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                mOnFolderSelectedListener?.onFolderSelected(mDialog, mCurrentFolder)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        mListView.divider = null
        mListView.adapter = object : ArrayAdapter<BookmarkFolderItem>(context, 0, mFolderList) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(52)
                    setPaddingRelative(dp(20), dp(8), dp(20), dp(8))
                    addView(ImageView(context), LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
                    addView(TextView(context).apply {
                        textSize = 15f
                        maxLines = 2
                        setTextColor(context.getColor(R.color.jian_browser_ink))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
                val item = getItem(position)
                (row.getChildAt(0) as ImageView).apply {
                    setImageResource(if (item == null) R.drawable.jian_chrome_chevron_back else R.drawable.jian_chrome_folder)
                    imageTintList = ColorStateList.valueOf(context.getColor(R.color.jian_browser_focus))
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                (row.getChildAt(1) as TextView).text = item?.title ?: context.getString(R.string.jian_bookmark_parent_folder)
                return row
            }
        }

        mListView.setOnItemClickListener { _, _, position, _ ->
            val folder = mFolderList[position] ?: mCurrentFolder.parent!!
            setFolder(folder)
        }

        mListView.setOnItemLongClickListener { _, _, position, _ ->
            val folder = mFolderList[position] ?: mCurrentFolder.parent!!
            mOnFolderSelectedListener?.onFolderSelected(mDialog, folder) ?: false
        }
    }

    fun setTitle(title: Int): BookmarkFoldersDialog {
        titleText.setText(title)
        return this
    }

    fun setCurrentFolder(folder: BookmarkFolderItem): BookmarkFoldersDialog {
        mExcludeList = null
        setFolder(folder)
        return this
    }

    fun setCurrentFolder(folder: BookmarkFolderItem, excludeItem: BookmarkItem?): BookmarkFoldersDialog {
        mExcludeList = hashSetOf<BookmarkItem>().apply { if (excludeItem != null){ add(excludeItem) } }
        setFolder(folder)
        return this
    }

    fun setOnFolderSelectedListener(l: OnFolderSelectedListener): BookmarkFoldersDialog {
        mOnFolderSelectedListener = l
        return this
    }

    inline fun setOnFolderSelectedListener(crossinline l: (BookmarkFolderItem) -> Boolean): BookmarkFoldersDialog {
        return setOnFolderSelectedListener(object : OnFolderSelectedListener {
            override fun onFolderSelected(dialog: DialogInterface, folder: BookmarkFolderItem): Boolean {
                return l(folder)
            }
        })
    }

    private fun setFolder(folder: BookmarkFolderItem) {
        mFolderList.clear()
        mCurrentFolder = folder
        if (folder.parent != null){
            mFolderList.add(null)
        }
        for (i in folder.itemList){
            if (i is BookmarkFolderItem && (mExcludeList == null || !mExcludeList!!.contains(i))){
                mFolderList.add(i)
            }
        }

        (mListView.adapter as ArrayAdapter<*>).notifyDataSetChanged()
    }

    fun show() {
        mDialog.show()
    }
}