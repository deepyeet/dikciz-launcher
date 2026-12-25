package org.fossify.home.dikciz

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Locale
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiChoice
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSectionHeading

/**
 * The widget style editor (PL-7.8): a live sample, every field
 * labelled with its limits and unit, and colour and font choices
 * that open in place, so no window stacks on the page.
 */
internal class DikcizStyleEditor(
    private val context: Context,
    fontDirectory: File,
    renderer: DikcizStyleRenderer,
    style: DikcizStyle,
) {
    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, uiDp(UiSize.spacingDp[4]))
    }

    private val controls = mutableMapOf<DikcizStyleEditorControl, View>()
    private val preview = DikcizStylePreview(context, renderer)
    private val backgroundColorInput: UiField
    private val backgroundOpacityInput: UiField
    private val borderColorInput: UiField
    private val borderRadiusInput: UiField
    private val borderWidthsEditor: DikcizEdgeEditor
    private val fontPicker: DikcizFontPicker
    private val marginEditor: DikcizEdgeEditor
    private val paddingEditor: DikcizEdgeEditor
    private val textColorInput: UiField
    private val textSizeInput: UiField

    init {
        heading(R.string.dikciz_appearance_sample)
        view.addView(preview.view, context.screenMargins())
        view.addView(
            TextView(context).apply {
                text = context.getString(R.string.dikciz_appearance_description)
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            },
            context.screenMargins(UiSize.spacingDp[2]),
        )
        heading(R.string.dikciz_appearance_background)
        backgroundColorInput = addColorInput(
            labelResourceID = R.string.dikciz_appearance_background_color,
            control = DikcizStyleEditorControl.BackgroundColor,
            pickerControl = DikcizStyleEditorControl.BackgroundColorPicker,
            initialValue = style.background?.color.orEmpty(),
        )
        backgroundOpacityInput = addOpacityStepper(style.background?.opacity)

        heading(R.string.dikciz_appearance_border)
        borderColorInput = addColorInput(
            labelResourceID = R.string.dikciz_appearance_border_color,
            control = DikcizStyleEditorControl.BorderColor,
            pickerControl = DikcizStyleEditorControl.BorderColorPicker,
            initialValue = style.border?.color.orEmpty(),
        )
        borderRadiusInput = addDimensionStepper(
            container = view,
            label = context.getString(R.string.dikciz_appearance_border_radius),
            initialValue = style.border?.radiusDP,
            onChanged = ::refreshPreview,
        ).also { controls[DikcizStyleEditorControl.BorderRadius] = it.input }
        borderWidthsEditor = DikcizEdgeEditor(
            context = context,
            container = view,
            titleResourceID = R.string.dikciz_appearance_border_widths,
            controls = BORDER_WIDTH_CONTROLS,
            initialEdges = style.border?.widths,
            onChanged = ::refreshPreview,
        )

        heading(R.string.dikciz_appearance_spacing)
        paddingEditor = DikcizEdgeEditor(
            context = context,
            container = view,
            titleResourceID = R.string.dikciz_appearance_padding,
            controls = PADDING_CONTROLS,
            initialEdges = style.padding,
            onChanged = ::refreshPreview,
        )
        marginEditor = DikcizEdgeEditor(
            context = context,
            container = view,
            titleResourceID = R.string.dikciz_appearance_margin,
            controls = MARGIN_CONTROLS,
            initialEdges = style.margin,
            onChanged = ::refreshPreview,
        )

        heading(R.string.dikciz_appearance_text)
        textColorInput = addColorInput(
            labelResourceID = R.string.dikciz_appearance_text_color,
            control = DikcizStyleEditorControl.TextColor,
            pickerControl = DikcizStyleEditorControl.TextColorPicker,
            initialValue = style.text?.color.orEmpty(),
        )
        textSizeInput = addTextSizeStepper(style.text?.sizeSP)
        fontPicker = DikcizFontPicker(
            context = context,
            fontDirectory = fontDirectory,
            initialSelection = style.text?.font,
            typefaceForPreview = renderer::typefaceForPreview,
            onChanged = ::refreshPreview,
        )
        view.addView(fontPicker.view)
        controls[DikcizStyleEditorControl.FontPicker] = fontPicker.button
        refreshPreview()
    }

    fun registerControls(register: (DikcizStyleEditorControl, View) -> Unit) {
        controls.forEach(register)
        borderWidthsEditor.registerControls(register)
        marginEditor.registerControls(register)
        paddingEditor.registerControls(register)
    }

    /**
     * The entered style. A value outside its limits marks that
     * field, moves focus to it and throws; nothing is clamped.
     */
    fun readStyle(): DikcizStyle = readStyle(markErrors = true)

    private fun readStyle(markErrors: Boolean): DikcizStyle {
        val background = DikcizBackgroundStyle(
            color = backgroundColorInput.optionalColor(markErrors),
            opacity = backgroundOpacityInput.optionalOpacity(markErrors),
        ).takeUnless(DikcizBackgroundStyle::isEmpty)
        val border = DikcizBorderStyle(
            color = borderColorInput.optionalColor(markErrors),
            radiusDP = borderRadiusInput.optionalWhole(
                DikcizStyleCodec.MINIMUM_STYLE_DIMENSION_DP,
                DikcizStyleCodec.MAXIMUM_STYLE_DIMENSION_DP,
                markErrors,
            ),
            widths = borderWidthsEditor.readEdges(markErrors),
        ).takeUnless(DikcizBorderStyle::isEmpty)
        val text = DikcizTextStyle(
            color = textColorInput.optionalColor(markErrors),
            font = fontPicker.selectedFont(),
            sizeSP = textSizeInput.optionalWhole(
                DikcizStyleCodec.MINIMUM_TEXT_SIZE_SP,
                DikcizStyleCodec.MAXIMUM_TEXT_SIZE_SP,
                markErrors,
            ),
        ).takeUnless(DikcizTextStyle::isEmpty)
        return DikcizStyle(
            background = background,
            border = border,
            margin = marginEditor.readEdges(markErrors),
            padding = paddingEditor.readEdges(markErrors),
            text = text,
        )
    }

    /** The sample follows every complete, valid value. */
    private fun refreshPreview() {
        val draft = try {
            readStyle(markErrors = false)
        } catch (_: DikcizStyleEditorInputException) {
            // Half-typed values keep the last valid sample.
            return
        }
        preview.show(draft)
    }

    private fun heading(labelResourceID: Int) {
        view.addView(uiSectionHeading(context, context.getString(labelResourceID)))
    }

    private fun addColorInput(
        labelResourceID: Int,
        control: DikcizStyleEditorControl,
        pickerControl: DikcizStyleEditorControl,
        initialValue: String,
    ): UiField {
        val label = context.getString(labelResourceID)
        val field = UiField(context).configure(
            label = context.getString(R.string.dikciz_appearance_color_label, label),
            value = initialValue,
            hint = context.getString(R.string.dikciz_appearance_inherited_hint),
        )
        field.input.setSelectAllOnFocus(true)
        val swatch = View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val palette = createPalette(label, initialValue, field.input)
        val picker = UiButton.create(
            context,
            context.getString(R.string.dikciz_appearance_pick_color),
        ) {
            palette.visibility = if (palette.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }.apply {
            contentDescription = context.getString(
                R.string.dikciz_appearance_choose_color_description,
                label,
            )
        }
        field.input.onTextChanged {
            field.setError(null)
            updateColorSwatch(swatch, label, field.input.text.toString())
            refreshPreview()
        }
        updateColorSwatch(swatch, label, initialValue)
        val row = context.fieldRow()
        row.addView(
            swatch,
            LinearLayout.LayoutParams(
                context.uiDp(UiSize.TOUCH_TARGET_DP),
                context.uiDp(UiSize.TOUCH_TARGET_DP),
            ),
        )
        row.addView(field, context.weighted())
        row.addView(picker)
        view.addView(row, context.screenMargins(UiSize.spacingDp[1]))
        view.addView(palette, context.screenMargins(UiSize.spacingDp[1]))
        controls[control] = field.input
        controls[pickerControl] = picker
        return field
    }

    /** The swatches open under their field; choosing one closes them. */
    private fun createPalette(
        label: String,
        initialValue: String,
        input: EditText,
    ): LinearLayout {
        val grid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            contentDescription = context.getString(R.string.dikciz_appearance_choose_color_title, label)
        }
        val colors = (listOf(initialValue).filter(::isColorValue) + COLOR_PALETTE).distinct()
        colors.chunked(COLOR_PICKER_COLUMN_COUNT).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { value ->
                val color = parseColor(value) ?: return@forEach
                row.addView(
                    TextView(context).apply {
                        text = value
                        contentDescription =
                            context.getString(R.string.dikciz_appearance_use_color_description, value)
                        gravity = Gravity.CENTER
                        applyUiType(UiTypeRole.Body, color = color.contrastTextColor())
                        typeface = Typeface.MONOSPACE
                        minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
                        background = context.swatchDrawable(color)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            input.setText(value)
                            grid.visibility = View.GONE
                        }
                    },
                    context.weighted(),
                )
            }
            repeat(COLOR_PICKER_COLUMN_COUNT - chunk.size) {
                row.addView(View(context), context.weighted())
            }
            grid.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = context.uiDp(UiSize.spacingDp[1]) },
            )
        }
        return grid
    }

    private fun addOpacityStepper(initialValue: Double?): UiField {
        val label = context.getString(R.string.dikciz_appearance_background_opacity)
        return addStepperRow(
            context = context,
            container = view,
            label = label,
            fieldLabel = context.getString(R.string.dikciz_appearance_range_opacity, label),
            initialValue = initialValue?.let(::formatDecimal).orEmpty(),
            inputType = INPUT_TYPE_DECIMAL,
            onDecrease = { value ->
                (value.toDoubleOrNull() ?: DikcizStyleCodec.MINIMUM_OPACITY)
                    .minus(OPACITY_STEP)
                    .coerceIn(DikcizStyleCodec.MINIMUM_OPACITY, DikcizStyleCodec.MAXIMUM_OPACITY)
                    .let(::formatDecimal)
            },
            onIncrease = { value ->
                (value.toDoubleOrNull() ?: DikcizStyleCodec.MINIMUM_OPACITY)
                    .plus(OPACITY_STEP)
                    .coerceIn(DikcizStyleCodec.MINIMUM_OPACITY, DikcizStyleCodec.MAXIMUM_OPACITY)
                    .let(::formatDecimal)
            },
            onChanged = ::refreshPreview,
        ).also { controls[DikcizStyleEditorControl.BackgroundOpacity] = it.input }
    }

    private fun addTextSizeStepper(initialValue: Int?): UiField {
        val label = context.getString(R.string.dikciz_appearance_text_size)
        val minimum = DikcizStyleCodec.MINIMUM_TEXT_SIZE_SP
        val maximum = DikcizStyleCodec.MAXIMUM_TEXT_SIZE_SP
        return addWholeStepper(
            context = context,
            container = view,
            label = label,
            fieldLabel = context.getString(R.string.dikciz_appearance_range_sp, label, minimum, maximum),
            initialValue = initialValue,
            minimumValue = minimum,
            maximumValue = maximum,
            onChanged = ::refreshPreview,
        ).also { controls[DikcizStyleEditorControl.TextSize] = it.input }
    }

    private fun updateColorSwatch(
        swatch: View,
        label: String,
        candidate: String,
    ) {
        swatch.background = context.swatchDrawable(parseColor(candidate) ?: Color.TRANSPARENT)
        swatch.contentDescription = context.getString(
            R.string.dikciz_appearance_current_color_description,
            label,
            candidate.ifBlank { context.getString(R.string.dikciz_appearance_inherited) },
        )
    }

    private fun UiField.optionalColor(markErrors: Boolean): String? {
        val value = input.optionalText() ?: return null
        if (isColorValue(value)) return value
        reject(context.getString(R.string.dikciz_appearance_color_invalid, input.contentDescription), markErrors)
    }

    private fun UiField.optionalOpacity(markErrors: Boolean): Double? {
        val value = input.optionalText() ?: return null
        val parsed = value.toDoubleOrNull()
            ?: reject(
                context.getString(R.string.dikciz_appearance_decimal_required, input.contentDescription),
                markErrors,
            )
        if (parsed in DikcizStyleCodec.MINIMUM_OPACITY..DikcizStyleCodec.MAXIMUM_OPACITY) return parsed
        reject(
            context.getString(
                R.string.dikciz_appearance_out_of_range,
                input.contentDescription,
                DikcizStyleCodec.MINIMUM_OPACITY.toInt(),
                DikcizStyleCodec.MAXIMUM_OPACITY.toInt(),
            ),
            markErrors,
        )
    }

    private companion object {
        val INPUT_TYPE_DECIMAL = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        const val OPACITY_STEP = 0.05
        val BORDER_WIDTH_CONTROLS = DikcizEdgeEditorControls(
            all = DikcizStyleEditorControl.BorderWidthAll,
            bottom = DikcizStyleEditorControl.BorderWidthBottom,
            left = DikcizStyleEditorControl.BorderWidthLeft,
            individualEdges = DikcizStyleEditorControl.BorderWidthIndividualEdges,
            right = DikcizStyleEditorControl.BorderWidthRight,
            top = DikcizStyleEditorControl.BorderWidthTop,
        )
        val MARGIN_CONTROLS = DikcizEdgeEditorControls(
            all = DikcizStyleEditorControl.MarginAll,
            bottom = DikcizStyleEditorControl.MarginBottom,
            left = DikcizStyleEditorControl.MarginLeft,
            individualEdges = DikcizStyleEditorControl.MarginIndividualEdges,
            right = DikcizStyleEditorControl.MarginRight,
            top = DikcizStyleEditorControl.MarginTop,
        )
        val PADDING_CONTROLS = DikcizEdgeEditorControls(
            all = DikcizStyleEditorControl.PaddingAll,
            bottom = DikcizStyleEditorControl.PaddingBottom,
            left = DikcizStyleEditorControl.PaddingLeft,
            individualEdges = DikcizStyleEditorControl.PaddingIndividualEdges,
            right = DikcizStyleEditorControl.PaddingRight,
            top = DikcizStyleEditorControl.PaddingTop,
        )
    }
}

