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
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.DeduplicationEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OverlayFloatingConfirmPresenter @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : FloatingConfirmPresenter {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private var currentOverlayView: View? = null
    private var currentTxnId: String? = null
    private var pendingTimeoutRunnable: Runnable? = null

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
    ): Boolean {
        val wm = windowManager ?: return false
        if (!canDrawOverlay()) return false

        val showAction = Runnable {
            removeCurrentOverlayLocked(wm)
            val rootView = buildCardContainer(
                preview = preview,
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
            )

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
                val timeoutRunnable = Runnable {
                    if (currentTxnId == preview.transaction.id) {
                        removeCurrentOverlayLocked(wm)
                        onTimeoutWithoutAction(preview)
                    }
                }
                pendingTimeoutRunnable = timeoutRunnable
                mainHandler.postDelayed(timeoutRunnable, AUTO_DISMISS_DELAY_MS)
            }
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

    private fun removeCurrentOverlayLocked(wm: WindowManager) {
        pendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingTimeoutRunnable = null
        currentOverlayView?.let { view ->
            runCatching { wm.removeViewImmediate(view) }
        }
        currentOverlayView = null
        currentTxnId = null
    }

    private fun buildCardContainer(
        preview: PendingCapturePreview,
        onConfirm: (String, TransactionCategory) -> Unit,
        onDismiss: (String) -> Unit,
        onCloseOnly: () -> Unit,
        onOpenDetail: (String) -> Unit,
    ): View {
        val txn = preview.transaction
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val surfaceColor = Color.parseColor(if (isDark) "#241D1A" else "#FFFBF7")
        val borderColor = Color.parseColor(if (isDark) "#352B26" else "#EBE3DA")
        val primaryColor = Color.parseColor(if (isDark) "#F08A4F" else "#E87A3E")
        val textPrimary = Color.parseColor(if (isDark) "#FAF4EE" else "#2E241F")
        val textSecondary = Color.parseColor(if (isDark) "#B5A395" else "#7C6A5E")
        val chipBgColor = Color.parseColor(if (isDark) "#2E251F" else "#F3ECE4")
        val incomeColor = Color.parseColor("#10B981")

        var selectedCategory = txn.category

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

        val titleText = when {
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
            setPadding(0, dp(2), 0, if (DeduplicationEngine.isGenericMerchant(txn.merchant)) dp(4) else dp(8))
            setOnClickListener { onOpenDetail(txn.id) }
        }
        card.addView(infoView)

        if (DeduplicationEngine.isGenericMerchant(txn.merchant)) {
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

        // Quick category chips
        val baseCategories = listOf(
            TransactionCategory.FOOD,
            TransactionCategory.TRANSPORT,
            TransactionCategory.SHOPPING,
            TransactionCategory.DAILY,
            TransactionCategory.ENTERTAINMENT,
            TransactionCategory.OTHER,
        )
        val categories = if (txn.category in baseCategories) baseCategories else listOf(txn.category) + baseCategories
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

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    private companion object {
        const val AUTO_DISMISS_DELAY_MS = 15_000L
    }
}
