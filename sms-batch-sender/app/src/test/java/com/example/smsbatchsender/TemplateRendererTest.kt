package com.example.smsbatchsender

import com.example.smsbatchsender.data.Recipient
import com.example.smsbatchsender.data.TemplateRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateRendererTest {

    private fun recipient(name: String = "山田 太郎", amount: String = "12000", memo: String = "先月分") =
        Recipient(name = name, phone = "09012345678", amount = amount, memo = memo)

    @Test
    fun replacesHalfWidthTags() {
        val text = TemplateRenderer.render("{名前}様 {金額}円 {メモ}", recipient())
        assertEquals("山田 太郎様 12000円 先月分", text)
    }

    @Test
    fun replacesFullWidthTags() {
        val text = TemplateRenderer.render("｛名前｝様 金額：｛金額｝円", recipient())
        assertEquals("山田 太郎様 金額：12000円", text)
    }

    @Test
    fun dropsMemoLineWhenMemoIsBlank() {
        val template = "いつもお世話になっております。\n｛メモ｝\nご確認ください。"
        val text = TemplateRenderer.render(template, recipient(memo = ""))
        assertEquals("いつもお世話になっております。\nご確認ください。", text)
    }

    @Test
    fun dropsAmountLineWhenAmountIsBlank() {
        val template = "｛名前｝様\n金額：｛金額｝円\nご確認ください。"
        val text = TemplateRenderer.render(template, recipient(amount = ""))
        assertEquals("山田 太郎様\nご確認ください。", text)
    }

    @Test
    fun keepsLineWhenValueExists() {
        val template = "金額：｛金額｝円"
        assertEquals("金額：12000円", TemplateRenderer.render(template, recipient()))
    }

    @Test
    fun detectsAmountTag() {
        assertTrue(TemplateRenderer.hasAmountTag("金額：｛金額｝円"))
        assertTrue(TemplateRenderer.hasAmountTag("{金額}"))
        assertFalse(TemplateRenderer.hasAmountTag("{名前}"))
    }
}
