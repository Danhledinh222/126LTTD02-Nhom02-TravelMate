package com.example.travelmate.journal.ui

import com.example.travelmate.journal.model.JournalEntry

object JournalUi {
    fun entryTitle(entry: JournalEntry): String = entry.title.ifBlank { "Bản nháp nhật ký" }
    fun entryDate(entry: JournalEntry): String = entry.experienceDate.ifBlank { "Chưa chọn ngày" }
}
