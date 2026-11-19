package com.example.travelmate.home.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.example.travelmate.home.repository.HomeRepository

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = HomeRepository(application)

    private val _selectedInterest = MutableLiveData<Int>()
    val selectedInterest: LiveData<Int> = _selectedInterest

    private val _isFavorite = MutableLiveData<Boolean>()
    val isFavorite: LiveData<Boolean> = _isFavorite

    private val _accountName = MutableLiveData<String?>()
    val accountName: LiveData<String?> = _accountName

    init {
        refresh()
    }

    fun refresh() {
        _selectedInterest.value = repository.selectedInterest()
        _isFavorite.value = repository.isDaNangFavorite()
        _accountName.value = repository.accountName()
    }

    fun setInterest(interest: Int, persist: Boolean = true) {
        _selectedInterest.value = interest
        if (persist) {
            repository.selectInterest(interest)
        }
    }

    fun toggleFavorite(): Boolean {
        val next = !(_isFavorite.value ?: false)
        repository.setDaNangFavorite(next)
        _isFavorite.value = next
        return next
    }

}
