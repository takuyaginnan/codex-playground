package com.example.smsbatchsender

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.smsbatchsender.databinding.ItemSendStatusBinding

/**
 * 送信状況の一覧（1件ずつの結果をリアルタイム表示）。
 */
class SendStatusAdapter : RecyclerView.Adapter<SendStatusAdapter.Holder>() {

    enum class State { WAITING, SENDING, OK, FAILED, TIMEOUT }

    data class StatusItem(
        val name: String,
        val phone: String,
        var state: State = State.WAITING,
        var detail: String = ""
    )

    private val items = mutableListOf<StatusItem>()

    fun submitAll(list: List<StatusItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun updateAt(position: Int, state: State, detail: String) {
        if (position !in items.indices) return
        items[position].state = state
        items[position].detail = detail
        notifyItemChanged(position)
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
            State.WAITING -> {
                labelRes = R.string.state_waiting
                colorRes = R.color.state_waiting
            }
            State.SENDING -> {
                labelRes = R.string.state_sending
                colorRes = R.color.state_sending
            }
            State.OK -> {
                labelRes = R.string.state_ok
                colorRes = R.color.state_ok
            }
            State.FAILED -> {
                labelRes = R.string.state_fail
                colorRes = R.color.state_fail
            }
            State.TIMEOUT -> {
                labelRes = R.string.state_timeout
                colorRes = R.color.state_waiting
            }
        }
        b.stateText.setText(labelRes)
        b.stateText.setTextColor(ContextCompat.getColor(b.root.context, colorRes))
    }

    class Holder(val binding: ItemSendStatusBinding) : RecyclerView.ViewHolder(binding.root)
}
