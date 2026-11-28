package com.example.travelmate.ui.journal

import com.example.travelmate.data.local.preferences.*
import com.example.travelmate.domain.model.*
import com.example.travelmate.ui.trip.*

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import java.util.concurrent.Executors

/** Tác vụ nhập ảnh tiếp tục sau khi xoay màn hình mà không giữ Activity hoặc các view của nó. */
class JournalPhotoImports(application: Application) : AndroidViewModel(application) {
    data class Result(val photos: List<String>, val failed: Int)
    val busy = MutableLiveData(false)
    val result = MutableLiveData<Result?>(null)
    private val worker = Executors.newSingleThreadExecutor()

    fun import(uris: List<Uri>) {
        if (uris.isEmpty() || busy.value == true) return
        busy.value = true
        worker.execute {
            val photos = uris.mapNotNull { uri ->
                runCatching { JournalImages.importImage(getApplication(), uri) }.getOrNull()
            }
            result.postValue(Result(photos, uris.size - photos.size))
            busy.postValue(false)
        }
    }

    override fun onCleared() {
        // Để thao tác tệp đang chạy đóng các luồng dữ liệu theo cách thông thường.
        worker.shutdown()
    }
}
