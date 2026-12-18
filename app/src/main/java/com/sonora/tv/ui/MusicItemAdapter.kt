package com.sonora.tv.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

data class MusicListItem(
    val title: String,
    val subtitle: String,
    val artworkUrl: String? = null,
    val icon: String = "♫",
    val payload: Any? = null,
)

class MusicItemAdapter(
    private val context: Context,
    private val artworkLoader: ArtworkLoader,
    private val onSelected: (MusicListItem) -> Unit,
) : RecyclerView.Adapter<MusicItemAdapter.Holder>() {
    private val items = ArrayList<MusicListItem>()

    fun submit(values: List<MusicListItem>) {
        items.clear()
        items.addAll(values)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val outer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(TvUi.dp(context, 9f), TvUi.dp(context, 9f), TvUi.dp(context, 9f), TvUi.dp(context, 14f))
            isFocusable = true
            isClickable = true
            background = TvUi.rounded(TvUi.PANEL, TvUi.dp(context, 18f).toFloat())
            setOnFocusChangeListener { view, focused ->
                view.background = TvUi.rounded(
                    if (focused) TvUi.PANEL_HI else TvUi.PANEL,
                    TvUi.dp(context, 18f).toFloat(),
                    if (focused) TvUi.RED else android.graphics.Color.TRANSPARENT,
                    if (focused) TvUi.dp(context, 2f) else 0,
                )
                view.scaleX = if (focused) 1.025f else 1f
                view.scaleY = if (focused) 1.025f else 1f
            }
        }
        val artFrame = FrameLayout(context).apply {
            background = TvUi.rounded(0xFF292C34.toInt(), TvUi.dp(context, 13f).toFloat())
        }
        val icon = TvUi.text(context, "♫", 38f, true, 0xFFB9BBC3.toInt()).apply { gravity = Gravity.CENTER }
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = "Cover art" }
        artFrame.addView(icon, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        artFrame.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        outer.addView(artFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, TvUi.dp(context, 142f)))
        val title = TvUi.text(context, "", 16f, true).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(TvUi.dp(context, 4f), TvUi.dp(context, 9f), TvUi.dp(context, 4f), 0)
        }
        val subtitle = TvUi.text(context, "", 13f, color = TvUi.MUTED).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(TvUi.dp(context, 4f), TvUi.dp(context, 3f), TvUi.dp(context, 4f), 0)
        }
        outer.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, TvUi.dp(context, 48f)))
        outer.addView(subtitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, TvUi.dp(context, 25f)))
        return Holder(outer, image, icon, title, subtitle)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.title.text = item.title
        holder.subtitle.text = item.subtitle
        holder.icon.text = item.icon
        holder.root.setOnClickListener { onSelected(item) }
        artworkLoader.load(item.artworkUrl, holder.image, TvUi.dp(context, 300f))
    }

    class Holder(
        val root: View,
        val image: ImageView,
        val icon: TextView,
        val title: TextView,
        val subtitle: TextView,
    ) : RecyclerView.ViewHolder(root)
}