/** A widget-shaped sample drawn by the same renderer as Home. */
private class DikcizStylePreview(
    private val context: Context,
    private val renderer: DikcizStyleRenderer,
) {
    private val label = TextView(context)
    private val frame = FrameLayout(context).apply { addView(label) }
    val view: FrameLayout = FrameLayout(context).apply {
        background = GradientDrawable().apply {
            cornerRadius = context.uiDp(UiSize.CORNER_CARD_DP).toFloat()
            setColor(UiTheme.current.surfaceStrong)
        }
        val padding = uiDp(UiSize.spacingDp[3])
        setPadding(padding, padding, padding, padding)
        contentDescription = context.getString(R.string.dikciz_appearance_sample_description)
        addView(
            frame,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    fun show(style: DikcizStyle) {
        val resolved = renderer.resolveWidgetFrameStyle(
            style = style,
            isEnabled = true,
            defaultCornerRadiusPixels = context.uiDp(UiSize.CORNER_CARD_DP).toFloat(),
        )
        frame.background = renderer.createBackground(resolved)
        // Very large spacing is capped in the sample only, so
        // it stays on screen next to the fields.
        val cap = context.uiDp(PREVIEW_SPACING_CAP_DP)
        val inset = context.uiDp(UiSize.spacingDp[3])
        frame.setPadding(
            inset + resolved.padding.left.coerceAtMost(cap),
            inset + resolved.padding.top.coerceAtMost(cap),
            inset + resolved.padding.right.coerceAtMost(cap),
            inset + resolved.padding.bottom.coerceAtMost(cap),
        )
        val params = frame.layoutParams as FrameLayout.LayoutParams
        params.setMargins(
            resolved.margin.left.coerceAtMost(cap),
            resolved.margin.top.coerceAtMost(cap),
            resolved.margin.right.coerceAtMost(cap),
            resolved.margin.bottom.coerceAtMost(cap),
        )
        frame.layoutParams = params
        label.text = context.getString(R.string.dikciz_appearance_sample_text)
        label.applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurface)
        renderer.applyTextStyle(label, style)
    }

    private companion object {
        const val PREVIEW_SPACING_CAP_DP = 48
    }
}

internal enum class DikcizStyleEditorControl(
    val persistedValue: String,
) {
    BackgroundColor("background-color"),
    BackgroundColorPicker("background-color-picker"),
    BackgroundOpacity("background-opacity"),
    BorderColor("border-color"),
    BorderColorPicker("border-color-picker"),
    BorderRadius("border-radius"),
    BorderWidthAll("border-width-all"),
    BorderWidthBottom("border-width-bottom"),
    BorderWidthLeft("border-width-left"),
    BorderWidthIndividualEdges("border-width-individual-edges"),
    BorderWidthRight("border-width-right"),
    BorderWidthTop("border-width-top"),
    FontPicker("font-picker"),
    MarginAll("margin-all"),
    MarginBottom("margin-bottom"),
    MarginLeft("margin-left"),
    MarginIndividualEdges("margin-individual-edges"),
    MarginRight("margin-right"),
    MarginTop("margin-top"),
    PaddingAll("padding-all"),
    PaddingBottom("padding-bottom"),
    PaddingLeft("padding-left"),
    PaddingIndividualEdges("padding-individual-edges"),
    PaddingRight("padding-right"),
    PaddingTop("padding-top"),
    TextColor("text-color"),
    TextColorPicker("text-color-picker"),
    TextSize("text-size"),
    ;
}

private data class DikcizEdgeEditorControls(
    val all: DikcizStyleEditorControl,
    val bottom: DikcizStyleEditorControl,
    val left: DikcizStyleEditorControl,
    val individualEdges: DikcizStyleEditorControl,
    val right: DikcizStyleEditorControl,
    val top: DikcizStyleEditorControl,
)

private class DikcizEdgeEditor(
    private val context: Context,
    container: LinearLayout,
    titleResourceID: Int,
    controls: DikcizEdgeEditorControls,
    initialEdges: DikcizBoxEdges?,
    onChanged: () -> Unit,
) {
    private val controlsByField = mutableMapOf<DikcizStyleEditorControl, View>()
    private val allInput: UiField
    private val bottomInput: UiField
    private val individualEdgesInput: CheckBox
    private val leftInput: UiField
    private val rightInput: UiField
    private val topInput: UiField

    init {
        val title = context.getString(titleResourceID)
        container.addView(
            TextView(context).apply {
                text = title
                applyUiType(UiTypeRole.Row, color = UiTheme.current.onSurface)
            },
            context.screenMargins(UiSize.spacingDp[3]),
        )
        fun input(
            target: LinearLayout,
            labelResourceID: Int,
            control: DikcizStyleEditorControl,
            initialValue: Int?,
        ): UiField = addDimensionStepper(
            container = target,
            label = context.getString(
                R.string.dikciz_appearance_edge_label,
                title,
                context.getString(labelResourceID),
            ),
            initialValue = initialValue,
            onChanged = onChanged,
        ).also { controlsByField[control] = it.input }
        allInput = input(container, R.string.dikciz_appearance_all, controls.all, initialEdges?.all)
        individualEdgesInput = CheckBox(context).apply {
            text = context.getString(R.string.dikciz_appearance_individual_edges)
            // Three such boxes: each is spoken with its group.
            contentDescription = context.getString(R.string.dikciz_appearance_edge_label, title, text)
            minHeight = uiDp(UiSize.TOUCH_TARGET_DP)
            applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurface)
            isChecked = initialEdges.hasIndividualEdges()
        }
        controlsByField[controls.individualEdges] = individualEdgesInput
        container.addView(individualEdgesInput, context.screenMargins())
        val sideInputs = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (individualEdgesInput.isChecked) View.VISIBLE else View.GONE
        }
        leftInput = input(sideInputs, R.string.dikciz_appearance_left, controls.left, initialEdges?.left)
        topInput = input(sideInputs, R.string.dikciz_appearance_top, controls.top, initialEdges?.top)
        rightInput = input(sideInputs, R.string.dikciz_appearance_right, controls.right, initialEdges?.right)
        bottomInput = input(sideInputs, R.string.dikciz_appearance_bottom, controls.bottom, initialEdges?.bottom)
        container.addView(sideInputs)
        individualEdgesInput.setOnCheckedChangeListener { _, isChecked ->
            sideInputs.visibility = if (isChecked) View.VISIBLE else View.GONE
            onChanged()
        }
    }

    fun readEdges(markErrors: Boolean): DikcizBoxEdges? {
        fun UiField.read(): Int? = optionalWhole(
            DikcizStyleCodec.MINIMUM_STYLE_DIMENSION_DP,
            DikcizStyleCodec.MAXIMUM_STYLE_DIMENSION_DP,
            markErrors,
        )
        val individual = individualEdgesInput.isChecked
        val edges = DikcizBoxEdges(
            all = allInput.read(),
            bottom = if (individual) bottomInput.read() else null,
            left = if (individual) leftInput.read() else null,
            right = if (individual) rightInput.read() else null,
            top = if (individual) topInput.read() else null,
        )
        return edges.takeUnless(DikcizBoxEdges::isEmpty)
    }

    fun registerControls(register: (DikcizStyleEditorControl, View) -> Unit) {
        controlsByField.forEach(register)
    }
}

