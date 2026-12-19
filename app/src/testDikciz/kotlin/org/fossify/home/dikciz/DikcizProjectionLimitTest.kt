package org.fossify.home.dikciz

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.76.0 regression: the Frequent widget requests the whole
 * launchable pool (limit=512) but the dataProjection schema
 * still capped limit at 50, so schema validation rejected
 * every load before the consent check and the widget only
 * showed its generic error. The schema maximum must cover
 * the widget's request; non-frecency kinds keep the prior
 * 50 bound through clamping in projection().
 */
class DikcizProjectionLimitTest {
    private fun schemaLimitMaximum(): Int {
        val definition = DikcizDataSurfaceCommands.DEFINITIONS
            .single { it.type == DikcizDataSurface.TYPE_PROJECTION }
        return definition.fields.getValue("limit").getInt("maximum")
    }

    @Test
    fun schemaMaximumCoversWidgetPoolRequest() {
        val library = File(
            "src/dikciz/assets/widget-library/frecency-apps",
        ).takeIf { it.isDirectory }
            ?: File(
                "app/src/dikciz/assets/widget-library/frecency-apps",
            )
        val script = File(library, "script.js").readText()
        val widgetLimit = Regex(
            """dataProjection"\s*,\s*\{kind: "frecency", limit: (\d+)}""",
        ).find(script)?.groupValues?.get(1)?.toInt()
        assertTrue("widget pool request found", widgetLimit != null)
        assertTrue(
            "schema maximum ${schemaLimitMaximum()} must cover " +
                "widget limit $widgetLimit",
            schemaLimitMaximum() >= widgetLimit!!,
        )
        assertEquals(
            DikcizDataSurfaceCommands
                .MAXIMUM_FRECENCY_PROJECTION_LIMIT,
            schemaLimitMaximum(),
        )
    }

    @Test
    fun frecencyLimit512AcceptedUnclamped() {
        assertEquals(
            512,
            DikcizDataSurfaceCommands
                .effectiveProjectionLimit("frecency", 512),
        )
        assertEquals(
            512,
            DikcizDataSurfaceCommands
                .effectiveProjectionLimit("frecency", 100_000),
        )
    }

    @Test
    fun otherKindsClampedToPriorBound() {
        for (kind in DikcizDataSurface.PROJECTION_KINDS) {
            if (kind == "frecency") continue
            assertEquals(
                "$kind clamps to the prior bound",
                DikcizDataSurfaceCommands.MAXIMUM_PROJECTION_LIMIT,
                DikcizDataSurfaceCommands
                    .effectiveProjectionLimit(kind, 512),
            )
            assertEquals(
                "$kind under the bound passes through",
                10,
                DikcizDataSurfaceCommands
                    .effectiveProjectionLimit(kind, 10),
            )
        }
    }
}
