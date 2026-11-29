package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.KeyboardDoubleArrowUp
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PivotTableChart
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.ViewSidebar
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.PivotTableBuilder
import com.example.engine.StatisticsEngine
import com.example.i18n.LocalAppStrings
import com.example.model.OutputNode
import com.example.model.OutputSection
import com.example.ui.components.ChartRenderer
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.VazirmatnFamily
import com.example.ui.theme.containsPersianOrArabic
import com.example.viewmodel.ActiveDialog
import com.example.viewmodel.OutputViewerUiState
import kotlinx.coroutines.launch

private data class ViewerFlatItem(
    val key: String,
    val sectionId: String,
    val node: OutputNode
)

@Composable
fun OutputViewerScreen(
    state: OutputViewerUiState,
    onToggleSectionExpanded: (String) -> Unit,
    onSetAllSectionsExpanded: (Boolean) -> Unit = {},
    onToggleSectionVisible: (String) -> Unit,
    onToggleNodeVisible: (String, String) -> Unit,
    onMoveSection: (String, Int) -> Unit,
    onDeleteSection: (String) -> Unit,
    onEnsureSectionVisible: (String) -> Unit,
    onEnsureNodeVisible: (String, String) -> Unit,
    onToggleSectionSelected: (String) -> Unit,
    onUpdatePivotNode: (String, String, (OutputNode.PivotTableNode) -> OutputNode.PivotTableNode) -> Unit,
    onShowAllHidden: () -> Unit,
    onClearOutput: () -> Unit,
    onCopyOutput: () -> Unit,
    onOpenDialog: (ActiveDialog) -> Unit
) {
    val s = LocalAppStrings.current
    var showOutlineOnCompact by remember { mutableStateOf(false) }
    var showOutlineOnWide by remember { mutableStateOf(true) }
    var activePivotIds by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingScrollTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }
    val contentsListState = rememberLazyListState()
    val contentsHScroll = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    val visibleSections = remember(state.outputSections) {
        state.outputSections.filter { it.isVisible }
    }

    val flatItems = remember(visibleSections) {
        buildList {
            visibleSections.forEach { sec ->
                sec.nodes.forEach { n ->
                    if (n.isVisible) {
                        add(ViewerFlatItem(key = "${sec.id}::${n.id}", sectionId = sec.id, node = n))
                    }
                }
            }
        }
    }

    LaunchedEffect(pendingScrollTarget, flatItems) {
        val target = pendingScrollTarget ?: return@LaunchedEffect
        val (secId, nodeId) = target
        val idx = if (nodeId != null) {
            flatItems.indexOfFirst { it.sectionId == secId && it.node.id == nodeId }
        } else {
            flatItems.indexOfFirst { it.sectionId == secId }
        }
        if (idx >= 0) {
            contentsListState.animateScrollToItem(idx)
            pendingScrollTarget = null
        }
    }

    val jumpToSection: (String) -> Unit = { secId ->
        onEnsureSectionVisible(secId)
        pendingScrollTarget = secId to null
    }

    val jumpToNode: (String, String) -> Unit = { secId, nodeId ->
        onEnsureNodeVisible(secId, nodeId)
        pendingScrollTarget = secId to nodeId
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 680.dp
        val showOutline = if (isWide) showOutlineOnWide else showOutlineOnCompact

        Column(modifier = Modifier.fillMaxSize()) {
            // Output Viewer Action Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (isWide) showOutlineOnWide = !showOutlineOnWide
                        else showOutlineOnCompact = !showOutlineOnCompact
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp).testTag("viewer_outline_toggle")
                ) {
                    Icon(Icons.Default.ViewSidebar, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.outline, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { onOpenDialog(ActiveDialog.ExportOutput) },
                    enabled = state.outputSections.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp).testTag("viewer_export_button")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.exportBtn, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onCopyOutput,
                    enabled = state.outputSections.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.copyBtn, style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onShowAllHidden,
                    enabled = state.outputSections.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.showAllBtn, style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onClearOutput,
                    enabled = state.outputSections.isNotEmpty(),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.ClearAll, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(s.clearBtn, style = MaterialTheme.typography.labelMedium)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            if (state.outputSections.isEmpty()) {
                EmptyOutputState(onOpenDialog)
            } else {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (showOutline) {
                        OutlinePane(
                            sections = state.outputSections,
                            selectedIds = state.selectedOutputSectionIds,
                            onJumpToSection = { secId ->
                                jumpToSection(secId)
                                if (!isWide) showOutlineOnCompact = false
                            },
                            onJumpToNode = { secId, nodeId ->
                                jumpToNode(secId, nodeId)
                                if (!isWide) showOutlineOnCompact = false
                            },
                            onToggleExpanded = onToggleSectionExpanded,
                            onSetAllExpanded = onSetAllSectionsExpanded,
                            onToggleVisible = onToggleSectionVisible,
                            onToggleNodeVisible = onToggleNodeVisible,
                            onMoveSection = onMoveSection,
                            onDeleteSection = onDeleteSection,
                            onToggleSelected = onToggleSectionSelected,
                            modifier = Modifier
                                .width(if (isWide) 248.dp else 224.dp)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surface)
                        )
                        VerticalDivider(color = MaterialTheme.colorScheme.outline)
                    }

                // Right Contents Pane with Vertical + Horizontal Scroll and Translucent Elevator Buttons
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    val contentViewportWidth = (maxWidth - 28.dp).coerceAtLeast(180.dp)

                    LazyColumn(
                        state = contentsListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("output_contents_list"),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(flatItems, key = { it.key }) { item ->
                            val node = item.node
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("output_node_${item.sectionId}_${node.id}")
                            ) {
                                when (node) {
                                    is OutputNode.TitleNode -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(contentsHScroll)
                                        ) {
                                            Text(
                                                text = node.text,
                                                style = MaterialTheme.typography.headlineSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                textAlign = if (state.alignTitleCenter) TextAlign.Center else TextAlign.Start,
                                                softWrap = false,
                                                modifier = Modifier.widthIn(min = contentViewportWidth)
                                            )
                                        }
                                    }
                                    is OutputNode.LogNode -> {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(contentsHScroll)
                                            ) {
                                                Text(
                                                    text = node.syntax,
                                                    fontFamily = JetBrainsMonoFamily,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(10.dp)
                                                )
                                            }
                                        }
                                    }
                                    is OutputNode.TextNode -> {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.surface,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(contentsHScroll)
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .widthIn(min = contentViewportWidth)
                                                        .padding(12.dp)
                                                ) {
                                                    Text(node.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(node.body, style = MaterialTheme.typography.bodySmall)
                                                }
                                            }
                                        }
                                    }
                                    is OutputNode.PivotTableNode -> {
                                        val isActive = activePivotIds == (item.sectionId to node.id)
                                        PivotTableCard(
                                            node = node,
                                            isActive = isActive,
                                            onActivate = { activePivotIds = item.sectionId to node.id },
                                            onSelectLayer = { dim, value ->
                                                onUpdatePivotNode(item.sectionId, node.id) { cur ->
                                                    cur.copy(selectedLayerValues = cur.selectedLayerValues + (dim to value))
                                                }
                                            },
                                            onOpenPivotTrays = { onOpenDialog(ActiveDialog.PivotEditor(item.sectionId, node.id)) },
                                            onOpenTableLooks = { onOpenDialog(ActiveDialog.TableLooksEditor(item.sectionId, node.id)) },
                                            onTermHelp = { term ->
                                                val def = StatisticsEngine.glossaryDefinitions.entries.firstOrNull { term.contains(it.key, ignoreCase = true) }
                                                if (def != null) {
                                                    onOpenDialog(ActiveDialog.WhatsThisPopup(def.key, def.value))
                                                }
                                            }
                                        )
                                    }
                                    is OutputNode.ChartNode -> {
                                        val minChartWidth = if (node.chartSpec.categories.size > 8) {
                                            maxOf(contentViewportWidth, (node.chartSpec.categories.size * 44).dp)
                                        } else {
                                            contentViewportWidth
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(contentsHScroll)
                                        ) {
                                            ChartRenderer(
                                                spec = node.chartSpec,
                                                modifier = Modifier.width(minChartWidth)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Two translucent frosted-glass elevator buttons moving along with viewport scroll
                    if (flatItems.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 8.dp)
                                .graphicsLayer { alpha = 0.45f },
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                tonalElevation = 2.dp,
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .size(48.dp)
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                        CircleShape
                                    )
                                    .clip(CircleShape)
                                    .clickable {
                                        coroutineScope.launch {
                                            contentsListState.animateScrollToItem(0)
                                        }
                                    }
                                    .testTag("output_elevator_top")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.KeyboardDoubleArrowUp,
                                        contentDescription = if (s.isPersian) "رفتن به بالا" else "Scroll to Top",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                tonalElevation = 2.dp,
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .size(48.dp)
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                        CircleShape
                                    )
                                    .clip(CircleShape)
                                    .clickable {
                                        coroutineScope.launch {
                                            if (flatItems.isNotEmpty()) {
                                                contentsListState.animateScrollToItem(flatItems.lastIndex)
                                                val info = contentsListState.layoutInfo
                                                val lastVisible = info.visibleItemsInfo.lastOrNull { it.index == flatItems.lastIndex }
                                                if (lastVisible != null) {
                                                    val extra = (lastVisible.offset + lastVisible.size) - info.viewportEndOffset
                                                    if (extra > 0) {
                                                        contentsListState.animateScrollBy(extra.toFloat())
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    .testTag("output_elevator_bottom")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.KeyboardDoubleArrowDown,
                                        contentDescription = if (s.isPersian) "رفتن به انتها" else "Scroll to Bottom",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
private fun OutlinePane(
    sections: List<OutputSection>,
    selectedIds: Set<String>,
    onJumpToSection: (String) -> Unit,
    onJumpToNode: (String, String) -> Unit,
    onToggleExpanded: (String) -> Unit,
    onSetAllExpanded: (Boolean) -> Unit,
    onToggleVisible: (String) -> Unit,
    onToggleNodeVisible: (String, String) -> Unit,
    onMoveSection: (String, Int) -> Unit,
    onDeleteSection: (String) -> Unit,
    onToggleSelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalAppStrings.current
    val outlineHScroll = rememberScrollState()
    val allExpanded = sections.isNotEmpty() && sections.all { it.isExpanded }
    LazyColumn(
        modifier = modifier
            .padding(6.dp)
            .testTag("outline_pane_list"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(outlineHScroll)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = s.outline,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        softWrap = false
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onSetAllExpanded(!allExpanded) }
                            .testTag("outline_collapse_all_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (allExpanded) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
                                contentDescription = if (allExpanded) s.outlineCollapseAll else s.outlineExpandAll,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (allExpanded) s.outlineCollapseAll else s.outlineExpandAll,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                softWrap = false
                            )
                        }
                    }
                }
                Text(
                    text = s.jumpToSectionHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = false
                )
            }
            HorizontalDivider()
        }
        items(sections, key = { it.id }) { sec ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(4.dp)
                    .testTag("outline_item_${sec.id}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(outlineHScroll),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onToggleExpanded(sec.id) }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            if (sec.isExpanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                            contentDescription = "Expand",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    IconButton(onClick = { onToggleVisible(sec.id) }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            if (sec.isVisible) Icons.AutoMirrored.Filled.MenuBook else Icons.Default.Book,
                            contentDescription = "Toggle Visibility",
                            modifier = Modifier.size(16.dp),
                            tint = if (sec.isVisible) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onToggleSelected(sec.id) }, modifier = Modifier.size(26.dp)) {
                        Icon(
                            if (sec.id in selectedIds) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                            contentDescription = "Select for export",
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Text(
                        text = sec.title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = false,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable { onJumpToSection(sec.id) }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .testTag("outline_jump_${sec.id}")
                    )
                }

                if (sec.isExpanded) {
                    sec.nodes.forEach { n ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(outlineHScroll)
                                .padding(start = 24.dp, top = 2.dp, bottom = 2.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onJumpToNode(sec.id, n.id) }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("outline_jump_node_${n.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onToggleNodeVisible(sec.id, n.id) },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(
                                    if (n.isVisible) Icons.AutoMirrored.Filled.MenuBook else Icons.Default.Book,
                                    contentDescription = "Toggle Item",
                                    modifier = Modifier.size(13.dp),
                                    tint = if (n.isVisible) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = n.label,
                                style = MaterialTheme.typography.bodySmall,
                                softWrap = false,
                                maxLines = 1,
                                color = if (n.isVisible) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 22.dp, top = 2.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { onMoveSection(sec.id, -1) },
                            modifier = Modifier.size(28.dp).testTag("outline_move_up_${sec.id}")
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up", modifier = Modifier.size(15.dp))
                        }
                        IconButton(
                            onClick = { onMoveSection(sec.id, 1) },
                            modifier = Modifier.size(28.dp).testTag("outline_move_down_${sec.id}")
                        ) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down", modifier = Modifier.size(15.dp))
                        }
                        IconButton(
                            onClick = { onDeleteSection(sec.id) },
                            modifier = Modifier.size(28.dp).testTag("outline_delete_${sec.id}")
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = s.deleteSection,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.pivotGridCell(borderColor: Color): Modifier = this.drawBehind {
    val stroke = 0.5.dp.toPx()
    drawLine(
        color = borderColor,
        start = Offset(0f, size.height - stroke / 2f),
        end = Offset(size.width, size.height - stroke / 2f),
        strokeWidth = stroke
    )
    drawLine(
        color = borderColor,
        start = Offset(size.width - stroke / 2f, 0f),
        end = Offset(size.width - stroke / 2f, size.height),
        strokeWidth = stroke
    )
}

@Composable
private fun PivotTableCard(
    node: OutputNode.PivotTableNode,
    isActive: Boolean,
    onActivate: () -> Unit,
    onSelectLayer: (String, String) -> Unit,
    onOpenPivotTrays: () -> Unit,
    onOpenTableLooks: () -> Unit,
    onTermHelp: (String) -> Unit
) {
    val grid = remember(node) { PivotTableBuilder.buildGrid(node) }
    val pageSize = 100
    val totalRows = grid.rows.size
    val totalPages = ((totalRows + pageSize - 1) / pageSize).coerceAtLeast(1)
    var currentPage by remember(node.id, totalRows) { mutableIntStateOf(0) }
    val clampedPage = currentPage.coerceIn(0, totalPages - 1)
    val startIdx = clampedPage * pageSize
    val endIdx = (startIdx + pageSize).coerceAtMost(totalRows)
    val visibleRows = remember(grid, startIdx, endIdx) {
        if (totalRows <= pageSize) grid.rows else grid.rows.subList(startIdx, endIdx)
    }

    val look = node.tableLookStyle
    val headerBg = Color(look.headerBgHex)
    val headerText = Color(look.headerTextHex)
    val rowBg = Color(look.rowLabelBgHex)
    val rowText = Color(look.rowLabelTextHex)
    val dataBg = Color(look.dataBgHex)
    val altBg = look.alternateRowBgHex?.let { Color(it) } ?: dataBg
    val dataText = Color(look.dataTextHex)
    val borderCol = Color(look.borderHex)
    val titleCol = Color(node.titleColorHex ?: look.titleTextHex)

    val rowDimHeaders = if (node.rowDimensions.isEmpty()) listOf("Item") else node.rowDimensions
    val rowDimCount = rowDimHeaders.size
    val colCount = grid.colHeaders.size
    val rowDimW = 126.dp
    val colW = 96.dp
    val hScroll = rememberScrollState()
    val density = LocalDensity.current

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = if (isActive) 4.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isActive) 2.dp else 1.dp,
                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable { onActivate() }
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isActive) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Active Pivot Table",
                        tint = Color(0xFFDC2626),
                        modifier = Modifier.size(18.dp).padding(end = 4.dp)
                    )
                }
                Text(
                    text = node.title,
                    fontSize = (node.titleFontSp ?: 15).sp,
                    fontWeight = FontWeight.Bold,
                    color = titleCol,
                    modifier = Modifier.weight(1f)
                )
            }

            if (isActive) {
                val s = LocalAppStrings.current
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenPivotTrays,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.PivotTableChart, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.pivotingTrays, fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = onOpenTableLooks,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.tableLooksEdit, fontSize = 11.sp)
                    }
                    val ctx = LocalContext.current
                    OutlinedButton(
                        onClick = {
                            val txt = PivotTableBuilder.formatAsPlainText(node)
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Pivot Table", txt))
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.copyTable, fontSize = 11.sp)
                    }
                }
            }

            // Layer filter dropdowns
            if (grid.layerOptions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    grid.layerOptions.forEach { (dim, opts) ->
                        var expanded by remember { mutableStateOf(false) }
                        val selectedVal = node.selectedLayerValues[dim] ?: opts.firstOrNull().orEmpty()
                        Box {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                                    .clickable { expanded = true }
                            ) {
                                Text(
                                    text = "$dim: $selectedVal ▾",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                opts.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt) },
                                        onClick = { expanded = false; onSelectLayer(dim, opt) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Horizontally windowed & paginated Pivot Table Grid
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val viewportPx = with(density) { maxWidth.toPx() }
                val rowDimTotalPx = with(density) { (rowDimW * rowDimCount).toPx() }
                val colWPx = with(density) { colW.toPx() }.coerceAtLeast(1f)

                val visibleColRange by remember(colCount, viewportPx, rowDimTotalPx, colWPx) {
                    derivedStateOf {
                        if (colCount <= 0) {
                            IntRange.EMPTY
                        } else {
                            val scrollStart = (hScroll.value - rowDimTotalPx).coerceAtLeast(0f)
                            val scrollEnd = (hScroll.value + viewportPx - rowDimTotalPx).coerceAtLeast(0f)
                            val first = ((scrollStart / colWPx).toInt() - 1).coerceIn(0, colCount - 1)
                            val last = ((scrollEnd / colWPx).toInt() + 1).coerceIn(first, colCount - 1)
                            first..last
                        }
                    }
                }
                val leadingSpacerW = if (visibleColRange.isEmpty()) 0.dp else colW * visibleColRange.first
                val trailingSpacerW = if (visibleColRange.isEmpty()) 0.dp else colW * (colCount - 1 - visibleColRange.last).coerceAtLeast(0)

                Row(modifier = Modifier.horizontalScroll(hScroll)) {
                    Column(modifier = Modifier.border(look.borderWidthDp.dp, borderCol)) {
                        // Header
                        Row(modifier = Modifier.background(headerBg)) {
                            rowDimHeaders.forEach { rh ->
                                Box(
                                    modifier = Modifier
                                        .width(rowDimW)
                                        .pivotGridCell(borderCol)
                                        .clickable { onTermHelp(rh) }
                                        .padding(horizontal = look.cellPaddingH.dp, vertical = look.cellPaddingV.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(rh, fontFamily = if (containsPersianOrArabic(rh)) VazirmatnFamily else MaterialTheme.typography.labelMedium.fontFamily, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = headerText)
                                }
                            }
                            if (leadingSpacerW > 0.dp) Spacer(Modifier.width(leadingSpacerW))
                            for (cIdx in visibleColRange) {
                                val ch = grid.colHeaders[cIdx]
                                Box(
                                    modifier = Modifier
                                        .width(colW)
                                        .pivotGridCell(borderCol)
                                        .clickable { onTermHelp(ch) }
                                        .padding(horizontal = look.cellPaddingH.dp, vertical = look.cellPaddingV.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(ch, fontFamily = if (containsPersianOrArabic(ch)) VazirmatnFamily else MaterialTheme.typography.labelMedium.fontFamily, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = headerText, textAlign = TextAlign.Center)
                                }
                            }
                            if (trailingSpacerW > 0.dp) Spacer(Modifier.width(trailingSpacerW))
                        }

                        // Rows (paginated & horizontally windowed)
                        visibleRows.forEachIndexed { rIdx, r ->
                            val bg = if ((startIdx + rIdx) % 2 == 1) altBg else dataBg
                            Row {
                                r.rowDimLabels.forEach { lbl ->
                                    Box(
                                        modifier = Modifier
                                            .width(rowDimW)
                                            .background(rowBg)
                                            .pivotGridCell(borderCol)
                                            .clickable { onTermHelp(lbl) }
                                            .padding(horizontal = look.cellPaddingH.dp, vertical = look.cellPaddingV.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = lbl,
                                            fontFamily = if (containsPersianOrArabic(lbl)) VazirmatnFamily else MaterialTheme.typography.bodySmall.fontFamily,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (r.isTotal) FontWeight.Bold else FontWeight.Medium,
                                            color = rowText
                                        )
                                    }
                                }
                                if (leadingSpacerW > 0.dp) Spacer(Modifier.width(leadingSpacerW))
                                for (cIdx in visibleColRange) {
                                    val cv = r.cellValues.getOrElse(cIdx) { "" }
                                    Box(
                                        modifier = Modifier
                                            .width(colW)
                                            .background(bg)
                                            .pivotGridCell(borderCol)
                                            .padding(horizontal = look.cellPaddingH.dp, vertical = look.cellPaddingV.dp),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        Text(
                                            text = cv,
                                            fontFamily = if (containsPersianOrArabic(cv)) VazirmatnFamily else JetBrainsMonoFamily,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (r.isTotal) FontWeight.Bold else FontWeight.Normal,
                                            color = dataText
                                        )
                                    }
                                }
                                if (trailingSpacerW > 0.dp) Spacer(Modifier.width(trailingSpacerW))
                            }
                        }
                    }
                }
            }

            if (totalRows > pageSize) {
                val s = LocalAppStrings.current
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (s.isPersian) "ردیف‌های ${startIdx + 1} تا $endIdx از $totalRows" else "Rows ${startIdx + 1}–$endIdx of $totalRows",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = { if (clampedPage > 0) currentPage = clampedPage - 1 },
                            enabled = clampedPage > 0,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text(if (s.isPersian) "قبلی" else "Prev", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { if (clampedPage < totalPages - 1) currentPage = clampedPage + 1 },
                            enabled = clampedPage < totalPages - 1,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text(if (s.isPersian) "بعدی" else "Next", fontSize = 11.sp)
                        }
                    }
                }
            }

            if (node.footnote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(node.footnote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = "Tip: Tap table to edit/pivot • Tap terms like 'Expected Count' or 'Valid Percent' for What's This?",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun EmptyOutputState(onOpenDialog: (ActiveDialog) -> Unit) {
    val s = LocalAppStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Default.BarChart,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(52.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = s.outputReadyTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = s.outputReadyDesc,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { onOpenDialog(ActiveDialog.Frequencies) }) {
                Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (s.isPersian) "فراوانی‌ها" else "Frequencies")
            }
            OutlinedButton(onClick = { onOpenDialog(ActiveDialog.ChartBuilder) }) {
                Icon(Icons.Default.BarChart, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (s.isPersian) "نمودارساز" else "Chart Builder")
            }
        }
    }
}