private class DikcizFontPicker(
    private val context: Context,
    private val fontDirectory: File,
    initialSelection: DikcizFontSelection?,
    private val typefaceForPreview: (DikcizFontSelection) -> Typeface,
    private val onChanged: () -> Unit,
) {
    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }
    private var selection = initialSelection
    private val choices = UiChoice(context).apply { visibility = View.GONE }
    val button: UiButton = UiButton.create(context, "") { toggleChoices() }

    init {
        view.addView(
            TextView(context).apply {
                text = context.getString(R.string.dikciz_appearance_font_label)
                applyUiType(UiTypeRole.Body, color = UiTheme.current.onSurfaceMuted)
            },
            context.screenMargins(UiSize.spacingDp[2]),
        )
        view.addView(button, context.screenMargins(UiSize.spacingDp[0]))
        view.addView(choices)
        updateButton()
    }

    fun selectedFont(): DikcizFontSelection? = selection

    private fun toggleChoices() {
        if (choices.visibility == View.VISIBLE) {
            choices.visibility = View.GONE
            return
        }
        val options = fontOptions()
        choices.configure(
            options = options.map(DikcizFontOption::displayName),
            selected = setOf(options.indexOfFirst { it.selection == selection }),
            multiple = false,
        ) { index ->
            selection = options[index].selection
            updateButton()
            choices.visibility = View.GONE
            onChanged()
        }
        options.forEachIndexed { index, option ->
            val row = choices.getChildAt(index) as ViewGroup
            row.contentDescription = context.getString(
                R.string.dikciz_appearance_use_font_description,
                option.displayName,
            )
            (row.getChildAt(row.childCount - 1) as TextView).typeface =
                option.selection?.let(typefaceForPreview) ?: Typeface.DEFAULT
        }
        choices.visibility = View.VISIBLE
    }

    private fun fontOptions(): List<DikcizFontOption> {
        val options = buildList {
            add(DikcizFontOption(null, context.getString(R.string.dikciz_appearance_inherited)))
            DikcizBundledFont.entries.forEach { font ->
                add(
                    DikcizFontOption(
                        selection = DikcizFontSelection(font.persistedValue, DikcizFontSource.Bundled),
                        displayName = context.getString(
                            R.string.dikciz_appearance_font_bundled_option,
                            font.displayName(context),
                        ),
                    ),
                )
            }
            DikcizSystemFont.entries.forEach { font ->
                add(
                    DikcizFontOption(
                        selection = DikcizFontSelection(font.persistedValue, DikcizFontSource.System),
                        displayName = context.getString(
                            R.string.dikciz_appearance_font_system_option,
                            font.displayName(context),
                        ),
                    ),
                )
            }
            fontDirectory.listFiles()
                .orEmpty()
                .asSequence()
                .filter(File::isFile)
                .map(File::getName)
                .filter(DikcizStyleCodec::isSupportedLocalFontFileName)
                .sorted()
                .forEach { fileName ->
                    add(
                        DikcizFontOption(
                            selection = DikcizFontSelection(fileName, DikcizFontSource.Local),
                            displayName = context.getString(
                                R.string.dikciz_appearance_font_local_option,
                                fileName,
                            ),
                        ),
                    )
                }
        }.toMutableList()
        selection?.takeIf { selected -> options.none { it.selection == selected } }?.let { selected ->
            options.add(
                DikcizFontOption(
                    selection = selected,
                    displayName = selected.displayName(context),
                ),
            )
        }
        return options
    }

    private fun updateButton() {
        val option = selection?.let { selected ->
            DikcizFontOption(selected, selected.displayName(context))
        } ?: DikcizFontOption(null, context.getString(R.string.dikciz_appearance_inherited))
        button.contentDescription = context.getString(
            R.string.dikciz_appearance_choose_font_description,
            option.displayName,
        )
        button.text = option.displayName
        button.typeface = option.selection?.let(typefaceForPreview) ?: Typeface.DEFAULT
    }
}

