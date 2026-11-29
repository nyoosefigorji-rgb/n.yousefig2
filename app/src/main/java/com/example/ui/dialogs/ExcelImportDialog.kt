package com.example.ui.dialogs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ExcelSheet
import com.example.data.ExcelSheetPreview
import com.example.data.ExcelWorkbook
import com.example.i18n.LocalAppStrings
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.VazirmatnFamily
import com.example.ui.theme.containsPersianOrArabic

@Composable
fun ExcelImportWizardDialog(
    workbook: ExcelWorkbook,
    onPickFile: () -> Unit,
    onDismiss: () -> Unit,
    onFinish: (ExcelSheetPreview, ExcelSheet?, Boolean, Boolean) -> Unit
) {
    val s = LocalAppStrings.current
    var selectedIndex by remember(workbook) { mutableIntStateOf(0) }
    var hasHeaderRow by remember(workbook) { mutableStateOf(true) }
    var normalizeDigits by remember(workbook) { mutableStateOf(true) }

    val previews = workbook.sheetPreviews
    val activePreview = previews.getOrElse(selectedIndex) {
        previews.firstOrNull() ?: ExcelSheetPreview(0, "Sheet1", "", 0, 0, emptyList())
    }
    val fallbackSheet = workbook.sheets.getOrNull(selectedIndex)

    SpssDialogShell(
        title = s.excelImportTitle,
        subtitle = "${workbook.fileName}  •  ${workbook.formatLabel}",
        onDismiss = onDismiss,
        okEnabled = previews.isNotEmpty() && activePreview.totalRows > 0,
        okLabel = s.excelImportSheetBtn,
        onOk = { onFinish(activePreview, fallbackSheet, hasHeaderRow, normalizeDigits) }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${s.excelDetectedSheets}: ${previews.size}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedButton(
                    onClick = onPickFile,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (s.isPersian) "انتخاب فایل اکسل" else "Browse .xlsx/.xls",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            Text(
                text = s.excelSelectSheet,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                previews.forEachIndexed { idx, sheet ->
                    val isSelected = idx == selectedIndex
                    val fontFam = if (s.isPersian || containsPersianOrArabic(sheet.name)) {
                        VazirmatnFamily
                    } else {
                        MaterialTheme.typography.labelMedium.fontFamily
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { selectedIndex = idx }
                            .testTag("excel_sheet_chip_$idx")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.TableChart,
                                contentDescription = null,
                                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Column {
                                Text(
                                    text = sheet.name,
                                    fontFamily = fontFam,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${sheet.totalRows} × ${sheet.colCount}",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            CheckOption(s.excelFirstRowHeaders, hasHeaderRow) { hasHeaderRow = it }
            CheckOption(s.excelNormalizeDigits, normalizeDigits) { normalizeDigits = it }

            HorizontalDivider()

            val previewTitle = if (s.isPersian) {
                "پیش‌نمایش شیت «${activePreview.name}» (${activePreview.totalRows} ردیف):"
            } else {
                "Preview of '${activePreview.name}' (${activePreview.totalRows} rows):"
            }
            Text(
                text = previewTitle,
                fontFamily = if (s.isPersian || containsPersianOrArabic(previewTitle)) VazirmatnFamily else MaterialTheme.typography.labelMedium.fontFamily,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )

            if (activePreview.previewRows.isEmpty()) {
                Text(
                    text = if (s.isPersian) "این شیت خالی است." else "This worksheet contains no cells.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else {
                val maxPreviewCols = activePreview.previewRows.maxOfOrNull { it.size }?.coerceAtMost(12) ?: 0
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                        .horizontalScroll(rememberScrollState())
                        .padding(6.dp)
                ) {
                    Column {
                        activePreview.previewRows.take(7).forEachIndexed { rIdx, row ->
                            val isHeader = hasHeaderRow && rIdx == 0
                            Row(
                                modifier = Modifier.background(
                                    if (isHeader) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    else if (rIdx % 2 == 1) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                    else MaterialTheme.colorScheme.surface
                                )
                            ) {
                                for (c in 0 until maxPreviewCols) {
                                    val cellVal = row.getOrElse(c) { "" }
                                    val usePersianFont = s.isPersian || containsPersianOrArabic(cellVal)
                                    Box(
                                        modifier = Modifier
                                            .width(96.dp)
                                            .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = cellVal.ifEmpty { "—" },
                                            fontFamily = if (usePersianFont) VazirmatnFamily else JetBrainsMonoFamily,
                                            fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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
