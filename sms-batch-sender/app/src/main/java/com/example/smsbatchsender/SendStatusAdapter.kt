package com.example.smsbatchsender

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.smsbatchsender.databinding.ItemSendStatusBinding
import com.example.smsbatchsender.send.SmsSendState

/**
 * 送信状況の一覧（1件ずつの結果をリアルタイム表示）。
 * 表示する内容は SmsSendState が持ち、ここは描画だけを担当する。
 */
class SendStatusAdapter : RecyclerView.Adapter<SendStatusAdapter.Holder>() {

    private var items: List<SmsSendState.Item> = emptyList()

    fun submit(list: List<SmsSendState.Item>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemSendStatusBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val b = holder.binding

        b.nameText.text = item.name
        b.phoneText.text = item.phone
        b.detailText.text = item.detail
        b.detailText.visibility = if (item.detail.isBlank()) View.GONE else View.VISIBLE

        val labelRes: Int
        val colorRes: Int
        when (item.state) {
            SmsSendState.ItemState.WAITING -> {
                labelRes = R.string.state_waiting
                colorRes = R.color.state_waiting
            }
            SmsSendState.ItemState.SENDING -> {
                labelRes = R.string.state_sending
                colorRes = R.color.state_sending
            }
            SmsSendState.ItemState.OK -> {
                labelRes = R.string.state_ok
                colorRes = R.color.state_ok
            }
            SmsSendState.ItemState.FAILED -> {
                labelRes = R.string.state_fail
                colorRes = R.color.state_fail
            }
            SmsSendState.ItemState.TIMEOUT -> {
                labelRes = R.string.state_timeout
                colorRes = R.color.state_waiting
            }
        }
        b.stateText.setText(labelRes)
        b.stateText.setTextColor(ContextCompat.getColor(b.root.context, colorRes))
    }

    class Holder(val binding: ItemSendStatusBinding) : RecyclerView.ViewHolder(binding.root)
}