private data class DikcizFontOption(
    val selection: DikcizFontSelection?,
    val displayName: String,
)

/** A dp field with its limits in the label. */
private fun addDimensionStepper(
    container: LinearLayout,
    label: String,
    initialValue: Int?,
    onChanged: () -> Unit,
): UiField {
    val context = container.context
    val minimum = DikcizStyleCodec.MINIMUM_STYLE_DIMENSION_DP
    val maximum = DikcizStyleCodec.MAXIMUM_STYLE_DIMENSION_DP
    return addWholeStepper(
        context = context,
        container = container,
        label = label,
        fieldLabel = context.getString(R.string.dikciz_appearance_range_dp, label, minimum, maximum),
        initialValue = initialValue,
        minimumValue = minimum,
        maximumValue = maximum,
        onChanged = onChanged,
    )
}

private fun addWholeStepper(
    context: Context,
    container: LinearLayout,
    label: String,
    fieldLabel: String,
    initialValue: Int?,
    minimumValue: Int,
    maximumValue: Int,
    onChanged: () -> Unit,
): UiField = addStepperRow(
    context = context,
    container = container,
    label = label,
    fieldLabel = fieldLabel,
    initialValue = initialValue?.toString().orEmpty(),
    inputType = InputType.TYPE_CLASS_NUMBER,
    onDecrease = { value ->
        (value.toIntOrNull() ?: minimumValue).minus(INTEGER_STEPPER_INCREMENT)
            .coerceIn(minimumValue, maximumValue)
            .toString()
    },
    onIncrease = { value ->
        val current = value.toIntOrNull()
        val next = current?.plus(INTEGER_STEPPER_INCREMENT) ?: FIRST_STYLE_DIMENSION
        next.coerceIn(minimumValue, maximumValue).toString()
    },
    onChanged = onChanged,
)

