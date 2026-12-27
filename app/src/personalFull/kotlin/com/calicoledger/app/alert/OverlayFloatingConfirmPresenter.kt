package com.calicoledger.app.alert

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.calicoledger.app.R
import com.calicoledger.app.data.PendingCapturePreview
import com.calicoledger.app.data.ScreenEnrichOutcome
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.DeduplicationEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class OverlayFloatingConfirmPresenter @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : FloatingConfirmPresenter {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private var currentOverlayView: View? = null
    private var currentTxnId: String? = null
    private var pendingTimeoutRunnable: Runnable? = null
    private var pendingScreenshotRunnable: Runnable? = null
    private var pendingTipHideRunnable: Runnable? = null
    private var isEnrichInFlight: Boolean = false

    override val isFeatureSupported: Boolean = true

    override fun canDrawOverlay(): Boolean = runCatching {
        Settings.canDrawOverlays(context)
    }.getOrDefault(false)

    override fun show(
        preview: PendingCapturePreview,
        onConfirm: (transactionId: String, category: TransactionCategory) -> Unit,
        onDismiss: (transactionId: String) -> Unit,
        onOpenDetail: (transactionId: String) -> Unit,
        onTimeoutWithoutAction: (PendingCapturePreview) -> Unit,
        canSilentScreenshot: Boolean,
        onTriggerScreenEnrich: ((transactionId: String, onResult: (ScreenEnrichOutcome) -> Unit) -> Unit)?,
    ): Boolean {
        val wm = windowManager ?: return false
        if (!canDrawOverlay()) return false

        val showAction = Runnable {
            showCardInternal(
                wm = wm,
                preview = preview,
                overrideTitle = null,
                statusBannerText = null,
                statusBannerSuccess = false,
                onConfirm = onConfirm,
                onDismiss = onDismiss,
                onOpenDetail = onOpenDetail,
                onTimeoutWithoutAction = onTimeoutWithoutAction,
                canSilentScreenshot = canSilentScreenshot,
                onTriggerScreenEnrich = onTriggerScreenEnrich,
            )
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            showAction.run()
        } else {
            mainHandler.post(showAction)
        }
        return true
    }

    override fun dismiss(transactionId: String?) {
        val wm = windowManager ?: return
        val dismissAction = Runnable {
            if (transactionId == null || currentTxnId == transactionId) {
                removeCurrentOverlayLocked(wm)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dismissAction.run()
        } else {
            mainHandler.post(dismissAction)
        }
    }

    private fun showCardInternal(
        wm: WindowManager,
        preview: PendingCapturePreview,
        overrideTitle: String?,
        statusBannerText: String?,
        statusBannerSuccess: Boolean,
        onConfirm: (String, TransactionCategory) -> Unit,
        onDismiss: (String) -> Unit,
        onOpenDetail: (String) -> Unit,
        onTimeoutWithoutAction: (PendingCapturePreview) -> Unit,
        canSilentScreenshot: Boolean,
        onTriggerScreenEnrich: ((String, (ScreenEnrichOutcome) -> Unit) -> Unit)?,
    ) {
        removeCurrentOverlayLocked(wm)
        val isGenericMerchant = DeduplicationEngine.isGenericMerchant(preview.transaction.merchant)
        val autoDismissMs = CaptureAlertRouter.resolveOverlayAutoDismissMs(isGenericMerchant)
        val showScreenshotActions = CaptureAlertRouter.shouldShowSilentScreenshotActions(
            isGenericMerchant = isGenericMerchant,
            canSilentScreenshot = canSilentScreenshot,
        ) && onTriggerScreenEnrich != null

        var bannerViewRef: TextView? = null
        var rootViewRef: View? = null

        val scheduleTimeout: () -> Unit = {
            pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            val timeoutRunnable = Runnable {
                if (currentTxnId == preview.transaction.id) {
                    removeCurrentOverlayLocked(wm)
                    onTimeoutWithoutAction(preview)
                }
            }
            pendingTimeoutRunnable = timeoutRunnable
            mainHandler.postDelayed(timeoutRunnable, autoDismissMs)
        }

        val rootView = buildCardContainer(
            preview = preview,
            overrideTitle = overrideTitle,
            initialBannerText = statusBannerText,
            initialBannerSuccess = statusBannerSuccess,
            showScreenshotActions = showScreenshotActions,
            onBannerViewReady = { bannerViewRef = it },
            onConfirm = { txnId, category ->
                removeCurrentOverlayLocked(wm)
                onConfirm(txnId, category)
            },
            onDismiss = { txnId ->
                removeCurrentOverlayLocked(wm)
                onDismiss(txnId)
            },
            onCloseOnly = {
                removeCurrentOverlayLocked(wm)
                onTimeoutWithoutAction(preview)
            },
            onOpenDetail = { txnId ->
                removeCurrentOverlayLocked(wm)
                onOpenDetail(txnId)
            },
            onCaptureNow = {
                val enrichCallback = onTriggerScreenEnrich ?: return@buildCardContainer
                val cardView = rootViewRef ?: return@buildCardContainer
                if (isEnrichInFlight) return@buildCardContainer
                isEnrichInFlight = true
                pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                cardView.visibility = View.INVISIBLE

                val shotRunnable = Runnable {
                    enrichCallback(preview.transaction.id) { outcome ->
                        mainHandler.post {
                            isEnrichInFlight = false
                            handleEnrichResultFromCard(
                                wm = wm,
                                originalPreview = preview,
                                currentCardView = cardView,
                                bannerView = bannerViewRef,
                                outcome = outcome,
                                scheduleTimeout = scheduleTimeout,
                                onConfirm = onConfirm,
                                onDismiss = onDismiss,
                                onOpenDetail = onOpenDetail,
                                onTimeoutWithoutAction = onTimeoutWithoutAction,
                                canSilentScreenshot = canSilentScreenshot,
                                onTriggerScreenEnrich = onTriggerScreenEnrich,
                            )
                        }
                    }
                }
                pendingScreenshotRunnable = shotRunnable
                mainHandler.postDelayed(shotRunnable, SCREENSHOT_HIDE_DELAY_MS)
            },
            onCollapseToBubble = {
                val enrichCallback = onTriggerScreenEnrich ?: return@buildCardContainer
                showMiniBubbleInternal(
                    wm = wm,
                    preview = preview,
                    onConfirm = onConfirm,
                    onDismiss = onDismiss,
                    onOpenDetail = onOpenDetail,
                    onTimeoutWithoutAction = onTimeoutWithoutAction,
                    canSilentScreenshot = canSilentScreenshot,
                    onTriggerScreenEnrich = enrichCallback,
                )
            },
        )
        rootViewRef = rootView

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = resolveBottomBarOffsetPx(wm) + dp(20)
        }

        val added = runCatching {
            wm.addView(rootView, params)
            true
        }.getOrDefault(false)

        if (added) {
            currentOverlayView = rootView
            currentTxnId = preview.transaction.id
            scheduleTimeout()
        }
    }

    private fun handleEnrichResultFromCard(
        wm: WindowManager,
        originalPreview: PendingCapturePreview,
        currentCardView: View,
        bannerView: TextView?,
        outcome: ScreenEnrichOutcome,
        scheduleTimeout: () -> Unit,
        onConfirm: (String, TransactionCategory) -> Unit,
        onDismiss: (String) -> Unit,
        onOpenDetail: (String) -> Unit,
        onTimeoutWithoutAction: (PendingCapturePreview) -> Unit,
        canSilentScreenshot: Boolean,
        onTriggerScreenEnrich: (String, (ScreenEnrichOutcome) -> Unit) -> Unit,
    ) {
        if (currentOverlayView !== currentCardView) return
        when (outcome) {
            is ScreenEnrichOutcome.Enriched -> {
                showCardInternal(
                    wm = wm,
                    preview = outcome.preview,
                    overrideTitle = "已补全真实商户",
                    statusBannerText = "已补全：${outcome.preview.transaction.merchant}",
                    statusBannerSuccess = true,
                    onConfirm = onConfirm,
                    onDismiss = onDismiss,
                    onOpenDetail = onOpenDetail,
                    onTimeoutWithoutAction = onTimeoutWithoutAction,
                    canSilentScreenshot = canSilentScreenshot,
                    onTriggerScreenEnrich = onTriggerScreenEnrich,
                )
            }

            is ScreenEnrichOutcome.CapturedNew -> {
                showCardInternal(
                    wm = wm,
                    preview = outcome.preview,
                    overrideTitle = "已识别账单详情",
                    statusBannerText = "已识别：${outcome.preview.transaction.merchant}",
                    statusBannerSuccess = true,
                    onConfirm = onConfirm,
                    onDismiss = onDismiss,
                    onOpenDetail = onOpenDetail,
                    onTimeoutWithoutAction = onTimeoutWithoutAction,
                    canSilentScreenshot = canSilentScreenshot,
                    onTriggerScreenEnrich = onTriggerScreenEnrich,
                )
            }

            is ScreenEnrichOutcome.NoBillDetected -> {
                currentCardView.visibility = View.VISIBLE
                applyStatusBanner(bannerView, outcome.messageZh, isSuccess = false)
                scheduleTimeout()
            }

            is ScreenEnrichOutcome.Unavailable -> {
                currentCardView.visibility = View.VISIBLE
                applyStatusBanner(bannerView, outcome.messageZh, isSuccess = false)
                scheduleTimeout()
            }
        }
        // Keep compiler happy about unused ref if needed later.
        @Suppress("UNUSED_EXPRESSION")
        originalPreview
    }

    private fun showMiniBubbleInternal(
        wm: WindowManager,
        preview: PendingCapturePreview,
        onConfirm: (String, TransactionCategory) -> Unit,
        onDismiss: (String) -> Unit,
        onOpenDetail: (String) -> Unit,
        onTimeoutWithoutAction: (PendingCapturePreview) -> Unit,
        canSilentScreenshot: Boolean,
        onTriggerScreenEnrich: (String, (ScreenEnrichOutcome) -> Unit) -> Unit,
    ) {
        removeCurrentOverlayLocked(wm)
        val isDark = isDarkMode()
        val surfaceColor = Color.parseColor(if (isDark) "#241D1A" else "#FFFBF7")
        val primaryColor = Color.parseColor(if (isDark) "#F08A4F" else "#E87A3E")
        val textPrimary = Color.parseColor(if (isDark) "#FAF4EE" else "#2E241F")
        val textSecondary = Color.parseColor(if (isDark) "#B5A395" else "#7C6A5E")
        val borderColor = Color.parseColor(if (isDark) "#463932" else "#EADFD4")

        val rootRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val tipView = TextView(context).apply {
            visibility = View.GONE
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            maxWidth = dp(180)
            elevation = dp(8).toFloat()
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(surfaceColor)
                setStroke(dp(1), Color.parseColor("#F59E0B"))
            }
        }
        rootRow.addView(
            tipView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(8) },
        )

        val bubbleStack = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
        }

        val avatarColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(6), dp(6), dp(2))
        }

        val avatarFrame = FrameLayout(context).apply {
            elevation = dp(8).toFloat()
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(surfaceColor)
                setStroke(dp(2), primaryColor)
            }
        }
        val mascot = ImageView(context).apply {
            setImageResource(R.drawable.calico_mascot_cheer)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
        }
        avatarFrame.addView(mascot, FrameLayout.LayoutParams(dp(48), dp(48)))
        avatarColumn.addView(avatarFrame, LinearLayout.LayoutParams(dp(54), dp(54)))

        val labelPill = TextView(context).apply {
            text = "拍凭证"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            typeface = Typeface.DEFAULT_BOLD
            elevation = dp(9).toFloat()
            setPadding(dp(7), dp(2), dp(7), dp(2))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(primaryColor)
                setStroke(dp(1), Color.WHITE)
            }
        }
        avatarColumn.addView(
            labelPill,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = -dp(8) },
        )

        bubbleStack.addView(
            avatarColumn,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        val closeBadge = TextView(context).apply {
            text = "×"
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            elevation = dp(10).toFloat()
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(surfaceColor)
                setStroke(dp(1), borderColor)
            }
            setOnClickListener {
                removeCurrentOverlayLocked(wm)
                onTimeoutWithoutAction(preview)
            }
        }
        bubbleStack.addView(
            closeBadge,
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END),
        )
        rootRow.addView(bubbleStack)

        val screenHeight = resolveScreenHeightPx(wm)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(8)
            y = (screenHeight * 0.56f).toInt().coerceIn(dp(80), (screenHeight - dp(140)).coerceAtLeast(dp(80)))
        }

        val showBubbleTip: (String) -> Unit = { message ->
            pendingTipHideRunnable?.let { mainHandler.removeCallbacks(it) }
            tipView.text = message
            tipView.visibility = View.VISIBLE
            val hideRunnable = Runnable {
                tipView.visibility = View.GONE
            }
            pendingTipHideRunnable = hideRunnable
            mainHandler.postDelayed(hideRunnable, BUBBLE_TIP_DURATION_MS)
        }

        val triggerBubbleCapture: () -> Unit = {
            if (!isEnrichInFlight) {
                isEnrichInFlight = true
                pendingTipHideRunnable?.let { mainHandler.removeCallbacks(it) }
                tipView.visibility = View.GONE
                rootRow.visibility = View.INVISIBLE

                val shotRunnable = Runnable {
                    onTriggerScreenEnrich(preview.transaction.id) { outcome ->
                        mainHandler.post {
                            isEnrichInFlight = false
                            if (currentOverlayView !== rootRow) return@post
                            when (outcome) {
                                is ScreenEnrichOutcome.Enriched -> {
                                    showCardInternal(
                                        wm = wm,
                                        preview = outcome.preview,
                                        overrideTitle = "已补全真实商户",
                                        statusBannerText = "已补全：${outcome.preview.transaction.merchant}",
                                        statusBannerSuccess = true,
                                        onConfirm = onConfirm,
                                        onDismiss = onDismiss,
                                        onOpenDetail = onOpenDetail,
                                        onTimeoutWithoutAction = onTimeoutWithoutAction,
                                        canSilentScreenshot = canSilentScreenshot,
                                        onTriggerScreenEnrich = onTriggerScreenEnrich,
                                    )
                                }

                                is ScreenEnrichOutcome.CapturedNew -> {
                                    showCardInternal(
                                        wm = wm,
                                        preview = outcome.preview,
                                        overrideTitle = "已识别账单详情",
                                        statusBannerText = "已识别：${outcome.preview.transaction.merchant}",
                                        statusBannerSuccess = true,
                                        onConfirm = onConfirm,
                                        onDismiss = onDismiss,
                                        onOpenDetail = onOpenDetail,
                                        onTimeoutWithoutAction = onTimeoutWithoutAction,
                                        canSilentScreenshot = canSilentScreenshot,
                                        onTriggerScreenEnrich = onTriggerScreenEnrich,
                                    )
                                }

                                is ScreenEnrichOutcome.NoBillDetected -> {
                                    rootRow.visibility = View.VISIBLE
                                    showBubbleTip("未识别到凭证，请打开账单详情页再点小猫")
                                }

                                is ScreenEnrichOutcome.Unavailable -> {
                                    rootRow.visibility = View.VISIBLE
                                    showBubbleTip(outcome.messageZh)
                                }
                            }
                        }
                    }
                }
                pendingScreenshotRunnable = shotRunnable
                mainHandler.postDelayed(shotRunnable, SCREENSHOT_HIDE_DELAY_MS)
            }
        }

        // Allow vertical dragging along right edge while preserving quick tap to capture.
        var initialY = 0
        var initialTouchY = 0f
        var moved = false
        val touchSlop = dp(8)
        avatarColumn.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = event.rawY
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val deltaY = (event.rawY - initialTouchY).toInt()
                    if (abs(deltaY) > touchSlop) {
                        moved = true
                    }
                    if (moved) {
                        params.y = (initialY + deltaY)
                            .coerceIn(dp(64), (screenHeight - dp(120)).coerceAtLeast(dp(64)))
                        runCatching { wm.updateViewLayout(rootRow, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        triggerBubbleCapture()
                    }
                    true
                }

                else -> false
            }
        }

        val added = runCatching {
            wm.addView(rootRow, params)
            true
        }.getOrDefault(false)

        if (added) {
            currentOverlayView = rootRow
            currentTxnId = preview.transaction.id
            val expireRunnable = Runnable {
                if (currentTxnId == preview.transaction.id) {
                    removeCurrentOverlayLocked(wm)
                    onTimeoutWithoutAction(preview)
                }
            }
            pendingTimeoutRunnable = expireRunnable
            mainHandler.postDelayed(expireRunnable, CaptureAlertRouter.MINI_BUBBLE_EXPIRE_MS)
        }
    }

    private fun removeCurrentOverlayLocked(wm: WindowManager) {
        pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingTimeoutRunnable = null
        pendingScreenshotRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingScreenshotRunnable = null
        pendingTipHideRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingTipHideRunnable = null
        isEnrichInFlight = false
        currentOverlayView?.let { view ->
            runCatching { wm.removeViewImmediate(view) }
        }
        currentOverlayView = null
        currentTxnId = null
    }

    private fun applyStatusBanner(bannerView: TextView?, message: String, isSuccess: Boolean) {
        val view = bannerView ?: return
        val accent = if (isSuccess) Color.parseColor("#10B981") else Color.parseColor("#D97706")
        val bgAlpha = if (isDarkMode()) 48 else 26
        view.text = message
        view.setTextColor(accent)
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(Color.argb(bgAlpha, Color.red(accent), Color.green(accent), Color.blue(accent)))
            setStroke(dp(1), Color.argb(80, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }
        view.visibility = View.VISIBLE
    }

    private fun buildCardContainer(
        preview: PendingCapturePreview,
        overrideTitle: String?,
        initialBannerText: String?,
        initialBannerSuccess: Boolean,
        showScreenshotActions: Boolean,
        onBannerViewReady: (TextView) -> Unit,
        onConfirm: (String, TransactionCategory) -> Unit,
        onDismiss: (String) -> Unit,
        onCloseOnly: () -> Unit,
        onOpenDetail: (String) -> Unit,
        onCaptureNow: () -> Unit,
        onCollapseToBubble: () -> Unit,
    ): View {
        val txn = preview.transaction
        val isDark = isDarkMode()
        val isGenericMerchant = DeduplicationEngine.isGenericMerchant(txn.merchant)

        val surfaceColor = Color.parseColor(if (isDark) "#241D1A" else "#FFFBF7")
        val borderColor = Color.parseColor(if (isDark) "#352B26" else "#EBE3DA")
        val primaryColor = Color.parseColor(if (isDark) "#F08A4F" else "#E87A3E")
        val textPrimary = Color.parseColor(if (isDark) "#FAF4EE" else "#2E241F")
        val textSecondary = Color.parseColor(if (isDark) "#B5A395" else "#7C6A5E")
        val chipBgColor = Color.parseColor(if (isDark) "#2E251F" else "#F3ECE4")
        val incomeColor = Color.parseColor("#10B981")

        var selectedCategory = TransactionCategory.normalizeExistingForDirection(txn.category, txn.isExpense)

        val outer = FrameLayout(context).apply {
            setPadding(dp(16), 0, dp(16), 0)
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dp(10).toFloat()
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(surfaceColor)
                setStroke(dp(1), borderColor)
            }
        }

        // Header row: mascot + title + close button
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mascot = ImageView(context).apply {
            setImageResource(R.drawable.calico_mascot_cheer)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                }
            }
        }
        headerRow.addView(mascot, LinearLayout.LayoutParams(dp(32), dp(32)))

        val titleText = overrideTitle ?: when {
            preview.isMerged -> "已自动合并去重"
            txn.isExpense -> "咻！小三花帮你叼回一笔消费"
            else -> "小三花帮你记下一笔入账"
        }
        val titleView = TextView(context).apply {
            text = titleText
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), 0, dp(8), 0)
        }
        headerRow.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn = TextView(context).apply {
            text = "×"
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            setOnClickListener { onCloseOnly() }
        }
        headerRow.addView(closeBtn, LinearLayout.LayoutParams(dp(30), dp(30)))
        card.addView(headerRow)

        // Optional inline status feedback banner (green on enriched, amber on retry hint)
        val bannerView = TextView(context).apply {
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        onBannerViewReady(bannerView)
        if (!initialBannerText.isNullOrBlank()) {
            applyStatusBanner(bannerView, initialBannerText, initialBannerSuccess)
        }
        card.addView(
            bannerView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) },
        )

        // Amount row (tap to open full detail in MainActivity)
        val amountRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(2))
            setOnClickListener { onOpenDetail(txn.id) }
        }
        val signedAmount = "${if (txn.isExpense) "-" else "+"}${txn.primaryAmount.toDisplayString()}"
        val amountView = TextView(context).apply {
            text = signedAmount
            setTextColor(if (txn.isExpense) textPrimary else incomeColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            typeface = Typeface.DEFAULT_BOLD
            fontFeatureSettings = "tnum"
        }
        amountRow.addView(amountView)

        if (txn.originalCurrency != txn.primaryCurrency) {
            val origText = MoneyAmount(txn.originalAmountMinor, txn.originalCurrency).toDisplayString()
            val fxPill = TextView(context).apply {
                text = "原币 $origText，汇率 ${txn.fxRateSnapshot}"
                setTextColor(primaryColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                typeface = Typeface.DEFAULT_BOLD
                fontFeatureSettings = "tnum"
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(999).toFloat()
                    setColor(Color.argb(26, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)))
                }
            }
            val pillParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(8) }
            amountRow.addView(fxPill, pillParams)
        }
        card.addView(amountRow)

        // Merchant & account line (no middle dots)
        val infoView = TextView(context).apply {
            text = "${txn.merchant}  ${txn.account}"
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, if (isGenericMerchant) dp(4) else dp(8))
            setOnClickListener { onOpenDetail(txn.id) }
        }
        card.addView(infoView)

        if (isGenericMerchant) {
            val guideText = TextView(context).apply {
                text = "短信未含具体商户，打开支付凭证页后可一键补全"
                setTextColor(primaryColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                setPadding(0, 0, 0, dp(6))
            }
            card.addView(guideText)

            if (showScreenshotActions) {
                val enrichRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(8))
                }
                val capturePill = TextView(context).apply {
                    text = "截屏补全"
                    setTextColor(primaryColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(999).toFloat()
                        setColor(Color.argb(24, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)))
                        setStroke(dp(1), primaryColor)
                    }
                    setOnClickListener { onCaptureNow() }
                }
                val bubblePill = TextView(context).apply {
                    text = "去凭证页再拍"
                    setTextColor(textSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(999).toFloat()
                        setColor(chipBgColor)
                    }
                    setOnClickListener { onCollapseToBubble() }
                }
                enrichRow.addView(
                    capturePill,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginEnd = dp(8) },
                )
                enrichRow.addView(
                    bubblePill,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
                card.addView(enrichRow)
            } else {
                val hintPill = TextView(context).apply {
                    text = "点此补充真实商户 ›"
                    setTextColor(primaryColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(999).toFloat()
                        setColor(Color.argb(24, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)))
                    }
                    setOnClickListener { onOpenDetail(txn.id) }
                }
                val hintLp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(8) }
                card.addView(hintPill, hintLp)
            }
        }

        // Quick category chips
        val baseCategories = if (txn.isExpense) {
            listOf(
                TransactionCategory.FOOD,
                TransactionCategory.TRANSPORT,
                TransactionCategory.SHOPPING,
                TransactionCategory.DAILY,
                TransactionCategory.ENTERTAINMENT,
                TransactionCategory.OTHER,
            )
        } else {
            TransactionCategory.incomeCategories
        }
        val categories = if (selectedCategory in baseCategories) {
            baseCategories
        } else {
            listOf(selectedCategory) + baseCategories
        }
        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val chipViews = mutableMapOf<TransactionCategory, TextView>()

        fun refreshChips() {
            chipViews.forEach { (cat, view) ->
                val active = cat == selectedCategory
                view.setTextColor(if (active) Color.WHITE else textSecondary)
                view.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                view.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(999).toFloat()
                    setColor(if (active) primaryColor else chipBgColor)
                }
            }
        }

        categories.forEach { cat ->
            val chip = TextView(context).apply {
                text = cat.displayNameZh
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(11), dp(5), dp(11), dp(5))
                setOnClickListener {
                    selectedCategory = cat
                    refreshChips()
                }
            }
            chipViews[cat] = chip
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = dp(6) }
            chipRow.addView(chip, lp)
        }
        refreshChips()
        chipScroll.addView(chipRow)
        card.addView(chipScroll)

        // Action buttons row
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        val dismissBtn = TextView(context).apply {
            text = "放过这笔"
            setTextColor(textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(chipBgColor)
            }
            setOnClickListener { onDismiss(txn.id) }
        }
        val confirmBtn = TextView(context).apply {
            text = "确认入账"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(primaryColor)
            }
            setOnClickListener { onConfirm(txn.id, selectedCategory) }
        }

        btnRow.addView(
            dismissBtn,
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(8) },
        )
        btnRow.addView(
            confirmBtn,
            LinearLayout.LayoutParams(0, dp(38), 1.3f),
        )
        card.addView(btnRow)

        outer.addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        return outer
    }

    private fun isDarkMode(): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun resolveBottomBarOffsetPx(wm: WindowManager): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                wm.currentWindowMetrics.windowInsets
                    .getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
            }.getOrDefault(dp(24))
        } else {
            dp(24)
        }
    }

    private fun resolveScreenHeightPx(wm: WindowManager): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { wm.currentWindowMetrics.bounds.height() }.getOrDefault(context.resources.displayMetrics.heightPixels)
        } else {
            context.resources.displayMetrics.heightPixels
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    private companion object {
        const val SCREENSHOT_HIDE_DELAY_MS = 180L
        const val BUBBLE_TIP_DURATION_MS = 3_000L
    }
}
