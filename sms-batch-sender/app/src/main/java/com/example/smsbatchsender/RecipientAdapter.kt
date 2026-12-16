package com.example.smsbatchsender

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.smsbatchsender.data.Recipient
import com.example.smsbatchsender.databinding.ItemRecipientBinding
import com.example.smsbatchsender.util.PhoneUtil

/**
 * 宛先一覧。行タップで編集、チェックで送信対象のON/OFF。
 */
class RecipientAdapter(
    private val onCheckedChange: (Recipient, Boolean) -> Unit,
    private val onEdit: (Recipient) -> Unit,
    private val onDelete: (Recipient) -> Unit
) : RecyclerView.Adapter<RecipientAdapter.Holder>() {

    private val items = mutableListOf<Recipient>()

    fun submit(list: List<Recipient>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemRecipientBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val recipient = items[position]
        val b = holder.binding

        b.nameText.text = recipient.name
        b.phoneText.text = PhoneUtil.format(recipient.phone)
        b.amountText.text = if (recipient.amount.isBlank()) {
            b.root.context.getString(R.string.amount_blank)
        } else {
            b.root.context.getString(R.string.amount_format, recipient.amount)
        }
        b.memoText.text = recipient.memo
        b.memoText.visibility = if (recipient.memo.isBlank()) View.GONE else View.VISIBLE

        b.checkBox.setOnCheckedChangeListener(null)
        b.checkBox.isChecked = recipient.selected
        b.checkBox.setOnCheckedChangeListener { _, checked -> onCheckedChange(recipient, checked) }

        b.root.setOnClickListener { onEdit(recipient) }
        b.editButton.setOnClickListener { onEdit(recipient) }
        b.deleteButton.setOnClickListener { onDelete(recipient) }
    }

    class Holder(val binding: ItemRecipientBinding) : RecyclerView.ViewHolder(binding.root)
}