private fun addStepperRow(
    context: Context,
    container: LinearLayout,
    label: String,
    fieldLabel: String,
    initialValue: String,
    inputType: Int,
    onDecrease: (String) -> String,
    onIncrease: (String) -> String,
    onChanged: () -> Unit,
): UiField {
    val field = UiField(context).configure(
        label = fieldLabel,
        value = initialValue,
        hint = context.getString(R.string.dikciz_appearance_inherited_hint),
        inputType = inputType,
    )
    field.input.setSelectAllOnFocus(true)
    field.input.onTextChanged {
        field.setError(null)
        onChanged()
    }
    fun step(isIncrease: Boolean): UiButton = UiButton.create(
        context,
        context.getString(
            if (isIncrease) {
                R.string.dikciz_appearance_stepper_increase_symbol
            } else {
                R.string.dikciz_appearance_stepper_decrease_symbol
            },
        ),
    ) {
        val current = field.input.text.toString().trim()
        field.input.setText(if (isIncrease) onIncrease(current) else onDecrease(current))
    }.apply {
        minWidth = uiDp(UiSize.TOUCH_TARGET_DP)
        minimumWidth = uiDp(UiSize.TOUCH_TARGET_DP)
        contentDescription = context.getString(
            if (isIncrease) {
                R.string.dikciz_appearance_increase_value
            } else {
                R.string.dikciz_appearance_decrease_value
            },
            label,
        )
    }
    val row = context.fieldRow()
    row.addView(step(isIncrease = false))
    row.addView(field, context.weighted())
    row.addView(step(isIncrease = true))
    container.addView(row, context.screenMargins(UiSize.spacingDp[1]))
    return field
}

