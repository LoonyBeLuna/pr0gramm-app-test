package com.pr0gramm.app.ui.fragments.post

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder.ofFloat
import android.app.Activity
import android.content.Intent
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.widget.FrameLayout
import androidx.core.animation.doOnEnd
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.whenResumed
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import com.pr0gramm.app.Duration
import com.pr0gramm.app.Instant
import com.pr0gramm.app.R
import com.pr0gramm.app.RequestCodes
import com.pr0gramm.app.Settings
import com.pr0gramm.app.api.pr0gramm.Api
import com.pr0gramm.app.databinding.FragmentPostBinding
import com.pr0gramm.app.feed.FeedItem
import com.pr0gramm.app.orm.Vote
import com.pr0gramm.app.parcel.getParcelableOrThrow
import com.pr0gramm.app.services.DownloadService
import com.pr0gramm.app.services.FavedCommentService
import com.pr0gramm.app.services.FollowService
import com.pr0gramm.app.services.FollowState
import com.pr0gramm.app.services.InMemoryCacheService
import com.pr0gramm.app.services.SeenService
import com.pr0gramm.app.services.ShareService
import com.pr0gramm.app.services.Storage
import com.pr0gramm.app.services.ThemeHelper
import com.pr0gramm.app.services.UserService
import com.pr0gramm.app.services.VoteService
import com.pr0gramm.app.services.config.ConfigService
import com.pr0gramm.app.time
import com.pr0gramm.app.ui.InterstitialAdler
import com.pr0gramm.app.ui.LoginActivity
import com.pr0gramm.app.ui.MainActivity
import com.pr0gramm.app.ui.PreviewInfo
import com.pr0gramm.app.ui.RecyclerViewPoolProvider
import com.pr0gramm.app.ui.Screen
import com.pr0gramm.app.ui.ScrollHideToolbarListener
import com.pr0gramm.app.ui.ScrollHideToolbarListener.ToolbarActivity
import com.pr0gramm.app.ui.TitleFragment
import com.pr0gramm.app.ui.TriangleDrawable
import com.pr0gramm.app.ui.WriteMessageActivity
import com.pr0gramm.app.ui.ZoomViewActivity
import com.pr0gramm.app.ui.back.BackAwareFragment
import com.pr0gramm.app.ui.base.BaseFragment
import com.pr0gramm.app.ui.base.MainScope
import com.pr0gramm.app.ui.base.asEventFlow
import com.pr0gramm.app.ui.base.asStateFlow
import com.pr0gramm.app.ui.base.bindViews
import com.pr0gramm.app.ui.base.launchInViewScope
import com.pr0gramm.app.ui.base.launchWhenStarted
import com.pr0gramm.app.ui.configureNewStyle
import com.pr0gramm.app.ui.configureRecyclerView
import com.pr0gramm.app.ui.dialogs.CollectionsSelectionDialog
import com.pr0gramm.app.ui.dialogs.ErrorDialogFragment.Companion.showErrorString
import com.pr0gramm.app.ui.dialogs.NewTagDialogFragment
import com.pr0gramm.app.ui.fragments.CenterLinearSmoothScroller
import com.pr0gramm.app.ui.fragments.CommentRef
import com.pr0gramm.app.ui.fragments.CommentView
import com.pr0gramm.app.ui.fragments.ItemUserAdminDialog
import com.pr0gramm.app.ui.fragments.PostAdapter
import com.pr0gramm.app.ui.fragments.PreviewInfoSource
import com.pr0gramm.app.ui.fragments.ReportDialog
import com.pr0gramm.app.ui.fragments.TagsDetailsDialog
import com.pr0gramm.app.ui.fragments.ViewerFullscreenParameters
import com.pr0gramm.app.ui.fragments.feed.update
import com.pr0gramm.app.ui.fragments.pager.PostPagerFragment
import com.pr0gramm.app.ui.showDialog
import com.pr0gramm.app.ui.viewModels
import com.pr0gramm.app.ui.views.PostActions
import com.pr0gramm.app.ui.views.viewer.AbstractProgressMediaView
import com.pr0gramm.app.ui.views.viewer.MediaUri
import com.pr0gramm.app.ui.views.viewer.MediaView
import com.pr0gramm.app.ui.views.viewer.MediaView.Config
import com.pr0gramm.app.ui.views.viewer.MediaViews
import com.pr0gramm.app.ui.views.viewer.VolumeController
import com.pr0gramm.app.util.AndroidUtility
import com.pr0gramm.app.util.Linkify
import com.pr0gramm.app.util.arguments
import com.pr0gramm.app.util.debugOnly
import com.pr0gramm.app.util.di.instance
import com.pr0gramm.app.util.doInBackground
import com.pr0gramm.app.util.dp
import com.pr0gramm.app.util.find
import com.pr0gramm.app.util.identityHashCode
import com.pr0gramm.app.util.maybeShow
import com.pr0gramm.app.util.optionalFragmentArgument
import com.pr0gramm.app.util.removeFromParent
import com.pr0gramm.app.util.trace
import com.pr0gramm.app.util.uiTestOnly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.internal.toHexString
import java.util.Locale
import kotlin.math.min

