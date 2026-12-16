package com.example.smsbatchsender.send

/**
 * 送信の進み具合を、画面（SendingActivity）と送信本体（SmsSendService）で共有する入れ物。
 *
 * v1.4 からは送信そのものを Foreground Service（SmsSendService）で行うため、
 * 画面が閉じたり作り直されたりしても状態が残るように、アプリ内で1つだけ持つ。
 * 更新はすべてメインスレッド（Service の Handler / Activity）から行う。
 */
object SmsSendState {

    /** 1件分の状態。 */
    enum class ItemState { WAITING, SENDING, OK, FAILED, TIMEOUT }

    /** 送信全体の状態。 */
    enum class RunState { IDLE, RUNNING, FINISHED, STOPPED }

    /** 送信する1件分（宛先名・電話番号・差し込み後の本文）。 */
    data class Job(val name: String, val phone: String, val body: String)

    /** 画面に出す1件分。 */
    data class Item(
        val name: String,
        val phone: String,
        var state: ItemState = ItemState.WAITING,
        var detail: String = ""
    )

    /** 状態が変わったことを画面に知らせる。 */
    interface Listener {
        fun onSendStateChanged()
    }

    private val listeners = mutableListOf<Listener>()

    var runState: RunState = RunState.IDLE
        private set

    /** 画面に出す一覧（送信開始時に作り直す）。 */
    var items: List<Item> = emptyList()
        private set

    /** 送信中の何件目か（1から数える。送信中でなければ 0）。 */
    var currentNumber: Int = 0
        private set

    var successCount: Int = 0
        private set

    var failedCount: Int = 0
        private set

    /** SMSに使うSIMが決まっているか（決まっていないと送れない端末がある）。 */
    var simConfigured: Boolean = true
        private set

    val total: Int get() = items.size

    val isRunning: Boolean get() = runState == RunState.RUNNING

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    /** 送信を始めるとき。前回の状態を消して、全件を「待機中」にする。 */
    fun begin(jobs: List<Job>, simConfigured: Boolean) {
        items = jobs.map { Item(name = it.name, phone = it.phone) }
        currentNumber = 0
        successCount = 0
        failedCount = 0
        this.simConfigured = simConfigured
        runState = RunState.RUNNING
        notifyChanged()
    }

    /** この1件を送り始めた。 */
    fun markSending(position: Int) {
        if (position !in items.indices) return
        items[position].state = ItemState.SENDING
        items[position].detail = ""
        currentNumber = position + 1
        notifyChanged()
    }

    /** 1件分の結果を記録する。 */
    fun markResult(position: Int, state: ItemState, detail: String) {
        if (position !in items.indices) return
        items[position].state = state
        items[position].detail = detail
        if (state == ItemState.OK) successCount++ else failedCount++
        notifyChanged()
    }

    /** 送信全体の終わり（完了・中止）。 */
    fun finish(state: RunState) {
        runState = state
        currentNumber = 0
        notifyChanged()
    }

    /** 何も送っていない状態に戻す。 */
    fun reset() {
        items = emptyList()
        currentNumber = 0
        successCount = 0
        failedCount = 0
        simConfigured = true
        runState = RunState.IDLE
        notifyChanged()
    }

    private fun notifyChanged() {
        for (listener in listeners.toList()) listener.onSendStateChanged()
    }
}