/** Bottom-aligned, so side buttons sit level with the input box. */
private fun Context.fieldRow(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.BOTTOM
}

private fun Context.weighted(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
    0,
    LinearLayout.LayoutParams.WRAP_CONTENT,
    1f,
).apply {
    marginStart = uiDp(UiSize.spacingDp[1])
    marginEnd = uiDp(UiSize.spacingDp[1])
}

private fun Context.screenMargins(topDp: Int = 0): LinearLayout.LayoutParams =
    LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply {
        marginStart = uiDp(UiSize.SCREEN_MARGIN_DP)
        marginEnd = uiDp(UiSize.SCREEN_MARGIN_DP)
        topMargin = uiDp(topDp)
    }

private fun Context.swatchDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
    cornerRadius = uiDp(UiSize.CORNER_SMALL_DP).toFloat()
    setColor(color)
    setStroke(uiDp(COLOR_BORDER_WIDTH_DP), UiTheme.current.divider)
}

private fun EditText.onTextChanged(action: () -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun afterTextChanged(value: Editable?) = action()

        override fun beforeTextChanged(value: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(value: CharSequence?, start: Int, before: Int, count: Int) = Unit
    })
}

private fun EditText.optionalText(): String? = text.toString().trim().ifEmpty { null }

private fun UiField.reject(message: String, markErrors: Boolean): Nothing {
    if (markErrors) {
        setError(message)
        input.requestFocus()
    }
    throw DikcizStyleEditorInputException(message)
}

