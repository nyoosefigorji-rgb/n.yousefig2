package com.example.ui.dialogs

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.CompatibilityAuditResult
import com.example.engine.CompatibilityStatus
import com.example.engine.ExternalReportExtract
import com.example.engine.ReportFileExtractor
import com.example.engine.ResearchWorkflowEngine
import com.example.i18n.LocalAppStrings
import com.example.model.Dataset
import com.example.model.OutputSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class ExternalWizardAttachment(
    val sourceId: String,
    val uri: Uri,
    val fileName: String,
    val sizeBytes: Long
)

@Composable
fun ResearchWorkflowDialog(
    dataset: Dataset,
    outputSections: List<OutputSection>,
    onDismiss: () -> Unit,
    onGenerateReport: (selectedSectionIds: Set<String>, externalAttachments: List<ExternalWizardAttachment>) -> Unit
) {
    val s = LocalAppStrings.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val selectedSectionIds = remember(outputSections) {
        mutableStateMapOf<String, Boolean>().apply {
            outputSections.forEach { put(it.id, it.isVisible) }
        }
    }
    val attachments = remember { mutableStateListOf<ExternalWizardAttachment>() }
    val preflightExtracts = remember { mutableStateMapOf<String, ExternalReportExtract>() }
    val preflightAudits = remember { mutableStateMapOf<String, CompatibilityAuditResult>() }
    var isAuditing by remember { mutableStateOf(false) }
    var rejectedFilesNotice by remember { mutableStateOf<String?>(null) }

    val openMultipleReportsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNullOrEmpty()) return@rememberLauncherForActivityResult
        val rejectedNames = mutableListOf<String>()
        uris.forEach { uri ->
            val (name, size) = queryDocMeta(ctx, uri)
            val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
            if (!ReportFileExtractor.isSupportedSelection(name, mime)) {
                rejectedNames.add(name)
                return@forEach
            }
            val entry = ExternalWizardAttachment(
                sourceId = "EXT-${UUID.randomUUID().toString().take(8)}",
                uri = uri,
                fileName = name,
                sizeBytes = size
            )
            if (attachments.none { it.uri == uri }) {
                attachments.add(entry)
            }
        }
        rejectedFilesNotice = if (rejectedNames.isNotEmpty()) {
            if (s.isPersian) {
                "فرمت پشتیبانی نمی‌شود (فقط TXT، Word، Excel، CSV، HTML و RTF مجاز است): ${rejectedNames.joinToString()}"
            } else {
                "Unsupported file(s) skipped (TXT, Word, Excel, CSV, HTML, RTF only): ${rejectedNames.joinToString()}"
            }
        } else {
            null
        }
    }

    val chosenOutlineIds = selectedSectionIds.filterValues { it }.keys
    val canGenerate = chosenOutlineIds.isNotEmpty() || attachments.isNotEmpty()

    SpssDialogShell(
        title = s.wizardTitle,
        subtitle = s.wizardSubtitle,
        onDismiss = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("research_workflow_dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Memory-only disclaimer banner
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = s.wizardMemoryOnlyNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }

            // Active Dataset Read-Only Context Strip
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (s.isPersian) "مرجع Dataset فعال (فقط‌خواندنی): ${dataset.fileName}"
                        else "Active Dataset Reference (Read-Only): ${dataset.fileName}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (s.isPersian) "مشاهدات: ${dataset.selectedCount()}/${dataset.cases.size} • متغیرها: ${dataset.variables.size}"
                        else "Cases: ${dataset.selectedCount()}/${dataset.cases.size} • Variables: ${dataset.variables.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Input A: Multi-select Outline Outputs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.wizardStepOutlineLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (outputSections.isNotEmpty()) {
                    val allChecked = chosenOutlineIds.size == outputSections.size
                    TextButton(
                        onClick = {
                            val target = !allChecked
                            outputSections.forEach { selectedSectionIds[it.id] = target }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(28.dp)
                    ) {
                        Text(
                            if (allChecked) (if (s.isPersian) "لغو همه" else "Clear")
                            else (if (s.isPersian) "انتخاب همه" else "Select All"),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            if (outputSections.isEmpty()) {
                Text(
                    text = if (s.isPersian) "خروجی در Outline وجود ندارد (اختیاری اگر فایل خارجی انتخاب کنید)." else "No Outline sections yet (optional if you attach external files).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    outputSections.forEach { sec ->
                        val checked = selectedSectionIds[sec.id] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { selectedSectionIds[sec.id] = !checked }
                                .padding(vertical = 2.dp)
                                .testTag("wizard_outline_${sec.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { selectedSectionIds[sec.id] = it }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sec.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${sec.nodes.size} items",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Input B: Multi-select External Files (TXT / Word / Excel / CSV / HTML / RTF)
            Text(
                text = s.wizardStepExternalLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        openMultipleReportsLauncher.launch(ReportFileExtractor.SUPPORTED_MIME_TYPES)
                    },
                    modifier = Modifier.weight(1f).testTag("wizard_add_files_btn")
                ) {
                    Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.wizardAddExternalFiles, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (attachments.isNotEmpty()) {
                    OutlinedButton(
                        enabled = !isAuditing,
                        onClick = {
                            isAuditing = true
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    attachments.forEach { att ->
                                        val ext = preflightExtracts[att.sourceId]
                                            ?: ReportFileExtractor.extractFromUri(ctx, att.uri, att.fileName, att.sourceId, att.sizeBytes)
                                                .also { preflightExtracts[att.sourceId] = it }
                                        preflightAudits[att.sourceId] = ResearchWorkflowEngine.auditExternalReport(dataset, ext)
                                    }
                                }
                                isAuditing = false
                            }
                        },
                        modifier = Modifier.testTag("wizard_audit_btn")
                    ) {
                        Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isAuditing) "..." else s.wizardAuditBtn)
                    }
                }
            }

            rejectedFilesNotice?.let { notice ->
                Text(
                    text = notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("wizard_rejected_files_notice")
                )
            }

            if (attachments.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    attachments.forEach { att ->
                        val audit = preflightAudits[att.sourceId]
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = att.fileName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (att.sizeBytes > 0) {
                                            Text(
                                                text = "${(att.sizeBytes / 1024).coerceAtLeast(1)} KB",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (audit != null) {
                                        CompatibilityBadge(audit.status)
                                    }
                                    IconButton(
                                        onClick = {
                                            attachments.remove(att)
                                            preflightExtracts.remove(att.sourceId)
                                            preflightAudits.remove(att.sourceId)
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = s.cancel, modifier = Modifier.size(16.dp))
                                    }
                                }
                                if (audit != null) {
                                    audit.evidence.take(2).forEach { ev ->
                                        Text("✓ $ev", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                                    }
                                    audit.limitations.take(2).forEach { lim ->
                                        Text("! $lim", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!canGenerate) {
                Text(
                    text = s.wizardNoSourcesMsg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            HorizontalDivider()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(s.cancel)
                }
                Button(
                    onClick = { onGenerateReport(chosenOutlineIds.toSet(), attachments.toList()) },
                    enabled = canGenerate,
                    modifier = Modifier.weight(1.4f).testTag("wizard_generate_btn")
                ) {
                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.wizardGenerateBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun CompatibilityBadge(status: CompatibilityStatus) {
    val bg = when (status) {
        CompatibilityStatus.MATCHED -> Color(0xFFDCFCE7)
        CompatibilityStatus.PROBABLY_MATCHED -> Color(0xFFDBEAFE)
        CompatibilityStatus.UNKNOWN -> Color(0xFFFEF3C7)
        CompatibilityStatus.CONFLICTED, CompatibilityStatus.UNREADABLE -> Color(0xFFFEE2E2)
    }
    val fg = when (status) {
        CompatibilityStatus.MATCHED -> Color(0xFF166534)
        CompatibilityStatus.PROBABLY_MATCHED -> Color(0xFF1E40AF)
        CompatibilityStatus.UNKNOWN -> Color(0xFF92400E)
        CompatibilityStatus.CONFLICTED, CompatibilityStatus.UNREADABLE -> Color(0xFF991B1B)
    }
    Text(
        text = status.code,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

private fun queryDocMeta(context: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment ?: "report_file"
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nIdx >= 0) name = cursor.getString(nIdx) ?: name
                if (sIdx >= 0 && !cursor.isNull(sIdx)) size = cursor.getLong(sIdx)
            }
        }
    }
    return name to size
}
