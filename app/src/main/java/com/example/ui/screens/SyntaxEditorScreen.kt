package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.SyntaxEngine
import com.example.i18n.LocalAppStrings
import com.example.ui.theme.BreakpointRed
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SyntaxCommandBlue
import com.example.ui.theme.SyntaxCommandBlueDark
import com.example.ui.theme.SyntaxKeywordPurple
import com.example.ui.theme.SyntaxKeywordPurpleDark
import com.example.ui.theme.SyntaxStringAmber
import com.example.ui.theme.SyntaxStringAmberDark
import com.example.ui.theme.SyntaxSubcommandGreen
import com.example.ui.theme.SyntaxSubcommandGreenDark
import com.example.viewmodel.SyntaxEditorUiState
import java.util.Locale

@Composable
fun SyntaxEditorScreen(
    state: SyntaxEditorUiState,
    onUpdateSyntax: (String) -> Unit,
    onToggleBreakpoint: (Int) -> Unit,
    onRunAll: () -> Unit,
    onRunSelection: (String) -> Unit,
    onContinue: () -> Unit,
    onShowSyntaxHelp: () -> Unit
) {
    val s = LocalAppStrings.current
    val isDark = state.darkThemeOverride ?: isSystemInDarkTheme()
    var tfValue by remember(state.syntaxText) {
        mutableStateOf(TextFieldValue(state.syntaxText, selection = TextRange(state.syntaxText.length)))
    }
    var showAutoCompleteBar by remember { mutableStateOf(true) }

    val lines = state.syntaxText.split("\n")
    val cursorLine = remember(tfValue.selection, state.syntaxText) {
        val pos = tfValue.selection.start.coerceIn(0, state.syntaxText.length)
        state.syntaxText.substring(0, pos).count { it == '\n' }
    }
    val currentCommand = remember(cursorLine, state.syntaxText) {
        val blocks = SyntaxEngine.parseCommandBlocks(state.syntaxText)
        blocks.firstOrNull { cursorLine in it.startLine..it.endLine }?.commandName ?: "FREQUENCIES"
    }

    val visualTransformation = remember(isDark) {
        SpssSyntaxVisualTransformation(isDark)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Run / Breakpoint Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = onRunAll,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp).testTag("syntax_run_all")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(s.runAll, style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = {
                    val sel = tfValue.selection
                    val selectedText = if (sel.length > 0) {
                        state.syntaxText.substring(sel.min, sel.max)
                    } else {
                        val blocks = SyntaxEngine.parseCommandBlocks(state.syntaxText)
                        blocks.firstOrNull { cursorLine in it.startLine..it.endLine }?.text ?: state.syntaxText
                    }
                    onRunSelection(selectedText)
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp).testTag("syntax_run_selection")
            ) {
                Icon(Icons.Default.PlaylistPlay, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(s.runSelection, style = MaterialTheme.typography.labelMedium)
            }

            if (state.pausedAtLine != null) {
                Button(
                    onClick = onContinue,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("syntax_continue")
                ) {
                    Icon(Icons.Default.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.continueRun, style = MaterialTheme.typography.labelMedium)
                }
            }

            OutlinedButton(
                onClick = { showAutoCompleteBar = !showAutoCompleteBar },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(s.autoComplete, style = MaterialTheme.typography.labelMedium)
            }
            TextButton(
                onClick = onShowSyntaxHelp,
                modifier = Modifier.height(34.dp)
            ) {
                Icon(Icons.Default.HelpOutline, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("F1", style = MaterialTheme.typography.labelMedium)
            }
            TextButton(
                onClick = {
                    tfValue = TextFieldValue("")
                    onUpdateSyntax("")
                },
                modifier = Modifier.height(34.dp)
            ) {
                Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(s.clearBtn, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (state.pausedAtLine != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFFEF3C7))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Paused at breakpoint on line ${state.pausedAtLine + 1}. Tap Continue to resume.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF92400E),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Editor + Breakpoint Gutter (Always LTR for SPSS syntax alignment)
        val scrollState = rememberScrollState()
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .verticalScroll(scrollState)
            ) {
                // Gutter: Line numbers + Breakpoints + Execution Progress Arrow
                Column(
                    modifier = Modifier
                        .width(56.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                        .padding(vertical = 10.dp)
                ) {
                    lines.forEachIndexed { idx, _ ->
                        val hasBp = idx in state.breakpoints
                        val isPaused = state.pausedAtLine == idx
                        val inProgress = state.progressStartLine != null && state.progressEndLine != null &&
                            idx in state.progressStartLine..state.progressEndLine

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp)
                                .clickable { onToggleBreakpoint(idx) }
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${idx + 1}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                                if (inProgress) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        drawLine(
                                            color = Color(0xFF2563EB),
                                            start = Offset(size.width / 2f, 0f),
                                            end = Offset(size.width / 2f, size.height),
                                            strokeWidth = 3f
                                        )
                                    }
                                }
                                if (hasBp) {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(BreakpointRed)
                                            .then(if (isPaused) Modifier.border(2.dp, Color(0xFFFEF08A), CircleShape) else Modifier)
                                    )
                                }
                            }
                        }
                    }
                }

                VerticalDivider(color = MaterialTheme.colorScheme.outline)

                // Live Syntax-Highlighted Code Editor
                BasicTextField(
                    value = tfValue,
                    onValueChange = { next ->
                        tfValue = next
                        onUpdateSyntax(next.text)
                    },
                    textStyle = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 13.5.sp,
                        lineHeight = 22.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    visualTransformation = visualTransformation,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                        .testTag("syntax_code_editor")
                )
            }
        }

        // Auto-Completion Bar
        if (showAutoCompleteBar) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val suggestions = remember(currentCommand, state.variables) {
                    val subcmds = SyntaxEngine.subcommandSuggestions[currentCommand]
                        ?: SyntaxEngine.subcommandSuggestions["FREQUENCIES"].orEmpty()
                    val cmds = listOf("FREQUENCIES ", "CROSSTABS ", "DESCRIPTIVES ", "SORT CASES BY ", "SELECT IF ", "COMPUTE ")
                    (subcmds + cmds).distinct()
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    suggestions.forEach { token ->
                        SuggestionChip(token) {
                            val inserted = insertAtCursor(tfValue, token)
                            tfValue = inserted
                            onUpdateSyntax(inserted.text)
                        }
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Vars:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    state.variables.take(14).forEach { v ->
                        SuggestionChip(v.name) {
                            val inserted = insertAtCursor(tfValue, "${v.name} ")
                            tfValue = inserted
                            onUpdateSyntax(inserted.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuggestionChip(label: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label.trim(),
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

private fun insertAtCursor(current: TextFieldValue, snippet: String): TextFieldValue {
    val start = current.selection.min.coerceIn(0, current.text.length)
    val end = current.selection.max.coerceIn(0, current.text.length)
    val newText = current.text.substring(0, start) + snippet + current.text.substring(end)
    val newCursor = start + snippet.length
    return TextFieldValue(newText, TextRange(newCursor))
}

private class SpssSyntaxVisualTransformation(private val isDark: Boolean) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val cmdColor = if (isDark) SyntaxCommandBlueDark else SyntaxCommandBlue
        val subColor = if (isDark) SyntaxSubcommandGreenDark else SyntaxSubcommandGreen
        val kwColor = if (isDark) SyntaxKeywordPurpleDark else SyntaxKeywordPurple
        val strColor = if (isDark) SyntaxStringAmberDark else SyntaxStringAmber

        val annotated = buildAnnotatedString {
            append(raw)
            // Highlight strings
            Regex("'[^']*'|\"[^\"]*\"").findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = strColor), m.range.first, m.range.last + 1)
            }
            // Highlight comments starting with *
            Regex("(?m)^\\s*\\*.*$").findAll(raw).forEach { m ->
                addStyle(SpanStyle(color = Color.Gray), m.range.first, m.range.last + 1)
            }
            // Highlight /SUBCOMMANDS
            Regex("/[A-Za-z_]+").findAll(raw).forEach { m ->
                val sub = m.value.drop(1).uppercase(Locale.US)
                if (sub in SyntaxEngine.knownSubcommands) {
                    addStyle(SpanStyle(color = subColor, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
                }
            }
            // Highlight recognized commands & keywords
            Regex("\\b[A-Za-z_]+\\b").findAll(raw).forEach { m ->
                val w = m.value.uppercase(Locale.US)
                when {
                    w in SyntaxEngine.knownCommands -> {
                        addStyle(SpanStyle(color = cmdColor, fontWeight = FontWeight.Bold), m.range.first, m.range.last + 1)
                    }
                    w in SyntaxEngine.knownKeywords -> {
                        addStyle(SpanStyle(color = kwColor, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
                    }
                }
            }
        }
        return TransformedText(annotated, OffsetMapping.Identity)
    }
}