private fun UiField.optionalWhole(minimum: Int, maximum: Int, markErrors: Boolean): Int? {
    val value = input.optionalText() ?: return null
    val parsed = value.toIntOrNull()
        ?: reject(
            context.getString(R.string.dikciz_appearance_integer_required, input.contentDescription),
            markErrors,
        )
    if (parsed in minimum..maximum) return parsed
    reject(
        context.getString(
            R.string.dikciz_appearance_out_of_range,
            input.contentDescription,
            minimum,
            maximum,
        ),
        markErrors,
    )
}

private fun DikcizBundledFont.displayName(context: Context): String {
    return when (this) {
        DikcizBundledFont.Inter -> context.getString(R.string.dikciz_font_inter)
        DikcizBundledFont.JetBrainsMono -> context.getString(R.string.dikciz_font_jetbrains_mono)
        DikcizBundledFont.SpaceGrotesk -> context.getString(R.string.dikciz_font_space_grotesk)
        DikcizBundledFont.ComicNeue -> context.getString(R.string.dikciz_font_comic_neue)
    }
}

private fun DikcizSystemFont.displayName(context: Context): String {
    return when (this) {
        DikcizSystemFont.Default -> context.getString(R.string.dikciz_font_android_default)
        DikcizSystemFont.SansSerif -> context.getString(R.string.dikciz_font_sans_serif)
        DikcizSystemFont.Serif -> context.getString(R.string.dikciz_font_serif)
        DikcizSystemFont.Monospace -> context.getString(R.string.dikciz_font_monospace)
        DikcizSystemFont.Cursive -> context.getString(R.string.dikciz_font_cursive)
    }
}

