package com.duzajanda.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 16.sp,
    bold: Boolean = false,
    muted: Boolean = false,
    color: Color? = null,
) {
    val theme = LocalAjandaTheme.current
    BasicText(text, modifier, theme.text(size, bold, color ?: if (muted) theme.muted else theme.ink))
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier) =
    Label(text, modifier.semantics { heading() }, 20.sp, bold = true)

/** Bölümleri ayıran ince çizgi. */
@Composable
fun Line(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(1.dp).background(LocalAjandaTheme.current.line))

/** Enter ve klavyedeki onay tuşu [onDone] çağırır; satır sonu eklenmez. */
@Composable
fun LineField(
    value: TextFieldValue,
    onChange: (TextFieldValue) -> Unit,
    description: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "",
    strong: Boolean = false,
    framed: Boolean = true,
) {
    val theme = LocalAjandaTheme.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier
            .onPreviewKeyEvent {
                val enter = it.key == Key.Enter || it.key == Key.NumPadEnter
                if (enter && it.type == KeyEventType.KeyDown) onDone()
                enter
            }
            .semantics { contentDescription = description },
        textStyle = theme.text(),
        cursorBrush = SolidColor(theme.ink),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        decorationBox = { field ->
            Box(
                Modifier
                    .then(
                        if (!framed) Modifier
                        else Modifier
                            .background(theme.bubble, Corner.control)
                            .border(if (strong) 2.dp else 1.dp, if (strong) theme.ink else theme.frame, Corner.control)
                    )
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(horizontal = if (framed) 12.dp else 0.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.text.isEmpty()) BasicText(
                    hint, style = theme.text(color = theme.muted),
                )
                field()
            }
        },
    )
}

private val TAIL = 12.dp

/** Sol altında küçük kuyruğu olan konuşma balonu. */
private val BubbleShape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val bottom = size.height - TAIL.toPx()
        val r = Corner.bubble.toPx()
        val body = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, bottom, r, r)) }
        val tail = Path().apply {
            moveTo(28.dp.toPx(), bottom - 1f)
            lineTo(28.dp.toPx(), size.height)
            lineTo(46.dp.toPx(), bottom - 1f)
            close()
        }
        Outline.Generic(Path.combine(PathOperation.Union, body, tail))
    }
}

@Composable
fun Bubble(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val theme = LocalAjandaTheme.current
    Column(
        modifier
            .fillMaxWidth()
            .background(theme.bubble, BubbleShape)
            .border(1.dp, theme.frame, BubbleShape)
            .padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = TAIL + 12.dp),
        content = content,
    )
}

/** Dalgalanma yerine, basılıyken renkler yer değiştirir. */
@Composable
fun FlatButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    selected: Boolean? = null,
    description: String? = null,
) {
    val theme = LocalAjandaTheme.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val filled = pressed || strong || selected == true
    val fill = if (strong && !pressed) theme.accent else theme.ink
    Box(
        modifier
            .defaultMinSize(48.dp, 48.dp)
            .clip(Corner.control)
            .background(if (filled) fill else theme.canvas)
            .border(
                if (focused) 3.dp else 1.dp,
                if (focused) theme.ink else if (filled) fill else theme.frame,
                Corner.control,
            )
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                if (selected != null) this.selected = selected
                if (description != null) contentDescription = description
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text,
            style = theme.text(15.sp, color = if (strong && !pressed) theme.onAccent else if (filled) theme.canvas else theme.ink)
                .copy(textAlign = TextAlign.Center),
        )
    }
}

/** Sekmelerin yan boşluğu: kısa kelimeler de 48 dp'ye ulaşır, aralar eşit kalır. */
val TAB_PAD = 10.dp

/** [TAB_PAD] kadar sola kaydırır; böylece sekme yazısı sayfanın kenarıyla hizalanır. */
fun Modifier.alignTab() = offset(x = -TAB_PAD)

/**
 * Çerçevesiz düğme: gezinme sekmeleri ve ikincil işler için.
 * Seçili olan yalnızca renkle değil, kalın yazı ve alt çizgiyle belli olur.
 */
@Composable
fun TextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    description: String? = null,
) {
    val theme = LocalAjandaTheme.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val on = selected == true
    Box(
        modifier
            .defaultMinSize(48.dp, 48.dp)
            .then(if (focused) Modifier.border(2.dp, theme.ink, Corner.control) else Modifier)
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                if (selected != null) this.selected = selected
                if (description != null) contentDescription = description
            }
            .padding(horizontal = TAB_PAD),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicText(
            text,
            Modifier
                .drawBehind {
                    val height = 3.dp.toPx()
                    if (on || pressed) drawRoundRect(
                        theme.accent, Offset(0f, size.height), Size(size.width, height), CornerRadius(height / 2),
                    )
                }
                .padding(vertical = 2.dp),
            style = theme.text(15.sp, bold = on, color = if (on || selected == null) theme.ink else theme.muted),
        )
    }
}
