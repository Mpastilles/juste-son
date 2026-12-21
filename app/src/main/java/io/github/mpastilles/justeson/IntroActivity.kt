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
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.mpastilles.justeson.ui.IntroIllustrationView
import io.github.mpastilles.justeson.ui.add
import io.github.mpastilles.justeson.ui.asPrimary
import io.github.mpastilles.justeson.ui.asTextButton
import io.github.mpastilles.justeson.ui.button
import io.github.mpastilles.justeson.ui.col
import io.github.mpastilles.justeson.ui.dp
import io.github.mpastilles.justeson.ui.label
import kotlin.math.abs

/**
 * Intro (D49): a few pages with animated diagrams that explain how the app works. Shown once, on the
 * first launch (also to users updating from a version without it), and again from Settings.
 * Navigation: Next / Skip, horizontal swipe, Back goes to the previous page.
 */
class IntroActivity : LocalizedActivity() {
    private var page = 0
    private lateinit var title: TextView
    private lateinit var body: TextView
    private lateinit var illus: IntroIllustrationView
    private lateinit var dots: TextView
    private lateinit var next: Button
    private lateinit var scroll: ScrollView
    private var backCallback: Any? = null
    private lateinit var swipe: GestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Marked as seen right away: closing it in any way never brings it back by itself.
        markSeen(this)
        page = savedInstanceState?.getInt(KEY_PAGE) ?: 0

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        title = label(size = 24f, bold = true)
        illus = IntroIllustrationView(this)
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
        val skip = button(R.string.intro_skip) { finish() }.also { it.asTextButton() }
        dots = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 14f
            setTextColor(col(R.color.js_accent))
        }
        next = button(R.string.intro_next) { go(page + 1) }.also { it.asPrimary() }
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
                if (dx < 0) { if (page < PAGES.lastIndex) go(page + 1) } else if (page > 0) go(page - 1)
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
        if (target > PAGES.lastIndex) { finish(); return }
        page = target.coerceIn(0, PAGES.lastIndex)
        show(animate = true)
    }

    private fun show(animate: Boolean) {
        val (t, b) = PAGES[page]
        title.setText(t)
        body.setText(b)
        illus.page = page
        next.setText(if (page == PAGES.lastIndex) R.string.intro_start else R.string.intro_next)
        dots.text = PAGES.indices.joinToString(" ") { if (it == page) "●" else "○" }
        dots.contentDescription = getString(R.string.intro_page, page + 1, PAGES.size)
        scroll.scrollTo(0, 0)
        if (animate && ValueAnimator.areAnimatorsEnabled()) {
            scroll.alpha = 0f
            scroll.animate().alpha(1f).setDuration(200).start()
        }
        updateBack()
    }

    /** Android 13+: Back goes to the previous page while there is one, otherwise closes the intro. */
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
        private const val PREFS = "intro"
        private const val KEY_SEEN = "seen"
        private const val KEY_PAGE = "page"

        /** (title, text) of each page; the illustration follows the index. */
        private val PAGES = listOf(
            R.string.intro_title_0 to R.string.intro_text_0,
            R.string.intro_title_1 to R.string.intro_text_1,
            R.string.intro_title_2 to R.string.intro_text_2,
            R.string.intro_title_3 to R.string.intro_text_3,
            R.string.intro_title_4 to R.string.intro_text_4,
        )

        fun seen(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SEEN, false)

        private fun markSeen(context: Context) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SEEN, true).apply()

        fun show(context: Context) = context.startActivity(Intent(context, IntroActivity::class.java))
    }
}
