// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.imports.ImportLogic
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.ui.GuideIllustrationView
import io.github.mpastilles.justeson.ui.GuideIllustrationView.Scene
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.col
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import kotlin.math.abs

/**
 * One page of a guide: title, short text (a sentence or two, the same in both modes since D55) and animated
 * diagram.
 */
class GuidePage(val title: Int, val text: Int, val scene: Scene)

/**
 * The guides (D49, D50): the intro of the app (5 pages) and one page for each screen of the home and each
 * step of a measurement, shown the first time the screen opens (except DEVICES,
 * already in the intro) and again from the "?" next to its title.
 * Each guide remembers on its own that it has been seen.
 */
enum class Guide(vararg val pages: GuidePage) {
    APP(
        GuidePage(R.string.intro_title_0, R.string.intro_text_0, Scene.APP),
        GuidePage(R.string.intro_title_1, R.string.intro_text_1, Scene.MEASURE),
        GuidePage(R.string.intro_title_2, R.string.intro_text_2, Scene.CORRECT),
        GuidePage(R.string.intro_title_3, R.string.intro_text_3, Scene.DEVICES),
        GuidePage(R.string.intro_title_4, R.string.intro_text_4, Scene.PRIVACY),
    ),
    PLACEMENT_ROOM(GuidePage(R.string.guide_placement_room_title, R.string.guide_placement_room_text, Scene.PLACEMENT_ROOM)),
    PLACEMENT_CAR(GuidePage(R.string.guide_placement_car_title, R.string.guide_placement_car_text, Scene.PLACEMENT_CAR)),
    LEVEL(GuidePage(R.string.guide_level_title, R.string.guide_level_text, Scene.LEVEL)),
    POINTS_ROOM(GuidePage(R.string.guide_points_room_title, R.string.guide_points_room_text, Scene.POINTS_ROOM)),
    POINTS_CAR(GuidePage(R.string.guide_points_car_title, R.string.guide_points_car_text, Scene.POINTS_CAR)),
    DEVICES(GuidePage(R.string.guide_devices_title, R.string.guide_devices_text, Scene.DEVICES)),
    IMPORT(GuidePage(R.string.guide_import_title, R.string.guide_import_text, Scene.IMPORT)),
    SETTINGS(GuidePage(R.string.guide_settings_title, R.string.guide_settings_text, Scene.BACKUP)),
    DEVICE(GuidePage(R.string.guide_device_title, R.string.guide_device_text, Scene.PROFILES)),
    PROFILE(
        GuidePage(R.string.guide_curves_title, R.string.guide_curves_text, Scene.CURVES),
        GuidePage(R.string.guide_tune_title, R.string.guide_tune_text, Scene.TUNE),
        GuidePage(R.string.guide_target_title, R.string.guide_target_text, Scene.TARGET),
        GuidePage(R.string.guide_filters_title, R.string.guide_filters_text, Scene.FILTERS),
        GuidePage(R.string.guide_verify_title, R.string.guide_verify_text, Scene.VERIFY),
    ),

    /** Headphone measurement just imported, before saving: its curves, its targets, listening and saving. */
    HEADPHONES(
        GuidePage(R.string.guide_hp_curves_title, R.string.guide_hp_curves_text, Scene.HP_CURVES),
        GuidePage(R.string.guide_hp_target_title, R.string.guide_hp_target_text, Scene.HP_TARGET),
        GuidePage(R.string.guide_hp_save_title, R.string.guide_hp_save_text, Scene.HP_SAVE),
    ),

    /** Same for a ready-made profile (ParametricEQ): no measurement, no target to choose. */
    HEADPHONES_READY(
        GuidePage(R.string.guide_hp_ready_title, R.string.guide_hp_ready_text, Scene.HP_READY),
        GuidePage(R.string.guide_hp_save_title, R.string.guide_hp_save_text, Scene.HP_SAVE),
    ),

    /** Profile screen of an imported profile, only behind its "?": nothing about the room, the car or verifying. */
    HEADPHONE_PROFILE(
        GuidePage(R.string.guide_hp_curves_title, R.string.guide_hp_curves_text, Scene.HP_CURVES),
        GuidePage(R.string.guide_tune_title, R.string.guide_tune_text, Scene.TUNE),
        GuidePage(R.string.guide_hp_target_title, R.string.guide_hp_target_text, Scene.HP_TARGET),
        GuidePage(R.string.guide_filters_title, R.string.guide_filters_text, Scene.FILTERS),
    ),
    HEADPHONE_PROFILE_READY(
        GuidePage(R.string.guide_tune_title, R.string.guide_tune_text, Scene.TUNE),
        GuidePage(R.string.guide_filters_title, R.string.guide_filters_text, Scene.FILTERS),
    );

    companion object {
        /** Guide of the profile screen for [c]; the room guide when nothing is known yet. */
        fun forProfile(c: Correction?): Guide = when {
            c == null || c.mode != MeasureMode.IMPORT -> PROFILE
            ImportLogic.isProfileOnly(c) -> HEADPHONE_PROFILE_READY
            else -> HEADPHONE_PROFILE
        }
    }
}

/**
 * Shows a [Guide]: Next / Skip with page dots for several pages, a single "Got it" for one page; horizontal
 * swipe; Back goes to the previous page.
 */
