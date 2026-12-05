package com.example.travelmate.ui.review

import com.example.travelmate.R
import androidx.lifecycle.lifecycleScope
import com.example.travelmate.data.remote.CommunityReviews
import com.example.travelmate.data.remote.FirebaseSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.example.travelmate.data.repository.ReviewRepository
import com.example.travelmate.data.repository.TripRepository
import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetBehavior
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class WriteReviewSheet : BottomSheetDialogFragment() {
    var onSaved: (() -> Unit)? = null
    private var selectedStars: Int = 0
    private var destinationId: String = ""
    private var boundScopeKey: String? = null
    private var boundTripRepository: TripRepository? = null
    private val communityName get() = arguments?.getString(ARG_PUBLIC_NAME)
    private var publicDraftLoaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        destinationId = arguments?.getString(ARG_DESTINATION_ID)
            ?: savedInstanceState?.getString(KEY_DESTINATION_ID)
            ?: ""
        val currentTrips = TripRepository.from(requireContext())
        boundTripRepository = currentTrips
        boundScopeKey = if (savedInstanceState?.containsKey(KEY_SCOPE_KEY) == true) {
            savedInstanceState.getString(KEY_SCOPE_KEY)
        } else {
            currentTrips.storageScopeKey
        }
    }

    override fun onStart() {
        super.onStart()
        val sheetDialog = dialog as? BottomSheetDialog ?: return
        sheetDialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        sheetDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.apply {
            background = ColorDrawable(Color.TRANSPARENT)
            BottomSheetBehavior.from(this).apply {
                state = BottomSheetBehavior.STATE_EXPANDED
                skipCollapsed = true
            }
        }
        val content = view?.findViewById<View>(R.id.review_sheet_content) ?: return
        val padding = (20 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(content) { target, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            // Hộp thoại đã đổi kích thước để tránh bàn phím; chỉ giữ khoảng đệm điều hướng.
            target.setPadding(padding, padding, padding, padding + if (ime.bottom > 0) 0 else nav.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(content)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(KEY_DESTINATION_ID, destinationId)
        outState.putString(KEY_SCOPE_KEY, boundScopeKey)
        outState.putBoolean(KEY_PUBLIC_DRAFT_LOADED, publicDraftLoaded)
        outState.putInt("stars", selectedStars)
        outState.putString("draft", view?.findViewById<AppCompatEditText>(R.id.input_review_text)?.text?.toString())
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (!isScopeCurrent()) dismissAllowingStateLoss()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.sheet_write_review, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (!isScopeCurrent()) {
            dismissAllowingStateLoss()
            return
        }
        val reviewRepository = ReviewRepository.from(requireContext())
        val isPublic = communityName != null
        val destination = if (isPublic) null else reviewRepository.reviewPlace(destinationId)
        val name = communityName ?: destination?.name ?: run {
            dismissAllowingStateLoss()
            return
        }
        val appContext = requireContext().applicationContext
        val uid = if (isPublic) FirebaseSession.from(appContext).currentUid() else null
        if (isPublic && uid == null) {
            dismissAllowingStateLoss()
            return
        }
        val api = if (isPublic) CommunityReviews.from(appContext) else null
        val own = destination?.let { reviewRepository.ownReview(it.id) }
        view.findViewById<TextView>(R.id.review_sheet_destination).text = name

        val titleView = view.findViewById<TextView>(R.id.review_sheet_title)
        val submitBtn = view.findViewById<TextView>(R.id.btn_submit_review)
        val closeBtn = view.findViewById<View>(R.id.btn_close_sheet)
        val input = view.findViewById<AppCompatEditText>(R.id.input_review_text)
        val clearBtn = view.findViewById<View>(R.id.btn_clear_text)
        val statusTxt = view.findViewById<TextView>(R.id.txt_star_status)
        val errorTxt = view.findViewById<TextView>(R.id.txt_review_error)
        val chip1 = view.findViewById<View>(R.id.chip_suggest_1)
        val chip2 = view.findViewById<View>(R.id.chip_suggest_2)

        val starViews = listOf<ImageView>(
            view.findViewById(R.id.star_1),
            view.findViewById(R.id.star_2),
            view.findViewById(R.id.star_3),
            view.findViewById(R.id.star_4),
            view.findViewById(R.id.star_5)
        )

        fun updateStars(stars: Int) {
            selectedStars = stars
            starViews.forEachIndexed { index, img ->
                val filled = index < stars
                img.setImageResource(if (filled) R.drawable.ic_review_star_filled else R.drawable.ic_star)
                img.isSelected = filled
            }
            statusTxt.text = when (stars) {
                1 -> getString(R.string.wr_rating_1)
                2 -> getString(R.string.wr_rating_2)
                3 -> getString(R.string.wr_rating_3)
                4 -> getString(R.string.wr_rating_4)
                5 -> getString(R.string.wr_rating_5)
                else -> getString(R.string.wr_star_caption)
            }
            if (stars > 0) errorTxt.visibility = View.GONE
        }

        if (own != null) {
            titleView.text = getString(R.string.review_edit_title)
            submitBtn.text = getString(R.string.review_edit_save)
            input.setText(own.text)
            updateStars(own.stars)
        } else {
            updateStars(0)
        }
        publicDraftLoaded = savedInstanceState?.getBoolean(KEY_PUBLIC_DRAFT_LOADED) == true
        savedInstanceState?.takeIf { !isPublic || publicDraftLoaded }?.let {
            updateStars(it.getInt("stars", selectedStars))
            input.setText(it.getString("draft", input.text?.toString().orEmpty()))
        }

        fun enableEditor(enabled: Boolean) {
            (starViews + listOf<View>(input, chip1, chip2, clearBtn, submitBtn)).forEach { it.isEnabled = enabled }
        }
        if (api != null && uid != null) {
            titleView.setText(R.string.community_title)
            submitBtn.setText(R.string.community_submit)
            view.findViewById<TextView>(R.id.review_visibility_note).setText(R.string.community_disclosure)
            // Recheck moderation on recreation before reopening the editor. Preserve an unsaved
            // draft only when the server still allows this author to publish.
            val restoredDraft = if (publicDraftLoaded) CommunityReviews.Draft(selectedStars, input.text.toString()) else null
            view.isSaveFromParentEnabled = false
            input.isSaveEnabled = false
            publicDraftLoaded = false
            input.setText("")
            updateStars(0)
            run {
                val retry = view.findViewById<View>(R.id.btn_retry_review_load)
                var loadJob: Job? = null
                fun loadDraft() {
                    if (!isScopeCurrent()) {
                        dismissAllowingStateLoss()
                        return
                    }
                    if (publicDraftLoaded || loadJob?.isActive == true) return
                    enableEditor(false)
                    retry.visibility = View.GONE
                    statusTxt.setText(R.string.community_loading)
                    loadJob = viewLifecycleOwner.lifecycleScope.launch {
                        val existing = try {
                            api.mine(destinationId, uid)
                        } catch (e: CommunityReviews.RequestFailed) {
                            if (isScopeCurrent()) {
                                statusTxt.setText(publicError(e, false))
                                retry.visibility = if (e.status == 409) View.GONE else View.VISIBLE
                            } else {
                                dismissAllowingStateLoss()
                            }
                            return@launch
                        }
                        if (!isScopeCurrent()) {
                            dismissAllowingStateLoss()
                            return@launch
                        }
                        input.setText(restoredDraft?.text ?: existing?.text.orEmpty())
                        updateStars(restoredDraft?.stars ?: existing?.stars ?: 0)
                        publicDraftLoaded = true
                        enableEditor(true)
                    }
                }
                retry.setOnClickListener { loadDraft() }
                loadDraft()
            }
        }

        starViews.forEachIndexed { index, img ->
            img.setOnClickListener { updateStars(index + 1) }
        }

        closeBtn.setOnClickListener { dismiss() }

        clearBtn.setOnClickListener {
            input.setText("")
            errorTxt.visibility = View.GONE
        }

        chip1.setOnClickListener {
            val prefix = getString(R.string.review_positive_prompt, name)
            input.setText(prefix)
            input.setSelection(prefix.length)
            input.requestFocus()
            errorTxt.visibility = View.GONE
        }

        chip2.setOnClickListener {
            val prefix = getString(R.string.review_improve_prompt, name)
            input.setText(prefix)
            input.setSelection(prefix.length)
            input.requestFocus()
            errorTxt.visibility = View.GONE
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!s.isNullOrBlank()) errorTxt.visibility = View.GONE
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        submitBtn.setOnClickListener {
            if (!isScopeCurrent()) {
                dismissAllowingStateLoss()
                return@setOnClickListener
            }
            val comment = input.text?.toString()?.trim().orEmpty()
            if (selectedStars !in 1..5) {
                errorTxt.text = getString(R.string.wr_error_stars)
                errorTxt.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (comment.isEmpty()) {
                errorTxt.text = getString(R.string.wr_error_comment, name)
                errorTxt.visibility = View.VISIBLE
                return@setOnClickListener
            }

            if (api != null && uid != null) {
                if (!publicDraftLoaded || !submitBtn.isEnabled) return@setOnClickListener
                val draft = CommunityReviews.Draft(selectedStars, comment)
                enableEditor(false)
                isCancelable = false
                closeBtn.isEnabled = false
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        api.save(destinationId, uid, draft)
                    } catch (e: CommunityReviews.RequestFailed) {
                        if (isScopeCurrent()) {
                            errorTxt.setText(publicError(e, true))
                            errorTxt.visibility = View.VISIBLE
                            enableEditor(e.status != 409)
                            isCancelable = true
                            closeBtn.isEnabled = true
                        }
                        return@launch
                    }
                    if (!isScopeCurrent()) return@launch
                    onSaved?.invoke()
                    dismissAllowingStateLoss()
                }
            } else {
                reviewRepository.save(destinationId, selectedStars, comment)
                onSaved?.invoke()
                dismiss()
            }
        }
    }

    private fun publicError(error: CommunityReviews.RequestFailed, saving: Boolean): Int = when (error.status) {
        401 -> R.string.community_auth_required
        403 -> R.string.community_forbidden
        404 -> R.string.community_missing
        409 -> R.string.community_review_moderated
        else -> if (saving) R.string.community_save_failed else R.string.community_failure
    }

    private fun isScopeCurrent(): Boolean {
        val ctx = context ?: return false
        val current = TripRepository.from(ctx)
        val bound = boundTripRepository ?: current
        return bound.isScopeCurrent() && current.isScopeCurrent() && boundScopeKey == current.storageScopeKey
    }

    companion object {
        private const val ARG_PUBLIC_NAME = "public_review_place_name"
        private const val KEY_PUBLIC_DRAFT_LOADED = "public_review_draft_loaded"

        internal fun communityInstance(id: String, name: String) = newInstance(id).also {
            it.requireArguments().putString(ARG_PUBLIC_NAME, name)
        }

        private const val ARG_DESTINATION_ID = "review_destination_id"
        private const val KEY_DESTINATION_ID = "review_saved_destination_id"
        private const val KEY_SCOPE_KEY = "review_saved_scope_key"

        fun newInstance(destinationId: String): WriteReviewSheet {
            return WriteReviewSheet().apply {
                arguments = Bundle().apply { putString(ARG_DESTINATION_ID, destinationId) }
            }
        }
    }
}
