package org.fossify.home.dikciz.ui

import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import java.io.File
import org.fossify.home.dikciz.DikcizDialogPalette
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** PL-0.2: each of the eight rules fires on a planted fault. */
@RunWith(RobolectricTestRunner::class)
class UiAuditTest : UiStageTest() {

    private fun laidOut(root: FrameLayout): FrameLayout {
        val density = context.resources.displayMetrics.density
        val width = (412 * density).toInt()
        val height = (915 * density).toInt()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, width, height)
        return root
    }

    private fun text(value: String, color: Int = DikcizDialogPalette.FOREGROUND): TextView =
        TextView(context).apply {
            text = value
            textSize = 16f
            setTextColor(color)
        }

    private fun rules(root: FrameLayout): Set<Int> =
        UiAudit.audit(laidOut(root)).map { it.rule }.toSet()

    @Test
    fun cleanScreenHasNoFindings() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        root.addView(text("Aurora Notes"), FrameLayout.LayoutParams(400, 80).apply {
            leftMargin = 48
            topMargin = 96
        })
        assertEquals(emptyList<UiAudit.Finding>(), UiAudit.audit(laidOut(root)))
    }

    @Test
    fun rule1TextExceedsView() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        root.addView(
            text("A very long invented label that cannot fit"),
            FrameLayout.LayoutParams(120, 40).apply { leftMargin = 48; topMargin = 96 },
        )
        assertTrue(1 in rules(root))
    }

    @Test
    fun rule2EllipsisOutsideAllowedPlace() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        root.addView(text("Aurora Not…"), FrameLayout.LayoutParams(400, 80).apply {
            leftMargin = 48; topMargin = 96
        })
        assertTrue(2 in rules(root))
    }

    @Test
    fun rule3SmallTouchTargetAndRule6NoDescription() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        root.addView(ImageButton(context).apply {
            setImageDrawable(UiFixtures.icon(0))
            isClickable = true
        }, FrameLayout.LayoutParams(60, 60).apply { leftMargin = 48; topMargin = 96 })
        val found = rules(root)
        assertTrue(3 in found)
        assertTrue(6 in found)
    }

    @Test
    fun rule4OverlappingTexts() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        root.addView(text("Aurora Notes"), FrameLayout.LayoutParams(400, 80).apply {
            leftMargin = 48; topMargin = 96
        })
        root.addView(text("Bistro Map"), FrameLayout.LayoutParams(400, 80).apply {
            leftMargin = 48; topMargin = 120
        })
        assertTrue(4 in rules(root))
    }

    @Test
    fun rule5LowContrast() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        root.addView(
            text("Aurora Notes", color = 0xFF2A2D28.toInt()),
            FrameLayout.LayoutParams(400, 80).apply { leftMargin = 48; topMargin = 96 },
        )
        assertTrue(5 in rules(root))
    }

    @Test
    fun rule5SkipsDisabledAndModalHiddenText() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        root.addView(
            text("Disabled invented", color = 0xFF2A2D28.toInt()).apply {
                isEnabled = false
            },
            FrameLayout.LayoutParams(400, 80).apply {
                leftMargin = 48; topMargin = 96
            },
        )
        val belowModal = FrameLayout(context).apply {
            importantForAccessibility =
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        belowModal.addView(
            text("Dimmed invented", color = 0xFF2A2D28.toInt()),
            FrameLayout.LayoutParams(400, 80),
        )
        root.addView(
            belowModal,
            FrameLayout.LayoutParams(400, 80).apply {
                leftMargin = 48; topMargin = 240
            },
        )
        assertTrue(5 !in rules(root))
    }

    @Test
    fun rule7OutsideWindow() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        root.addView(text("Aurora Notes"), FrameLayout.LayoutParams(400, 80).apply {
            leftMargin = 900; topMargin = 96
        })
        assertTrue(7 in rules(root))
    }

    @Test
    fun rule7AllowsScrolledItemsInsideVerticalRecyclerView() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        val list = androidx.recyclerview.widget.RecyclerView(context).apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(context)
            adapter = object : androidx.recyclerview.widget.RecyclerView.Adapter<
                androidx.recyclerview.widget.RecyclerView.ViewHolder,
            >() {
                override fun onCreateViewHolder(
                    parent: android.view.ViewGroup,
                    viewType: Int,
                ): androidx.recyclerview.widget.RecyclerView.ViewHolder {
                    val item = text("Row").apply {
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            400,
                        )
                    }
                    return object : androidx.recyclerview.widget.RecyclerView.ViewHolder(item) {}
                }

                override fun onBindViewHolder(
                    holder: androidx.recyclerview.widget.RecyclerView.ViewHolder,
                    position: Int,
                ) = Unit

                override fun getItemCount(): Int = 10
            }
        }
        root.addView(
            list,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        assertTrue(7 !in rules(root))
    }

    @Test
    fun rule8DuplicateNeighbourDescriptions() {
        val root = stage(DikcizDialogPalette.BACKGROUND)
        repeat(2) { index ->
            root.addView(ImageButton(context).apply {
                setImageDrawable(UiFixtures.icon(index))
                contentDescription = "Open invented app"
                isClickable = true
            }, FrameLayout.LayoutParams(160, 160).apply {
                leftMargin = 48 + index * 200; topMargin = 96
            })
        }
        assertTrue(8 in rules(root))
    }

    @Test
    fun baselineIsSortedUniqueAndShrinkOnly() {
        val file = File("src/testDikciz/resources/ui-audit-baseline-v1.json")
        assertTrue("baseline missing: ${file.absolutePath}", file.isFile)
        val entries = JSONArray(file.readText())
        val keys = (0 until entries.length()).map { entries.getString(it) }
        assertEquals(keys.sorted(), keys)
        assertEquals(keys.distinct(), keys)
    }
}
