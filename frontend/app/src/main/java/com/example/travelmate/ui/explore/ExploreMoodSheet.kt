package com.example.travelmate.ui.explore

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.R
import com.example.travelmate.data.remote.ExploreEditorialRemoteGateway
import com.example.travelmate.data.remote.TravelMateApiClient
import com.example.travelmate.databinding.ExploreMoodSheetBinding
import com.example.travelmate.ui.destination.DestinationDetailActivity
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.launch
import java.io.IOException

class ExploreMoodSheet : BottomSheetDialogFragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.explore_mood_sheet, container, false)

    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val binding = ExploreMoodSheetBinding.bind(view)
        val mood = ExploreMood.entries.single { it.key == requireArguments().getString(ARG_MOOD) }
        val gateway = ExploreEditorialRemoteGateway(TravelMateApiClient.from(requireContext()))
        binding.moodLabel.setText(mood.title)
        binding.moodTitle.setText(mood.hint)
        binding.moodDescription.isVisible = false
        binding.moodClose.setOnClickListener { dismiss() }

        fun load() {
            binding.moodRetry.isVisible = false
            binding.moodStatus.setText(R.string.explore_mood_loading)
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val itinerary = gateway.fetchMood(mood.key)
                    binding.moodTitle.text = itinerary.title
                    binding.moodDescription.text = itinerary.description
                    binding.moodDescription.isVisible = true
                    binding.moodStatus.isVisible = itinerary.experiences.isEmpty()
                    binding.moodStatus.setText(R.string.explore_mood_empty)
                    binding.moodStops.bindExperienceRows(itinerary.experiences) { place ->
                        // Keep this sheet on Explore so Back from details restores the itinerary.
                        startActivity(DestinationDetailActivity.catalogIntent(requireContext(), place.id))
                    }
                } catch (_: IOException) {
                    binding.moodStatus.setText(R.string.explore_mood_error)
                    binding.moodRetry.isVisible = true
                }
            }
        }
        binding.moodRetry.setOnClickListener { load() }
        load()
    }

    companion object {
        private const val ARG_MOOD = "mood"
        private const val TAG = "explore-mood-itinerary"

        internal fun open(manager: FragmentManager, mood: ExploreMood) {
            if (manager.isStateSaved || manager.findFragmentByTag(TAG) != null) return
            ExploreMoodSheet().apply { arguments = bundleOf(ARG_MOOD to mood.key) }.showNow(manager, TAG)
        }
    }
}
