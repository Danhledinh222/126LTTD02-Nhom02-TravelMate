package com.example.travelmate.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.example.travelmate.data.local.seed.DestinationCatalog
import com.example.travelmate.data.repository.AuthRepository
import com.example.travelmate.data.repository.DestinationRepository

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val destinationRepository = DestinationRepository.from(application)
    private val authRepository = AuthRepository.from(application)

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
        _selectedInterest.value = destinationRepository.selectedCategory()
        _isFavorite.value = destinationRepository.isFavorite(DestinationCatalog.ID_DA_NANG)
        _accountName.value = authRepository.currentName()
    }

    fun setInterest(interest: Int, persist: Boolean = true) {
        _selectedInterest.value = interest
        if (persist) {
            destinationRepository.selectCategory(interest)
        }
    }

    fun toggleFavorite(): Boolean {
        val next = destinationRepository.toggleFavorite(DestinationCatalog.ID_DA_NANG)
        _isFavorite.value = next
        return next
    }
}
