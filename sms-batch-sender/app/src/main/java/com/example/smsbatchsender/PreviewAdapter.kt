package com.example.smsbatchsender

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.smsbatchsender.data.PreviewItem
import com.example.smsbatchsender.databinding.ItemPreviewBinding
import com.example.smsbatchsender.util.PhoneUtil

/**
 * 送信前プレビュー（宛先名・電話番号・差し込み後の本文）。
 */
class PreviewAdapter : RecyclerView.Adapter<PreviewAdapter.Holder>() {

    private val items = mutableListOf<PreviewItem>()

    fun submit(list: List<PreviewItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemPreviewBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val b = holder.binding

        b.nameText.text = item.recipient.name
        b.phoneText.text = PhoneUtil.format(item.recipient.phone)
        b.bodyText.text = item.body

        if (item.warnings.isEmpty()) {
            b.warningText.visibility = View.GONE
        } else {
            b.warningText.visibility = View.VISIBLE
            b.warningText.text = item.warnings.joinToString("\n") { "！ " + it }
        }
    }

    class Holder(val binding: ItemPreviewBinding) : RecyclerView.ViewHolder(binding.root)
}