/**
 * This fragment shows the content of one post.
 */
class PostFragment : BaseFragment("PostFragment"), NewTagDialogFragment.OnAddNewTagsListener, TitleFragment,
    BackAwareFragment {
    /**
     * The item that is displayed
     */
    val feedItem: FeedItem by lazy(LazyThreadSafetyMode.NONE) {
        requireArguments().getParcelableOrThrow(ARG_FEED_ITEM)
    }

    private val doIfAuthorizedHelper = LoginActivity.helper(this)

    private val model by viewModels {
        val requiresCacheBust = true == commentRef?.notificationTime?.let { notificationTime ->
            val threshold = Instant.now().minus(Duration.seconds(60))
            notificationTime.isAfter(threshold)
        }

        PostViewModel(
            feedItem, requiresCacheBust,
            userService = instance(),
            feedService = instance(),
            voteService = instance(),
            followService = instance(),
            inMemoryCacheService = instance(),
        )
    }


    // start with an empty adapter here
    private val commentTreeHelper = CommentListener()

    private var fullscreenAnimator: ObjectAnimator? = null

    private var commentRef: CommentRef? by optionalFragmentArgument(name = ARG_COMMENT_REF)

    private val voteService: VoteService by instance()
    private val favedCommentService: FavedCommentService by instance()
    private val seenService: SeenService by instance()
    private val followService: FollowService by instance()
    private val inMemoryCacheService: InMemoryCacheService by instance()
    private val userService: UserService by instance()
    private val downloadService: DownloadService by instance()
    private val configService: ConfigService by instance()
    private val shareService: ShareService by instance()
    private val interstitialAdler by lazy { InterstitialAdler(requireActivity()) }

    private val views by bindViews(FragmentPostBinding::bind)

    // only set while we have a viewScope
    private var mediaViewState: StateFlow<MediaViewState>? = null

    private var viewer: MediaView? = null

    // works as an override in the PostFragment. Uses only title or subtitle, if set.
    override var title: TitleFragment.Title = TitleFragment.Title(subtitle = "…")

    override fun onCreate(savedInstanceState: Bundle?): Unit {
        super.onCreate(savedInstanceState)

        launchWhenStarted {
            userService.loginStates.drop(1).collect {
                activity?.invalidateOptionsMenu()
            }
        }

        debugOnly {
            MainScope.launch {
                lifecycle.asEventFlow().collect { event ->
                    this@PostFragment.trace { "${feedItem.id}: $event" }
                }
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = FragmentPostBinding.inflate(inflater).root as ViewGroup
        addWarnOverlayIfNecessary(inflater, view)
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?): Unit {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity()

        (activity as ToolbarActivity?)?.scrollHideToolbarListener?.reset()

        val abHeight = AndroidUtility.getActionBarContentOffset(activity)

        // handle swipe to refresh
        views.refresh.setColorSchemeResources(ThemeHelper.accentColor)
        views.refresh.setProgressViewOffset(false, 0, (1.5 * abHeight).toInt())
        views.refresh.setOnRefreshListener {
            if (!isVideoFullScreen) {
                model.refreshAsync() 

                // rewind video on refresh
                viewer?.rewind()
            }
        }

        // apply the flag to the view of the fragment.
        // as long as the fragment is visible, the screen stays on.
        view.keepScreenOn = true

        views.recyclerView.primaryScrollListener = ScrollHandler()

        views.recyclerView.itemAnimator = null
        views.recyclerView.layoutManager = views.recyclerView.LinearLayoutManager(getActivity())
        views.recyclerView.adapter = PostAdapter()

        if (activity is RecyclerViewPoolProvider) {
            activity.configureRecyclerView("Post", views.recyclerView)
        }

        val mediaViewState = initializeMediaView()

        this.mediaViewState = mediaViewState

        // show the repost badge if this is a repost
        views.repostHint.isVisible = inMemoryCacheService.isRepost(feedItem)

        initializeFloatingActionButton()

        launchInViewScope {
            class State(val modelState: PostViewModel.State, val mediaViewState: MediaViewState)

            val combinedState = combine(model.state, mediaViewState) { modelState, mediaViewState ->
                State(modelState, mediaViewState)
            }

            combinedState.collect { state ->
                updateAdapterFromState(state.modelState, state.mediaViewState)

                if (!state.modelState.refreshing) {
                    views.refresh.isRefreshing = false
                }
            }
        }

        launchInViewScope {
            postAdapter.state.collect {
                tryAutoScrollToCommentNow(smoothScroll = false)
            }
        }

        launchInViewScope {
            whenResumed {
                model.state.distinctUntilChangedBy { it.tags }.collect { state ->
                    hideProgressIfLoop(state.tags)
                    updateTitle(state.tags)
                }
            }
        }

        launchInViewScope {
            val isActive = lifecycle.asStateFlow()
                .map { state -> state.isAtLeast(Lifecycle.State.RESUMED) }
                .distinctUntilChanged()

            isActive.collect { active ->
                trace { "${feedItem.id}.activeState($active): Switching viewer state" }

                if (active) {
                    playMediaOnViewer()
                } else {
                    stopMediaOnViewer()
                }

                if (!active) {
                    exitFullscreen()
                }

                uiTestOnly {
                    view.setTag(R.id.ui_test_activestate, active)
                }
            }
        }
    }

    private fun initializeFloatingActionButton() {
        views.fab.inflate(R.menu.menu_post_dial)

        views.fab.overlayLayout = requireView().find(R.id.fab_overlay)

        views.fab.setOnActionSelectedListener { actionItem ->
            when (actionItem.id) {
                R.id.action_write_comment -> {
                    doIfAuthorizedHelper.runAuthNoRetry {
                        val intent = WriteMessageActivity.newComment(requireActivity(), feedItem)
                        startActivityForResult(intent, RequestCodes.WRITE_COMMENT)
                    }
                }

                R.id.action_write_tag -> {
                    doIfAuthorizedHelper.runAuthNoRetry {
                        actions.writeNewTagClicked()
                    }
                }

                R.id.action_scroll_to_top -> {
                    views.recyclerView.smoothScrollToPosition(0)
                }

                R.id.action_collapse_all -> {
                    model.collapseComments()
                }
            }

            views.fab.close()
            true
        }
    }

    private fun stopMediaOnViewer() {
        viewer?.stopMedia()
    }

    private fun playMediaOnViewer() {
        viewer?.playMedia()
    }

    private fun updateTitle(tags: List<Api.Tag>) {
        val exclude = setOf(
            "sfw", "nsfw", "nsfl", "nsfp", "pol", "gif", "video", "sound",
            "text", "porn", "richtiges grau", "achtung laut", "repost", "loop"
        )

        // take the best rated tag that is not excluded
        val title = tags.sortedByDescending { it.confidence }.firstOrNull {
            val tag = it.text.lowercase(Locale.GERMANY)
            tag !in exclude && "loop" !in tag
        } ?: return

        // use the tag as the new subtitle for this fragment.
        this.title = TitleFragment.Title(subtitle = title.text)

        // and ping the activity to update the title
        val mainActivity = activity as? MainActivity
        mainActivity?.updateActionbarTitle()
    }

    private fun updateAdapterFromState(state: PostViewModel.State, mediaViewState: MediaViewState) {
        val viewerBaseHeight = mediaViewState.height
        val mediaControlsContainer: ViewGroup? = mediaViewState.controlsContainer

        logger.debug {
            "Applying post fragment state: h=${viewerBaseHeight}, refreshing=${state.refreshing}, " +
                    "itemVote=${state.itemVote}, " +
                    "tags=${state.tags.size}, tagVotes=${state.tagVotes.size}/$$ {
                        state.tagVotes.hashCode()
                    }, " +
                    "comments=${state.comments.size}/${state.comments.hashCode()}, " +
                    "loading=${state.commentsLoading}, commentsVisible=${state.commentsVisible}, " +
                    "followState=${state.followState}, " +
                    "mcc=${mediaControlsContainer?.identityHashCode()?.toHexString()}"
        }

        val items = mutableListOf<PostAdapter.Item>()

        // Note: viewer is now kept permanently in views.playerContainer.
        // We no longer insert a PlaceholderItem into the adapter. The RecyclerView
        // contains Info/Tags/Comments only and scrolls independently.

        val isOurPost = userService.name.equals(state.item.user, ignoreCase = true)
        items += PostAdapter.Item.InfoItem(state.item, state.itemVote, isOurPost, state.followState, actions)

        if (state.item.deleted) {
            items += PostAdapter.Item.PostIsDeletedItem

        } else {
            items += PostAdapter.Item.TagsItem(state.item.id, state.tags, state.tagVotes, actions)

            if (state.commentsVisible) {
                if (state.commentsLoadError) {
                    items += PostAdapter.Item.LoadErrorItem
                } else {
                    items += state.comments.map { PostAdapter.Item.CommentItem(it, commentTreeHelper) }

                    if (state.commentsLoading && state.comments.isEmpty()) {
                        items += PostAdapter.Item.CommentsLoadingItem
                    }
                }
            } else {
                items += PostAdapter.Item.NoCommentsWithoutAccount
            }
        }

        postAdapter.submitList(items) {
            if (state.hasCollapsedComments) {
                // if the user collapses a comment it can happen that the recyclerview truncates
                // the scroll position without triggering scroll events.
                view?.post { simulateScroll() }
            }
        }
    }

    override fun onDestroyView() {
        activity?.let {
            // restore orientation if the user closes this view
            Screen.unlockOrientation(it)
        }

        // reset state flow for previous view.
        mediaViewState = null

        super.onDestroyView()
    }

    private fun addWarnOverlayIfNecessary(inflater: LayoutInflater, view: ViewGroup) {
        // add a view over the main view, if the post is not visible now
        if (userService.isAuthorized && feedItem.contentType !in Settings.contentType) {
            val overlay = inflater.inflate(R.layout.warn_post_can_not_be_viewed, view, false)
            view.addView(overlay)

            // link the hide button
            val button = overlay.findViewById<View>(R.id.hide_warning_button)
            button.setOnClickListener { overlay.removeFromParent() }

            // force video views not to automatically enable sound on startup
            VolumeController.resetMuteTime(requireContext())
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        doIfAuthorizedHelper.onActivityResult(requestCode, resultCode)


        if (resultCode == Activity.RESULT_OK && data != null) {
            if (requestCode == RequestCodes.WRITE_COMMENT) {
                onNewComments(WriteMessageActivity.getNewCommentFromActivityResult(data))
            }

            if (requestCode == RequestCodes.SELECT_DOWNLOAD_PATH) {
                if (!Storage.persistTreeUri(requireContext(), data)) {
                    showDialog(this) {
                        content(R.string.error_invalid_download_directory)
                        positive(R.string.okay)
                    }
                }
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)
        inflater.inflate(R.menu.menu_post, menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        val config = configService.config()
        val isImage = isStaticImage(feedItem)
        val adminMode = userService.userIsAdmin

        val alive = !feedItem.deleted

        menu.findItem(R.id.action_refresh)
            ?.isVisible = Settings.showRefreshButton && !isVideoFullScreen

        menu.findItem(R.id.action_zoom)
            ?.isVisible = !isVideoFullScreen && alive

        menu.findItem(R.id.action_share_image)
            ?.isVisible = alive

        menu.findItem(R.id.action_search_image)
            ?.isVisible = isImage && Settings.imageSearchEngine != ShareService.ImageSearchEngine.NONE && alive

        menu.findItem(R.id.action_delete_item)
            ?.isVisible = adminMode && alive

        menu.findItem(R.id.action_tags_details)
            ?.isVisible = adminMode && alive

        menu.findItem(R.id.action_report)
            ?.isVisible = config.reportReasons.isNotEmpty() && userService.isAuthorized && alive
    }

    private fun enterFullscreen() {
        val viewer = viewer ?: return
        val activity = activity ?: return

        if (isStaticImage(feedItem)) {
            val intent = ZoomViewActivity.newIntent(activity, feedItem)
            startActivity(intent)

        } else {
            val rotateIfNeeded = Settings.rotateInFullscreen
            val params = ViewerFullscreenParameters.forViewer(activity, viewer, rotateIfNeeded)

            viewer.pivotX = params.pivot.x
            viewer.pivotY = params.pivot.y

            fullscreenAnimator = ObjectAnimator
                .ofPropertyValuesHolder(
                    viewer,
                    ofFloat(View.ROTATION, params.rotation),
                    ofFloat(View.TRANSLATION_Y, params.trY),
                    ofFloat(View.SCALE_X, params.scale),
                    ofFloat(View.SCALE_Y, params.scale)
                ).also { animator ->
                    animator.duration = 500
                    animator.start()
                }

            views.repostHint.isVisible = false

            // hide content below
            views.refresh.isVisible = false

            if (activity is ToolbarActivity) {
                // hide the toolbar if required necessary
                activity.scrollHideToolbarListener.hide()
            }

            viewer.clipBounds = null
            viewer.isVisible = true

            activity.invalidateOptionsMenu()

            // forbid orientation changes while in fullscreen
            Screen.lockOrientation(activity)

            // move media controls directly to viewer
            currentMediaViewState().controlsContainer?.let { mcc ->
                mcc.removeFromParent()
                viewer.addView(mcc)
                applyControlContainerScaling(mcc, viewer, params)
            }

            views.fab.hide()
        }
    }

    private fun currentMediaViewState(): MediaViewState {
        return mediaViewState?.value ?: throw IllegalStateException("must in view lifecycle.")
    }

    private fun realignFullScreen() {
        val viewer = viewer ?: return
        val activity = activity ?: return

        val params = ViewerFullscreenParameters.forViewer(activity, viewer, Settings.rotateInFullscreen)
        viewer.pivotX = params.pivot.x
        viewer.pivotY = params.pivot.y
        viewer.translationY = params.trY
        viewer.scaleX = params.scale
        viewer.scaleY = params.scale

        currentMediaViewState().controlsContainer?.let { mcc ->
            applyControlContainerScaling(mcc, viewer, params)
        }
    }

    fun exitFullscreen() {
        if (!isVideoFullScreen) {
            return
        }

        val activity = activity ?: return

        AndroidUtility.applyWindowFullscreen(activity, false)


        fullscreenAnimator?.cancel()
        fullscreenAnimator = null

        views.refresh.isVisible = true

        // reset the values correctly
        viewer?.apply {
            rotation = 0f
            scaleX = 1f
            scaleY = 1f
            translationX = 0f
        }

        // simulate scrolling to fix the clipping and translationY
        simulateScroll()

        // go back to normal!
        activity.invalidateOptionsMenu()

        if (activity is ToolbarActivity) {
            // show the toolbar again
            activity.scrollHideToolbarListener.reset()
        }

        Screen.unlockOrientation(activity)

        // gets attached to different parent somewhere else
        currentMediaViewState().controlsContainer?.let { mcc ->
            mcc.removeFromParent()
            mcc.scaleX = 1.0f
            mcc.scaleY = 1.0f
        }

        // Note: we no longer rely on a PlaceholderItem inside the adapter to reattach controls.
        // The media view and its controls are permanently attached to views.playerContainer.
    }

    private fun applyControlContainerScaling(
        mcc: ViewGroup,
        viewer: MediaView,
        params: ViewerFullscreenParameters
    ) {
        mcc.layoutParams = FrameLayout.LayoutParams(
            (viewer.width * params.scale).toInt(),
            ((viewer.height - viewer.paddingTop) * params.scale).toInt(),
        )

        mcc.scaleX = 1.0f / params.scale
        mcc.scaleY = 1.0f / params.scale
        mcc.pivotY = 0.0f
        mcc.pivotX = 0.0f
    }

    internal val isVideoFullScreen: Boolean get() = fullscreenAnimator != null

    private fun onHomePressed(): Boolean {
        if (isVideoFullScreen) {
            exitFullscreen()
            return true
        }

        return false
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val activity = activity ?: return true

        return true == when (item.itemId) {
            R.id.action_search_image -> shareService.searchImage(activity, feedItem)
            R.id.action_share_post -> shareService.sharePost(activity, feedItem)
            R.id.action_share_direct_link -> shareService.shareDirectLink(activity, feedItem)
            R.id.action_copy_link -> shareService.copyLink(views.root, feedItem)
            R.id.action_share_image -> shareImage()
            R.id.action_refresh -> refreshWithIndicator()
            R.id.action_download -> downloadPostMedia()
            R.id.action_delete_item -> showDeleteItemDialog()
            R.id.action_tags_details -> showTagsDetailsDialog()
            R.id.action_report -> showReportDialog()
            R.id.action_zoom -> enterFullscreen()
            MainActivity.ID_FAKE_HOME -> onHomePressed()
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun shareImage() {
        launchWhenStarted(busyIndicator = true) {
            shareService.shareImage(requireActivity(), feedItem)
        }
    }

    private fun refreshWithIndicator() {
        if (!views.refresh.isRefreshing) {
            views.refresh.isRefreshing = true
            views.refresh.postDelayed({ model.refreshAsync() }, 500)
        }
    }

    private fun downloadPostMedia() {
        if (!Storage.hasTreeUri(requireContext())) {
            val intent = Storage.openTreeIntent(requireContext())

            showDialog(this) {
                content(R.string.hint_select_download_directory)
                positive {
                    startActivityForResult(intent, RequestCodes.SELECT_DOWNLOAD_PATH)
                }
            }

            return
        }

        downloadPostWithPermissionGranted()
    }

    private fun showNoFileManagerAvailable() {
        showDialog(this) {
            content(R.string.hint_no_file_manager_available)
            positive(R.string.okay)
        }
    }

    private fun downloadPostWithPermissionGranted() {
        val bitmapDrawable = previewInfo.preview as? BitmapDrawable
        val preview = bitmapDrawable?.bitmap ?: previewInfo.fancy?.valueOrNull

        launchWhenStarted {
            try {
                downloadService.downloadWithNotification(feedItem, preview)
            } catch (_: DownloadService.CouldNotCreateDownloadDirectoryException) {
                showErrorString(parentFragmentManager, getString(R.string.error_could_not_create_download_directory))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        setHasOptionsMenu(true)
    }

    private fun showDeleteItemDialog() {
        val dialog = ItemUserAdminDialog.forItem(feedItem)
        dialog.maybeShow(parentFragmentManager)
    }

    private fun showTagsDetailsDialog() {
        val dialog = TagsDetailsDialog.newInstance(feedItem.id)
        dialog.maybeShow(parentFragmentManager)
    }

    private fun showReportDialog() {
        val dialog = ReportDialog.forItem(feedItem)
        dialog.maybeShow(parentFragmentManager)
    }

    private fun showPostVoteAnimation(vote: Vote?) {
        if (vote === null || vote === Vote.NEUTRAL)
            return

        // quickly center the vote button
        simulateScroll()

        val voteAnimationIndicator = views.voteAnimationIndicator

        voteAnimationIndicator.setImageResource(
            when (vote) {
                Vote.UP -> R.drawable.ic_vote_up
                Vote.DOWN -> R.drawable.ic_vote_down
                else -> R.drawable.ic_vote_fav
            }
        )

        voteAnimationIndicator.visibility = View.VISIBLE
        voteAnimationIndicator.alpha = 0f
        voteAnimationIndicator.scaleX = 0.7f
        voteAnimationIndicator.scaleY = 0.7f

        ObjectAnimator.ofPropertyValuesHolder(
            voteAnimationIndicator,
            ofFloat(View.ALPHA, 0f, 0.6f, 0.7f, 0.6f, 0f),
            ofFloat(View.SCALE_X, 0.7f, 1.3f),
            ofFloat(View.SCALE_Y, 0.7f, 1.3f)
        ).apply {

            doOnEnd { voteAnimationIndicator.isVisible = false }
            start()
        }
    }

    private fun initializeMediaView(): StateFlow<MediaViewState> {
        val activity = requireActivity()
        val uri = buildMediaUri()

        val viewerConfig =
            Config(activity, uri, audio = feedItem.audio, previewInfo = previewInfo, subtitles = feedItem.subtitles)
        val viewer = logger.time("MediaView.newInstance(${uri.baseUri})") {
            MediaViews.newInstance(viewerConfig)
        }

        viewer.tag = ViewerTag

        // remember for later
        this.viewer = viewer

        viewer.wasViewed = {
            doInBackground { seenService.markAsSeen(feedItem.id) }
        }

        registerTapListener(viewer)

        // add views in the correct order (normally first child)
        val idx = views.playerContainer.indexOfChild(views.voteAnimationIndicator)
        views.playerContainer.addView(viewer, idx)

        // Add a container for the children
        val mediaControlsContainer = FrameLayout(requireContext())
        mediaControlsContainer.layoutParams = FrameLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
        )

        // initialize the view state
        val mediaViewState = MutableStateFlow(
            MediaViewState(
                controlsContainer = mediaControlsContainer,
            )
        )

        // add space to the top of the viewer or to the screen to compensate
        // for the action bar.
        val viewerPaddingTop = AndroidUtility.getActionBarContentOffset(activity)
        viewer.updatePadding(top = viewerPaddingTop)

        if (feedItem.width > 0 && feedItem.height > 0) {
            val screenSize = Point().also { activity.windowManager.defaultDisplay.getSize(it) }
            val expectedMediaHeight = screenSize.x * feedItem.height / feedItem.width
            val expectedViewerHeight = expectedMediaHeight + viewerPaddingTop

            logger.debug { "Initialize viewer height to $expectedViewerHeight" }

            mediaViewState.update { previousState ->
                previousState.copy(height = expectedViewerHeight)
            }

            // if we can guess, that the height of the media will be more than the height of the
            // screen, we can directly hide the FAB
            if (expectedMediaHeight > screenSize.y) {
                // fab.hide()
            }
        }

        viewer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val newHeight = viewer.measuredHeight
            val oldHeight = mediaViewState.value.height

            if (newHeight != oldHeight) {
                logger.debug { "Change in viewer height detected, setting height to $oldHeight to $newHeight" }

                mediaViewState.update { previousState ->
                    previousState.copy(height = newHeight)
                }

                if (isVideoFullScreen) {
                    realignFullScreen()
                }
            }
        }

        launchInViewScope {
            viewer.controllerViews().collect { view ->
                logger.debug { "Adding view to media container: $view" }
                mediaControlsContainer.addView(view)
            }
        }

        if (Settings.showContentTypeFlag) {
            // show the little admin triangle
            mediaControlsContainer.background = TriangleDrawable(activity, feedItem.contentType, activity.dp(16))
            mediaControlsContainer.minimumHeight = activity.dp(16)
        }

        launchInViewScope {
            // initialize with view model state
            viewer.videoPauseState.value = model.videoIsPaused

            // but react to updates from view
            viewer.videoPauseState.collect { paused ->
                model.videoIsPaused = paused
            }
        }

        return mediaViewState
    }

    private fun buildMediaUri(): MediaUri {
        // initialize a new viewer fragment
        val uri = MediaUri.of(requireContext(), feedItem)

        if (!uri.isLocalFile && AndroidUtility.isOnMobile(context)) {
            val confirmAll = Settings.confirmPlayOnMobile === Settings.ConfirmOnMobile.ALL
            val confirmVideo = Settings.confirmPlayOnMobile === Settings.ConfirmOnMobile.VIDEO
                    && uri.mediaType !== MediaUri.MediaType.IMAGE

            if (confirmAll || confirmVideo) {
                return uri.withDelay(true)
            }
        }

        return uri
    }

    private val previewInfo: PreviewInfo by lazy {
        val parent = parentFragment
        if (parent is PreviewInfoSource) {
            parent.previewInfoFor(feedItem)?.let { return@lazy it }
        }

        return@lazy PreviewInfo.of(requireContext(), feedItem)
    }

    private fun simulateScroll() {
        if (view != null) {
            views.recyclerView.primaryScrollListener?.onScrolled(views.recyclerView, 0, 0)
        }
    }

    /**
     * Registers a tap listener on the given viewer instance. The listener is used
     * to handle double-tap-to-vote events from the view.
     *
     * @param viewer The viewer to register the tap listener to.
     */
    private fun registerTapListener(viewer: MediaView) {
        if (feedItem.deleted) {
            return
        }

        viewer.tapListener = object : MediaView.TapListener {
            override fun onSingleTap(event: MotionEvent): Boolean {
                executeTapAction(Settings.singleTapAction)
                return true
            }

            override fun onDoubleTap(event: MotionEvent): Boolean {
                executeTapAction(Settings.doubleTapAction)
                return true
            }
        }
    }

    private fun executeTapAction(action: Settings.TapAction) {
        when (action) {
            Settings.TapAction.NONE -> Unit

            Settings.TapAction.FULLSCREEN ->
                if (isVideoFullScreen) {
                    exitFullscreen()
                } else {
                    enterFullscreen()
                }

            Settings.TapAction.UPVOTE ->
                doVoteOnDoubleTap(Vote.UP)

            Settings.TapAction.DOWNVOTE ->
                doVoteOnDoubleTap(Vote.DOWN)

            Settings.TapAction.COLLECT ->
                doCollectOnDoubleTap()
        }
    }

    private fun doVoteOnDoubleTap(targetVote: Vote) {
        launchWhenStarted {
            if (voteService.getItemVote(feedItem.id).first() != targetVote) {
                doVoteFeedItem(targetVote)
            } else {
                doVoteFeedItem(Vote.NEUTRAL)
            }
        }
    }

    private fun doCollectOnDoubleTap() {
        collectClicked()
    }

    private fun collectClicked() {
        doIfAuthorizedHelper.runAuthNoRetry {
            CollectionsSelectionDialog.addToCollection(this@PostFragment, feedItem.id)
        }
    }

    /**
     * If the current post is a loop, we'll check if it is a loop. If it is,
     * we'll handle some playback logic differently.
     */
    // ... rest of file unchanged ...