class GuideActivity : LocalizedActivity() {
    private lateinit var guide: Guide
    private var page = 0
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var illus: GuideIllustrationView
    private lateinit var dots: TextView
    private lateinit var next: Button
    private lateinit var scroll: ScrollView
    private var backCallback: Any? = null
    private lateinit var swipe: GestureDetector

    private val pages get() = guide.pages

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        guide = runCatching { Guide.valueOf(intent.getStringExtra(EXTRA_GUIDE) ?: "") }.getOrDefault(Guide.APP)
        // Marked as seen right away: closing it in any way never brings it back by itself.
        markSeen(this, guide)
        page = (savedInstanceState?.getInt(KEY_PAGE) ?: 0).coerceIn(0, pages.lastIndex)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        title = label(size = 24f, bold = true)
        illus = GuideIllustrationView(this)
        body = label()
        content.add(title)
        content.add(illus, 16)
        content.add(body, 16)
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(16), dp(16))
        }
        val single = pages.size == 1
        val skip = button(R.string.intro_skip) { finish() }.also { it.asTextButton() }
        dots = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(col(R.color.js_accent))
        }
        next = button(R.string.intro_next) { go(page + 1) }.also { it.asPrimary() }
        if (single) skip.visibility = View.INVISIBLE
        bar.addView(skip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        bar.addView(dots, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(next, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(col(R.color.js_bg))
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // System bars and notch (edge to edge enforced from Android 15).
            setOnApplyWindowInsetsListener { v, ins ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val i = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(i.left, i.top, i.right, i.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
                }
                ins
            }
        }
        swipe = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dx = e2.x - (e1?.x ?: return false)
                val dy = e2.y - e1.y
                if (abs(dx) < dp(64) || abs(dx) < abs(dy) * 1.5f) return false
                if (dx < 0) { if (page < pages.lastIndex) go(page + 1) } else if (page > 0) go(page - 1)
                return true
            }
        })
        setContentView(root)
        show(animate = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PAGE, page)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        swipe.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    /**
     * Back goes to the previous page. Until Android 15 (without the predictive back opt-in) Back arrives as a
     * key; from Android 16 it only reaches the callback of [updateBack], never both.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && page > 0) { go(page - 1); return true }
        return super.onKeyDown(keyCode, event)
    }

    private fun go(target: Int) {
        if (target > pages.lastIndex) { finish(); return }
        page = target.coerceIn(0, pages.lastIndex)
        show(animate = true)
    }

    private fun show(animate: Boolean) {
        val p = pages[page]
        title.setText(p.title)
        body.setText(p.text)
        illus.scene = p.scene
        val last = page == pages.lastIndex
        next.setText(
            when {
                pages.size == 1 -> R.string.guide_ok
                last -> if (guide == Guide.APP) R.string.intro_start else R.string.guide_ok
                else -> R.string.intro_next
            },
        )
        if (pages.size > 1) {
            dots.text = pages.indices.joinToString(" ") { if (it == page) "●" else "○" }
            dots.contentDescription = getString(R.string.intro_page, page + 1, pages.size)
        }
        scroll.scrollTo(0, 0)
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            scroll.alpha = 0f
            scroll.animate().alpha(1f).setDuration(200).start()
        }
        updateBack()
    }

    /** Android 13+: Back goes to the previous page while there is one, otherwise closes the guide. */
    private fun updateBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val wanted = page > 0
        val cb = backCallback as OnBackInvokedCallback?
        if (wanted && cb == null) {
            val created = OnBackInvokedCallback { if (page > 0) go(page - 1) }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, created)
            backCallback = created
        } else if (!wanted && cb != null) {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb)
            backCallback = null
        }
    }

    companion object {
        private const val PREFS = "guides"
        private const val KEY_PAGE = "page"
        private const val EXTRA_GUIDE = "guide"

        fun seen(context: Context, guide: Guide = Guide.APP): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(guide.name, false)

        private fun markSeen(context: Context, guide: Guide) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(guide.name, true).apply()

        fun show(context: Context, guide: Guide = Guide.APP) =
            context.startActivity(Intent(context, GuideActivity::class.java).putExtra(EXTRA_GUIDE, guide.name))

        /** Shows [guide] if it has never been seen. */
        fun showOnce(context: Context, guide: Guide) {
            if (!seen(context, guide)) show(context, guide)
        }

        /** "Show the explanation again" text button, for the screen that [guide] explains. */
        /**
         * [title] with a "?" icon at its end that shows [guide] again (D55: replaces the "Show the explanation
         * again" text button, one line less on each screen).
         */
        fun withHelp(title: TextView, guide: () -> Guide): View {
            val c = title.context
            val help = android.widget.ImageButton(c).apply {
                setImageResource(R.drawable.ic_help)
                imageTintList = android.content.res.ColorStateList.valueOf(c.col(R.color.js_accent))
                val v = android.util.TypedValue()
                c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, v, true)
                setBackgroundResource(v.resourceId)
                contentDescription = c.getString(R.string.guide_review)
                setOnClickListener { show(c, guide()) }
            }
            return LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(help, LinearLayout.LayoutParams(c.dp(48), c.dp(48)))
            }
        }

        fun reviewButton(context: Context, guide: () -> Guide): Button =
            context.button(R.string.guide_review) { show(context, guide()) }.also { it.asTextButton() }
    }
}