private fun DikcizFontSelection.displayName(context: Context): String {
    return when (source) {
        DikcizFontSource.Bundled -> {
            DikcizBundledFont.fromPersistedValue(id)?.displayName(context) ?: id
        }

        DikcizFontSource.Local -> context.getString(R.string.dikciz_appearance_font_local_option, id)
        DikcizFontSource.System -> DikcizSystemFont.fromPersistedValue(id)?.displayName(context) ?: id
    }
}

private fun parseColor(value: String): Int? {
    if (!isColorValue(value)) {
        return null
    }
    return try {
        if (value.length == RGBA_COLOR_LENGTH) {
            Color.parseColor("#${value.substring(RGBA_ALPHA_OFFSET)}${value.substring(HEX_PREFIX_LENGTH, RGBA_ALPHA_OFFSET)}")
        } else {
            Color.parseColor(value)
        }
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun isColorValue(value: String): Boolean = COLOR_VALUE_PATTERN.matches(value)

private fun formatDecimal(value: Double): String = String.format(Locale.ROOT, DECIMAL_FORMAT, value)

private fun Int.contrastTextColor(): Int {
    val luminance = (COLOR_RED_WEIGHT * Color.red(this)) +
        (COLOR_GREEN_WEIGHT * Color.green(this)) +
        (COLOR_BLUE_WEIGHT * Color.blue(this))
    return if (luminance < CONTRAST_LUMINANCE_THRESHOLD) Color.WHITE else Color.BLACK
}

private const val COLOR_BORDER_WIDTH_DP = 1
private const val COLOR_PICKER_COLUMN_COUNT = 3
private const val COLOR_RED_WEIGHT = 0.2126
private const val COLOR_GREEN_WEIGHT = 0.7152
private const val COLOR_BLUE_WEIGHT = 0.0722
private const val CONTRAST_LUMINANCE_THRESHOLD = 128.0
private const val DECIMAL_FORMAT = "%.2f"
private const val FIRST_STYLE_DIMENSION = 1
private const val HEX_PREFIX_LENGTH = 1
private const val INTEGER_STEPPER_INCREMENT = 1
private const val RGBA_ALPHA_OFFSET = 7
private const val RGBA_COLOR_LENGTH = 9
private val COLOR_PALETTE = listOf(
    "#101010",
    "#242424",
    "#FFFFFF",
    "#D0D0D0",
    "#173A5E",
    "#3A78B4",
    "#7F1D1D",
    "#B91C1C",
    "#14532D",
    "#22C55E",
    "#713F12",
    "#F59E0B",
)
private val COLOR_VALUE_PATTERN = Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")

private fun DikcizBackgroundStyle.isEmpty(): Boolean = color == null && opacity == null

private fun DikcizBorderStyle.isEmpty(): Boolean = color == null && radiusDP == null && widths == null

private fun DikcizBoxEdges?.hasIndividualEdges(): Boolean {
    return this?.let { edges ->
        edges.bottom != null || edges.left != null || edges.right != null || edges.top != null
    } ?: false
}

private fun DikcizBoxEdges.isEmpty(): Boolean {
    return all == null && bottom == null && left == null && right == null && top == null
}

private fun DikcizTextStyle.isEmpty(): Boolean = color == null && font == null && sizeSP == null

internal class DikcizStyleEditorInputException(
    message: String,
) : IllegalArgumentException(message)
