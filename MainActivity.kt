package com.booklistmanager.app

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        setContent { BookListApp() }
    }
}

data class PdfEntry(val name: String, val file: File)

data class SearchHit(val fileName: String, val page: Int, val excerpt: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookListApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var files by remember { mutableStateOf(loadPdfs(context.filesDir)) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("فایل‌های PDF خود را اضافه کنید") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                busy = true
                try {
                    withContext(Dispatchers.IO) {
                        val dir = File(context.filesDir, "pdfs").apply { mkdirs() }
                        uris.forEach { uri -> copyUri(context, uri, dir) }
                    }
                    files = loadPdfs(context.filesDir)
                    message = "${uris.size} فایل اضافه شد"
                } catch (e: Exception) { message = "خطا در افزودن فایل: ${e.localizedMessage}" }
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.book_list_icon), null, Modifier.size(42.dp))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Book List Manager", fontWeight = FontWeight.Bold)
                        Text("کتابخانه هوشمند PDF", style = MaterialTheme.typography.labelSmall)
                    }
                }
            })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { picker.launch(arrayOf("application/pdf")) }) {
                Icon(Icons.Default.Add, contentDescription = "افزودن PDF")
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                label = { Text("جست‌وجو در همه فایل‌ها") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (query.isBlank()) { message = "ابتدا یک کلمه وارد کنید"; return@Button }
                    scope.launch {
                        busy = true
                        hits = withContext(Dispatchers.IO) { searchAll(files, query) }
                        message = "${hits.size} نتیجه پیدا شد (فقط متن قابل استخراج)"
                        busy = false
                    }
                }, modifier = Modifier.weight(1f)) { Text("جست‌وجو") }
                OutlinedButton(onClick = {
                    val chosen = files.filter { it.name in selected }
                    if (chosen.size < 2) { message = "برای ادغام حداقل دو فایل انتخاب کنید"; return@OutlinedButton }
                    scope.launch {
                        busy = true
                        try {
                            val output = withContext(Dispatchers.IO) { mergePdfs(context.filesDir, chosen) }
                            files = loadPdfs(context.filesDir)
                            selected = emptySet()
                            message = "فایل ترکیبی ساخته شد: ${output.name}"
                        } catch (e: Exception) { message = "خطا در ادغام: ${e.localizedMessage}" }
                        busy = false
                    }
                }) { Icon(Icons.Default.MergeType, null); Spacer(Modifier.width(4.dp)); Text("ادغام") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            if (hits.isNotEmpty()) {
                Text("نتایج جست‌وجو", fontWeight = FontWeight.Bold)
                LazyColumn(Modifier.heightIn(max = 220.dp)) {
                    items(hits) { hit ->
                        ListItem(headlineContent = { Text(hit.fileName) }, supportingContent = { Text("صفحه ${hit.page}: ${hit.excerpt}") })
                    }
                }
            }
            Text("کتابخانه من · ${files.size} فایل", fontWeight = FontWeight.Bold)
            if (files.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("برای شروع، روی دکمه + بزنید و PDF انتخاب کنید")
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(files, key = { it.name }) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.name, maxLines = 1) },
                            supportingContent = { Text("${(entry.file.length() / 1024).coerceAtLeast(1)} KB") },
                            leadingContent = { Checkbox(checked = entry.name in selected, onCheckedChange = { checked -> selected = if (checked) selected + entry.name else selected - entry.name }) }
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

private fun loadPdfs(filesDir: File): List<PdfEntry> = File(filesDir, "pdfs").listFiles()
    ?.filter { it.isFile && it.extension.equals("pdf", true) }
    ?.sortedBy { it.name.lowercase(Locale.ROOT) }
    ?.map { PdfEntry(it.name, it) } ?: emptyList()

private fun copyUri(context: android.content.Context, uri: Uri, dir: File) {
    val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: "document_${System.currentTimeMillis()}.pdf"
    val safeName = displayName.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_")
    var destination = File(dir, safeName)
    if (destination.exists()) destination = File(dir, "${System.currentTimeMillis()}_$safeName")
    context.contentResolver.openInputStream(uri)?.use { input -> FileOutputStream(destination).use(input::copyTo) }
        ?: error("امکان خواندن فایل وجود ندارد")
}

private fun searchAll(entries: List<PdfEntry>, query: String): List<SearchHit> {
    val result = mutableListOf<SearchHit>()
    entries.forEach { entry ->
        try {
            PDDocument.load(entry.file).use { doc ->
                val stripper = PDFTextStripper()
                for (page in 1..doc.numberOfPages) {
                    stripper.startPage = page
                    stripper.endPage = page
                    val text = stripper.getText(doc)
                    if (text.contains(query, ignoreCase = true)) {
                        val index = text.indexOf(query, ignoreCase = true).coerceAtLeast(0)
                        val excerpt = text.substring((index - 45).coerceAtLeast(0), (index + query.length + 65).coerceAtMost(text.length)).replace('\n', ' ')
                        result += SearchHit(entry.name, page, excerpt)
                    }
                }
            }
        } catch (_: Exception) { }
    }
    return result
}

private fun mergePdfs(filesDir: File, entries: List<PdfEntry>): File {
    val dir = File(filesDir, "pdfs")
    val output = File(dir, "Merged_${System.currentTimeMillis()}.pdf")
    val merger = PDFMergerUtility()
    entries.forEach { merger.addSource(it.file) }
    merger.destinationFileName = output.absolutePath
    merger.mergeDocuments(null)
    return output
}
