package com.example.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BubbleChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.StatisticsEngine
import com.example.model.AppOptions
import com.example.model.ChartSpec
import com.example.model.ChartStatistic
import com.example.model.ChartType
import com.example.model.Dataset
import com.example.model.ErrorBarType
import com.example.model.MeasurementLevel
import com.example.ui.components.ChartRenderer
import com.example.ui.components.MeasurementIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ChartBuilderDialog(
    dataset: Dataset,
    options: AppOptions,
    initialChartType: ChartType = ChartType.SIMPLE_BAR,
    onDismiss: () -> Unit,
    onCreateChart: (
        ChartType,
        String?,
        String?,
        String?,
        ChartStatistic,
        ErrorBarType,
        String,
        String,
        String,
        Boolean
    ) -> Unit,
    onPasteSyntax: (ChartType, String?, String?, String?, String) -> Unit
) {
    var selectedType by remember(initialChartType) { mutableStateOf(initialChartType) }
    var xVar by remember { mutableStateOf<String?>(null) }
    var yVar by remember { mutableStateOf<String?>(null) }
    var clusterVar by remember { mutableStateOf<String?>(null) }
    var activeDropZone by remember { mutableIntStateOf(0) } // 0 = X, 1 = Y, 2 = Cluster
    var tempMeasures by remember { mutableStateOf<Map<String, MeasurementLevel>>(emptyMap()) }

    var statistic by remember(initialChartType) {
        mutableStateOf(if (initialChartType == ChartType.ERROR_BAR) ChartStatistic.MEAN else ChartStatistic.COUNT)
    }
    var errorBarType by remember(initialChartType) {
        mutableStateOf(if (initialChartType == ChartType.ERROR_BAR) ErrorBarType.CI_95 else ErrorBarType.NONE)
    }
    var showNormalCurve by remember { mutableStateOf(true) }

    var enableTitle1 by remember { mutableStateOf(false) }
    var title1Text by remember { mutableStateOf("") }
    var enableSubtitle by remember { mutableStateOf(false) }
    var subtitleText by remember { mutableStateOf("") }
    var enableFootnote by remember { mutableStateOf(false) }
    var footnoteText by remember { mutableStateOf("") }

    var bottomTab by remember { mutableIntStateOf(0) } // 0=Gallery, 1=Variables, 2=Element Properties, 3=Titles/Footnotes
    var selectedGalleryCategory by remember(initialChartType) { mutableStateOf(initialChartType.category) }
    var varSearchQuery by remember { mutableStateOf("") }

    // Live Preview ChartSpec computed off main thread when X variable is chosen!
    var previewSpec by remember { mutableStateOf<ChartSpec?>(null) }
    var isPreviewLoading by remember { mutableStateOf(false) }

    LaunchedEffect(
        selectedType, xVar, yVar, clusterVar, statistic, errorBarType,
        enableTitle1, title1Text, enableSubtitle, subtitleText, enableFootnote, footnoteText,
        showNormalCurve, dataset, options
    ) {
        val currentX = xVar
        if (currentX == null) {
            previewSpec = null
            isPreviewLoading = false
            return@LaunchedEffect
        }
        isPreviewLoading = true
        previewSpec = withContext(Dispatchers.Default) {
            StatisticsEngine.buildChart(
                dataset = dataset,
                chartType = selectedType,
                xVarName = currentX,
                yVarName = yVar,
                clusterVarName = clusterVar,
                statistic = statistic,
                errorBarType = errorBarType,
                title = if (enableTitle1) title1Text.ifBlank { "T1" } else "",
                subtitle = if (enableSubtitle) subtitleText else "",
                footnote = if (enableFootnote) footnoteText else "",
                showNormalCurve = showNormalCurve,
                options = options
            )
        }
        isPreviewLoading = false
    }

    SpssDialogShell(
        title = "Chart Builder",
        subtitle = "Graphs > Chart Builder...",
        onDismiss = onDismiss,
        okEnabled = xVar != null,
        onOk = {
            onCreateChart(
                selectedType,
                xVar,
                yVar,
                clusterVar,
                statistic,
                errorBarType,
                if (enableTitle1) title1Text else "",
                if (enableSubtitle) subtitleText else "",
                if (enableFootnote) footnoteText else "",
                showNormalCurve
            )
        },
        onPaste = {
            onPasteSyntax(selectedType, xVar, yVar, clusterVar, if (enableTitle1) title1Text else "")
        },
        onReset = {
            xVar = null; yVar = null; clusterVar = null
            statistic = ChartStatistic.COUNT; errorBarType = ErrorBarType.NONE
            enableTitle1 = false; title1Text = ""
        }
    ) {
        // Canvas / Drop Zone Preview Area
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Canvas: ${selectedType.label}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (xVar == null) "Select Gallery & assign Variables" else "Live Preview",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Drop Zones: X-Axis, Y-Axis, Cluster on X
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DropZoneBox(
                        label = "X-Axis?",
                        value = xVar,
                        active = activeDropZone == 0,
                        modifier = Modifier.weight(1f),
                        onTap = { activeDropZone = 0; bottomTab = 1 },
                        onClear = { xVar = null }
                    )
                    DropZoneBox(
                        label = "Y-Axis? (${statistic.label})",
                        value = yVar,
                        active = activeDropZone == 1,
                        modifier = Modifier.weight(1f),
                        onTap = { activeDropZone = 1; bottomTab = 1 },
                        onClear = { yVar = null; statistic = ChartStatistic.COUNT }
                    )
                    if (selectedType in listOf(ChartType.CLUSTERED_BAR, ChartType.STACKED_BAR, ChartType.ERROR_BAR, ChartType.LINE, ChartType.SCATTER)) {
                        DropZoneBox(
                            label = "Cluster / Color?",
                            value = clusterVar,
                            active = activeDropZone == 2,
                            modifier = Modifier.weight(1f),
                            onTap = { activeDropZone = 2; bottomTab = 1 },
                            onClear = { clusterVar = null }
                        )
                    }
                }

                if (isPreviewLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                val loadedSpec = previewSpec
                if (loadedSpec != null) {
                    ChartRenderer(spec = loadedSpec)
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Tap a Drop Zone above, then pick a Variable in the Variables tab",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        TabRow(selectedTabIndex = bottomTab) {
            Tab(selected = bottomTab == 0, onClick = { bottomTab = 0 }, text = { Text("Gallery", fontSize = 11.sp) })
            Tab(selected = bottomTab == 1, onClick = { bottomTab = 1 }, text = { Text("Variables", fontSize = 11.sp) })
            Tab(selected = bottomTab == 2, onClick = { bottomTab = 2 }, text = { Text("Properties", fontSize = 11.sp) })
            Tab(selected = bottomTab == 3, onClick = { bottomTab = 3 }, text = { Text("Titles", fontSize = 11.sp) })
        }

        Spacer(Modifier.height(10.dp))

        when (bottomTab) {
            0 -> {
                val galleryCharts = remember {
                    ChartType.entries.filter {
                        it !in listOf(
                            ChartType.PP_PLOT,
                            ChartType.QQ_PLOT,
                            ChartType.SCREE_PLOT,
                            ChartType.KAPLAN_MEIER,
                            ChartType.PATH_DIAGRAM,
                            ChartType.DENDROGRAM
                        )
                    }
                }
                val categories = galleryCharts.map { it.category }.distinct()
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        val isSel = selectedGalleryCategory == cat
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable {
                                selectedGalleryCategory = cat
                                galleryCharts.firstOrNull { it.category == cat }?.let { selectedType = it }
                            }
                        ) {
                            Text(
                                text = cat,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    galleryCharts.filter { it.category == selectedGalleryCategory }.forEach { ct ->
                        val isSel = selectedType == ct
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .width(130.dp)
                                .border(if (isSel) 2.dp else 1.dp, if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                                .clickable {
                                    selectedType = ct
                                    if (ct == ChartType.ERROR_BAR) {
                                        if (errorBarType == ErrorBarType.NONE) errorBarType = ErrorBarType.CI_95
                                        if (statistic == ChartStatistic.COUNT) statistic = ChartStatistic.MEAN
                                    }
                                }
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    when (ct) {
                                        ChartType.PIE -> Icons.Default.PieChart
                                        ChartType.LINE, ChartType.AREA -> Icons.Default.ShowChart
                                        ChartType.SCATTER -> Icons.Default.BubbleChart
                                        else -> Icons.Default.BarChart
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(ct.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
            1 -> {
                val filteredVars = remember(dataset.variables, varSearchQuery) {
                    val q = varSearchQuery.trim()
                    if (q.isEmpty()) dataset.variables
                    else dataset.variables.filter {
                        it.name.contains(q, ignoreCase = true) || it.label.contains(q, ignoreCase = true)
                    }
                }
                Text(
                    text = "Tap a variable to place in ${when (activeDropZone) { 0 -> "X-Axis"; 1 -> "Y-Axis"; else -> "Cluster" }} (${filteredVars.size}/${dataset.variables.size} fields). Scroll to view all variables.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                if (dataset.variables.size > 6) {
                    OutlinedTextField(
                        value = varSearchQuery,
                        onValueChange = { varSearchQuery = it },
                        placeholder = { Text("Filter variables...", style = MaterialTheme.typography.bodySmall) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        trailingIcon = if (varSearchQuery.isNotEmpty()) {
                            {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Clear filter",
                                    modifier = Modifier.size(16.dp).clickable { varSearchQuery = "" }
                                )
                            }
                        } else null,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chart_var_search_input")
                    )
                    Spacer(Modifier.height(6.dp))
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 260.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                        .padding(4.dp)
                        .testTag("chart_variables_list"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    items(filteredVars, key = { it.name }) { v ->
                        val effectiveMeasure = tempMeasures[v.name] ?: v.measure
                        var showLevelMenu by remember { mutableStateOf(false) }
                        val roleBadge = when (v.name) {
                            xVar -> "X"
                            yVar -> "Y"
                            clusterVar -> "C"
                            else -> null
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (roleBadge != null) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    when (activeDropZone) {
                                        0 -> xVar = v.name
                                        1 -> {
                                            yVar = v.name
                                            if (effectiveMeasure == MeasurementLevel.SCALE && statistic == ChartStatistic.COUNT) {
                                                statistic = ChartStatistic.MEAN
                                            }
                                        }
                                        2 -> clusterVar = v.name
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("chart_var_item_${v.name}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                MeasurementIcon(measure = effectiveMeasure, type = v.type, size = 16.dp)
                                Text(
                                    text = if (v.label.isNotBlank()) "${v.label} [${v.name}]" else v.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (roleBadge != null) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    ) {
                                        Text(
                                            text = roleBadge,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Box {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.clickable { showLevelMenu = true }
                                    ) {
                                        Text(
                                            text = effectiveMeasure.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                    DropdownMenu(expanded = showLevelMenu, onDismissRequest = { showLevelMenu = false }) {
                                        MeasurementLevel.entries.forEach { lvl ->
                                            DropdownMenuItem(
                                                text = { Text(lvl.displayName) },
                                                onClick = {
                                                    tempMeasures = tempMeasures + (v.name to lvl)
                                                    showLevelMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                Text("Statistic:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChartStatistic.entries.forEach { st ->
                        val isSel = statistic == st
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isSel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .border(1.dp, if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                                .clickable { statistic = st }
                        ) {
                            Text(st.label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Error Bars Represent:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                ErrorBarType.entries.forEach { eb ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { errorBarType = eb }) {
                        RadioButton(selected = errorBarType == eb, onClick = { errorBarType = eb })
                        Text(eb.label, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (selectedType == ChartType.HISTOGRAM) {
                    CheckOption("Display normal curve", showNormalCurve, Modifier.fillMaxWidth()) { showNormalCurve = it }
                }
            }
            3 -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = enableTitle1, onCheckedChange = { enableTitle1 = it })
                    Text("Title 1", style = MaterialTheme.typography.bodyMedium)
                }
                if (enableTitle1) {
                    OutlinedTextField(
                        value = title1Text,
                        onValueChange = { title1Text = it },
                        label = { Text("Content (e.g. Income by Job Satisfaction)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = enableSubtitle, onCheckedChange = { enableSubtitle = it })
                    Text("Subtitle", style = MaterialTheme.typography.bodyMedium)
                }
                if (enableSubtitle) {
                    OutlinedTextField(
                        value = subtitleText,
                        onValueChange = { subtitleText = it },
                        label = { Text("Subtitle Content") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = enableFootnote, onCheckedChange = { enableFootnote = it })
                    Text("Footnote 1", style = MaterialTheme.typography.bodyMedium)
                }
                if (enableFootnote) {
                    OutlinedTextField(
                        value = footnoteText,
                        onValueChange = { footnoteText = it },
                        label = { Text("Footnote Content") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun DropZoneBox(
    label: String,
    value: String?,
    active: Boolean,
    modifier: Modifier,
    onTap: () -> Unit,
    onClear: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        modifier = modifier
            .border(
                width = if (active) 1.8.dp else 1.dp,
                color = if (active) MaterialTheme.colorScheme.primary else Color(0xFF94A3B8),
                shape = RoundedCornerShape(6.dp)
            )
            .clickable(onClick = onTap)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(value ?: "(drop)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            if (value != null) {
                Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(14.dp).clickable(onClick = onClear))
            }
        }
    }
}
