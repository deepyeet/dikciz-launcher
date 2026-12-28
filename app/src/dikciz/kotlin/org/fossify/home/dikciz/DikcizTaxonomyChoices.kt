package org.fossify.home.dikciz

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiTheme

/**
 * DW-8: how the four grouping choices read, shared by the
 * introduction and Settings → Apps. Each names the question
 * it sorts by and the group titles it can create.
 */
internal object DikcizTaxonomyChoices {
    private const val DESCRIPTION_SCALE = 0.85f
    private const val BUCKET_SEPARATOR = " · "

    fun title(context: Context, axis: DikcizTaxonomyAxis): String =
        context.getString(
            when (axis) {
                DikcizTaxonomyAxis.Purpose -> R.string.dikciz_taxonomy_purpose
                DikcizTaxonomyAxis.LifeContext -> R.string.dikciz_taxonomy_life_context
                DikcizTaxonomyAxis.ActivityMode -> R.string.dikciz_taxonomy_activity_mode
                DikcizTaxonomyAxis.None -> R.string.dikciz_taxonomy_none
            },
        )

    /** The question the axis answers, then the groups it can make. */
    fun description(context: Context, axis: DikcizTaxonomyAxis): String {
        val question = context.getString(
            when (axis) {
                DikcizTaxonomyAxis.Purpose -> R.string.dikciz_taxonomy_purpose_description
                DikcizTaxonomyAxis.LifeContext -> R.string.dikciz_taxonomy_life_context_description
                DikcizTaxonomyAxis.ActivityMode -> R.string.dikciz_taxonomy_activity_mode_description
                DikcizTaxonomyAxis.None -> R.string.dikciz_taxonomy_none_description
            },
        )
        val buckets = DikcizTaxonomy.buckets(axis)
        return if (buckets.isEmpty()) {
            question
        } else {
            question + "\n" + buckets.joinToString(BUCKET_SEPARATOR)
        }
    }

    /** One choice row: the title, with the description smaller under it. */
    fun option(context: Context, axis: DikcizTaxonomyAxis): CharSequence {
        val title = title(context, axis)
        val text = SpannableString(title + "\n" + description(context, axis))
        val start = title.length
        text.setSpan(
            RelativeSizeSpan(DESCRIPTION_SCALE),
            start,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        text.setSpan(
            ForegroundColorSpan(UiTheme.current.onSurfaceMuted),
            start,
            text.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        return text
    }
}
