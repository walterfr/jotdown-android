package br.com.jotdown.ui.screens.library

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import br.com.jotdown.MultiReaderActivity
import br.com.jotdown.util.BiometricLockUtil
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.jotdown.R
import br.com.jotdown.data.dao.DocumentSummary
import br.com.jotdown.data.entity.FolderEntity
import br.com.jotdown.ui.theme.*
import br.com.jotdown.ui.viewmodel.DriveDocumentUiItem
import br.com.jotdown.ui.viewmodel.LibraryViewModel
import br.com.jotdown.util.containsFolded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

private const val ABOUT_URL_GITHUB_SPONSORS = "https://github.com/sponsors/walterfr"
private const val ABOUT_URL_KOFI = "https://ko-fi.com/walterfr"
private const val ABOUT_URL_BUY_ME_A_COFFEE = "https://buymeacoffee.com/walterfr"
private const val ABOUT_PIX_KEY =
    "00020101021126400014br.gov.bcb.pix0118walterfr@gmail.com5204000053039865802BR5915WALTER REBOUCAS6009FORTALEZA62070503***63045603"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenDocument: (String) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenStats: () -> Unit = {}
) {
    val context = LocalContext.current
    val billing = (context.applicationContext as br.com.jotdown.JotdownApplication).billingProvider
    val isPro by billing.isPro.collectAsState()
    val displayDocuments by viewModel.displayDocuments.collectAsState()
    val trashCount by viewModel.trashCount.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val currentFolder by viewModel.currentFolder.collectAsState()
    val currentFilter by viewModel.currentFilter.collectAsState()
    val availableTags by viewModel.availableTags.collectAsState()
    val currentTab by viewModel.currentTab.collectAsState()
    
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var docToDelete by remember { mutableStateOf<DocumentSummary?>(null) }
    var showDeleteFolder by remember { mutableStateOf(false) }
    // Exclusão pela capa: guarda qual pasta, já que aqui não há pasta "atual".
    var folderToDelete by remember { mutableStateOf<FolderEntity?>(null) }

    var folderToRename by remember { mutableStateOf<FolderEntity?>(null) }
    var docToRename by remember { mutableStateOf<DocumentSummary?>(null) }
    var renameText by remember { mutableStateOf("") }
    var docToMove by remember { mutableStateOf<DocumentSummary?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var docToTag by remember { mutableStateOf<DocumentSummary?>(null) }
    var tagText by remember { mutableStateOf("") }

    var showFabMenu by remember { mutableStateOf(false) }
    var showCreateNoteDialog by remember { mutableStateOf(false) }
    var splitTarget by remember { mutableStateOf<Pair<DocumentSummary, File>?>(null) }
    var showEmptyTrashDialog by remember { mutableStateOf(false) }
    var noteTitle by remember { mutableStateOf("") }
    var noteTemplate by remember { mutableStateOf("Pautado") }
    var tagToRename by remember { mutableStateOf<String?>(null) }

    val importContract = remember {
        object : ActivityResultContracts.GetContent() {
            override fun createIntent(context: Context, input: String): Intent = super.createIntent(context, input)
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/pdf", "text/plain", "text/markdown", "text/x-markdown"))
        }
    }
    val pdfPicker = rememberLauncherForActivityResult(importContract) { uri -> uri ?: return@rememberLauncherForActivityResult; viewModel.importPdf(context, uri) }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri ?: return@rememberLauncherForActivityResult; viewModel.importBackup(context, uri) }
    var showMenu by remember { mutableStateOf(false) }
    var showImportWarning by remember { mutableStateOf(false) }
    var tempBackupFile by remember { mutableStateOf<File?>(null) }

    val saveBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
        onResult = { uri ->
            uri?.let {
                tempBackupFile?.let { file ->
                    viewModel.saveBackupToUri(context, file, it)
                }
            }
        }
    )
    var showAboutDialog by remember { mutableStateOf(false) }

    var globalDragPos by remember { mutableStateOf(Offset.Zero) }
    var draggingDocId by remember { mutableStateOf<String?>(null) }
    var targetDocId by remember { mutableStateOf<String?>(null) }
    var targetFolderId by remember { mutableStateOf<Long?>(null) }
    val boundsMap = remember { mutableMapOf<String, Rect>() }
    val folderBoundsMap = remember { mutableMapOf<Long, Rect>() }

    val searchQuery by viewModel.searchQuery.collectAsState()
    val sortOrder by viewModel.sortOrder.collectAsState()
    // A consulta sobrevive no ViewModel: ao voltar do leitor, o campo reaparece com ela.
    var isSearchActive by remember { mutableStateOf(searchQuery.isNotEmpty()) }
    var showSortMenu by remember { mutableStateOf(false) }

    val drivePath by viewModel.drivePath.collectAsState()
    val inDriveSubfolder = currentTab == "Drive" && drivePath.isNotEmpty()
    BackHandler(
        enabled = drawerState.isOpen || showFabMenu || isSearchActive || inDriveSubfolder ||
            currentFolder != null || currentFilter != "Tudo"
    ) {
        when {
            drawerState.isOpen -> scope.launch { drawerState.close() }
            showFabMenu -> showFabMenu = false
            isSearchActive -> { isSearchActive = false; viewModel.setSearchQuery("") }
            inDriveSubfolder -> viewModel.navigateDriveUp(context)
            currentFolder != null -> viewModel.enterFolder(null)
            else -> viewModel.setFilter("Tudo")
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surface) {
                // Corpo rolável: sem isto, os itens abaixo da dobra ficam
                // inalcançáveis — foi o que engoliu o "Sobre" quando as seções
                // de status e metas entraram.
                val drawerScroll = rememberScrollState()
                val thumbColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        // Trilho fino no canto direito: sem ele nada denuncia que
                        // "Lido" e as etiquetas continuam abaixo da dobra. Desenhado
                        // antes do verticalScroll para ficar no espaço do viewport,
                        // parado, em vez de rolar junto com o conteúdo.
                        .drawWithContent {
                            drawContent()
                            if (drawerScroll.maxValue > 0) {
                                val viewport = size.height
                                val track = viewport - 16.dp.toPx()
                                val thumb = (viewport / (viewport + drawerScroll.maxValue) * track)
                                    .coerceAtLeast(32.dp.toPx())
                                val progress = drawerScroll.value.toFloat() / drawerScroll.maxValue
                                drawRoundRect(
                                    color = thumbColor,
                                    topLeft = Offset(size.width - 6.dp.toPx(), 8.dp.toPx() + progress * (track - thumb)),
                                    size = androidx.compose.ui.geometry.Size(3.dp.toPx(), thumb),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx())
                                )
                            }
                        }
                        .verticalScroll(drawerScroll)
                ) {
                // ── Cabeçalho com avatar ───────────────────────────────────
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Indigo600, Color(0xFF7C3AED))
                            )
                        )
                        .padding(horizontal = 20.dp, vertical = 28.dp)
                ) {
                    Column {
                        // Avatar com a inicial
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(Color.White.copy(alpha = 0.25f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "J",
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Jotdown",
                            fontWeight = FontWeight.Black,
                            fontSize = 22.sp,
                            color = Color.White
                        )
                        Text(
                            stringResource(R.string.app_tagline),
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.75f)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                NavigationDrawerItem(icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) }, label = { Text(stringResource(R.string.drawer_all)) }, selected = currentFilter == "Tudo", onClick = { viewModel.setFilter("Tudo"); scope.launch { drawerState.close() } })
                NavigationDrawerItem(icon = { Icon(Icons.Default.Schedule, contentDescription = null) }, label = { Text(stringResource(R.string.drawer_recent)) }, selected = currentFilter == "Recentes", onClick = { viewModel.setFilter("Recentes"); scope.launch { drawerState.close() } })
                NavigationDrawerItem(icon = { Icon(Icons.Default.Favorite, contentDescription = null) }, label = { Text(stringResource(R.string.drawer_favorites)) }, selected = currentFilter == "Favoritos", onClick = { viewModel.setFilter("Favoritos"); scope.launch { drawerState.close() } })
                NavigationDrawerItem(icon = { Icon(Icons.Default.DeleteOutline, contentDescription = null) }, label = { Text(stringResource(R.string.drawer_trash)) }, selected = currentFilter == "Lixo", onClick = { viewModel.setFilter("Lixo"); scope.launch { drawerState.close() } })

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text(stringResource(R.string.drawer_reading), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.outline)
                NavigationDrawerItem(icon = { Icon(Icons.Default.Bookmark, contentDescription = null) }, label = { Text(stringResource(R.string.status_to_read)) }, selected = currentFilter == "Status:TO_READ", onClick = { viewModel.setFilter("Status:TO_READ"); scope.launch { drawerState.close() } })
                NavigationDrawerItem(icon = { Icon(Icons.Default.AutoStories, contentDescription = null) }, label = { Text(stringResource(R.string.status_reading)) }, selected = currentFilter == "Status:READING", onClick = { viewModel.setFilter("Status:READING"); scope.launch { drawerState.close() } })
                NavigationDrawerItem(icon = { Icon(Icons.Default.CheckCircle, contentDescription = null) }, label = { Text(stringResource(R.string.status_read)) }, selected = currentFilter == "Status:READ", onClick = { viewModel.setFilter("Status:READ"); scope.launch { drawerState.close() } })


                if (availableTags.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    Text(stringResource(R.string.drawer_my_labels), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.outline)
                    availableTags.forEach { tag ->
                        NavigationDrawerItem(
                            icon = { Icon(Icons.Default.Label, contentDescription = null, tint = Color(0xFFF59E0B)) }, 
                            label = { 
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(tag)
                                    IconButton(onClick = { tagToRename = tag; renameText = tag }) { Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.common_rename), modifier = Modifier.size(16.dp)) }
                                }
                            }, 
                            selected = currentFilter == "Tag:$tag", 
                            onClick = { viewModel.setFilter("Tag:$tag"); scope.launch { drawerState.close() } }
                        )
                    }
                }

                }

                // ── Rodapé fixo: fica fora do scroll, sempre visível ──────
                HorizontalDivider()
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.BarChart, contentDescription = null) },
                    label = { Text(stringResource(R.string.stats_title)) },
                    selected = false,
                    onClick = { scope.launch { drawerState.close() }; onOpenStats() },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.drawer_settings_cloud)) },
                    selected = false,
                    onClick = { scope.launch { drawerState.close() }; onOpenSettings() },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Info, contentDescription = null) },
                    label = { Text(stringResource(R.string.drawer_about)) },
                    selected = false,
                    onClick = { showAboutDialog = true; scope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        if (isSearchActive) {
                            val searchFocus = remember { FocusRequester() }
                            LaunchedEffect(Unit) { if (searchQuery.isEmpty()) searchFocus.requestFocus() }
                            TextField(
                                value = searchQuery,
                                onValueChange = { viewModel.setSearchQuery(it) },
                                placeholder = { Text(stringResource(R.string.lib_search_placeholder)) },
                                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus)
                            )
                        } else if (currentFolder == null) {
                            Text(if (currentFilter.startsWith("Tag:")) currentFilter.removePrefix("Tag:") else if (currentFilter == "Tudo") stringResource(R.string.lib_title) else filterLabel(currentFilter), fontWeight = FontWeight.Black, fontSize = 22.sp, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text(currentFolder!!.name, fontWeight = FontWeight.Black, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    },
                    navigationIcon = {
                        if (isSearchActive) {
                            IconButton(onClick = { isSearchActive = false; viewModel.setSearchQuery("") }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.lib_close_search)) }
                        } else if (currentFolder != null) {
                            IconButton(onClick = { viewModel.enterFolder(null) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back)) }
                        } else {
                            IconButton(onClick = { scope.launch { drawerState.open() } }) { Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.common_menu)) }
                        }
                    },
                    actions = {
                        val syncWorkInfos by viewModel.syncWorkInfo.observeAsState(emptyList<androidx.work.WorkInfo>())
                        val isSyncing = syncWorkInfos.any { it.state == androidx.work.WorkInfo.State.RUNNING }
                        
                        if (isSyncing) {
                            Icon(Icons.Default.CloudSync, contentDescription = stringResource(R.string.lib_syncing), tint = Indigo600, modifier = Modifier.padding(end = 8.dp))
                        } else {
                            val cloudConnected = remember { viewModel.isCloudConnected() }
                            // Sem nuvem possível (FOSS), o ícone não teria o que dizer.
                            if (cloudConnected || billing.isBillingSupported) {
                                IconButton(onClick = onOpenSettings, modifier = Modifier.size(40.dp)) {
                                    Icon(
                                        if (cloudConnected) Icons.Default.CloudDone else Icons.Default.CloudOff,
                                        contentDescription = stringResource(if (cloudConnected) R.string.lib_cloud_connected else R.string.lib_cloud_off),
                                        tint = Color.Gray
                                    )
                                }
                            }
                        }

                        if (!isSearchActive) {
                            IconButton(onClick = { isSearchActive = true }) { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.common_search)) }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) { Icon(Icons.Default.Sort, contentDescription = stringResource(R.string.lib_sort)) }
                                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                    listOf(
                                        "Recentes" to stringResource(R.string.sort_recent),
                                        "A-Z" to stringResource(R.string.sort_az),
                                        "Z-A" to stringResource(R.string.sort_za),
                                        "Fichamentos" to stringResource(R.string.sort_annotated),
                                        "Favoritos" to stringResource(R.string.sort_favorites)
                                    ).forEach { (opt, optLabel) ->
                                        DropdownMenuItem(
                                            text = { Text(optLabel, fontWeight = if (sortOrder == opt) FontWeight.Bold else FontWeight.Normal) },
                                            onClick = { viewModel.setSortOrder(opt); showSortMenu = false }
                                        )
                                    }
                                }
                            }
                        }
                        if (currentFolder != null) { IconButton(onClick = { showDeleteFolder = true }) { Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.common_delete), tint = MaterialTheme.colorScheme.error) } }
                        Box {
                            IconButton(onClick = { showMenu = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.common_menu)) }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.menu_export_backup_cloud), fontWeight = FontWeight.Bold) }, onClick = { showMenu = false; viewModel.exportBackup(context) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.menu_export_backup_offline)) }, onClick = {
                                    showMenu = false
                                    scope.launch {
                                        val file = viewModel.getBackupFile(context)
                                        tempBackupFile = file
                                        if (file != null) {
                                            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                                            saveBackupLauncher.launch("Jotdown_Backup_$dateFormat.zip")
                                        }
                                    }
                                })
                                DropdownMenuItem(text = { Text(stringResource(R.string.menu_import_backup)) }, onClick = { showMenu = false; showImportWarning = true })
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                )
            },
            floatingActionButton = {
                Column(horizontalAlignment = Alignment.End) {
                    AnimatedVisibility(
                        visible = showFabMenu,
                        enter = fadeIn(tween(200)) + slideInVertically(
                            initialOffsetY = { it / 2 }, animationSpec = tween(220)
                        ),
                        exit = fadeOut(tween(150)) + slideOutVertically(
                            targetOffsetY = { it / 2 }, animationSpec = tween(150)
                        )
                    ) {
                        Column(horizontalAlignment = Alignment.End) {
                            if (currentFolder == null) {
                                ExtendedFloatingActionButton(
                                    onClick = { showFabMenu = false; renameText = ""; showNewFolderDialog = true },
                                    icon = { Icon(Icons.Default.CreateNewFolder, contentDescription = null) },
                                    text = { Text(stringResource(R.string.new_folder_name), fontWeight = FontWeight.Bold) },
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 12.dp)
                                )
                            }
                            ExtendedFloatingActionButton(
                                onClick = { showFabMenu = false; pdfPicker.launch("*/*") },
                                icon = { Icon(Icons.Default.PictureAsPdf, contentDescription = null) },
                                text = { Text(stringResource(R.string.fab_import_pdf), fontWeight = FontWeight.Bold) },
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                            ExtendedFloatingActionButton(
                                onClick = { showFabMenu = false; showCreateNoteDialog = true; noteTitle = context.getString(R.string.default_notebook_title) },
                                icon = { Icon(Icons.Default.EditNote, contentDescription = null) },
                                text = { Text(stringResource(R.string.fab_new_notebook), fontWeight = FontWeight.Bold) },
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                        }
                    }
                    FloatingActionButton(
                        onClick = { showFabMenu = !showFabMenu },
                        containerColor = Indigo600, contentColor = Color.White
                    ) {
                        // Ícone cross-fades entre Add e Close
                        AnimatedContent(
                            targetState = showFabMenu,
                            transitionSpec = {
                                fadeIn(tween(180)) + scaleIn(tween(180)) togetherWith
                                fadeOut(tween(120)) + scaleOut(tween(120))
                            },
                            label = "fabIcon"
                        ) { isOpen ->
                            Icon(
                                if (isOpen) Icons.Default.Close else Icons.Default.Add,
                                contentDescription = stringResource(R.string.common_new)
                            )
                        }
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp).clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { showFabMenu = false }) {
                
                // FilterChips — mais modernos e compatíveis com Material 3
                // Chaves internas ("Tudo", "PDF"…) permanecem fixas; só o rótulo é localizado
                val chipTabs = listOf(
                    "Tudo" to stringResource(R.string.tab_all),
                    "PDF" to stringResource(R.string.tab_pdf),
                    "Nota" to stringResource(R.string.tab_note),
                    "Pasta" to stringResource(R.string.tab_folder),
                    "Drive" to stringResource(R.string.tab_drive)
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(chipTabs.size) { index ->
                        val (title, tabLabel) = chipTabs[index]
                        FilterChip(
                            selected = currentTab == title,
                            onClick = { viewModel.setTab(title) },
                            label = {
                                Text(
                                    tabLabel,
                                    fontWeight = if (currentTab == title) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = if (currentTab == title) ({
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }) else null
                        )
                    }
                }
                
                Spacer(Modifier.height(16.dp))
                if (currentFilter == "Lixo" && displayDocuments.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        OutlinedButton(
                            onClick = { showEmptyTrashDialog = true },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.trash_empty_action), fontWeight = FontWeight.Bold)
                        }
                    }
                }
                val showFolders = currentFolder == null && currentFilter == "Tudo" && (currentTab == "Tudo" || currentTab == "Pasta")
                val visibleFolders = folders.filter { it.name.containsFolded(searchQuery.trim()) }

                if (currentTab == "Drive") {
                        DriveLibraryContent(
                            viewModel = viewModel,
                            context = context,
                            onOpenDocument = onOpenDocument
                        )
                    } else if (displayDocuments.isEmpty() && (!showFolders || visibleFolders.isEmpty())) {
                        EmptyLibrary(currentFilter, if (currentFolder != null && currentTab == "Pasta") "Tudo" else currentTab, searching = searchQuery.isNotBlank())
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 140.dp), 
                            horizontalArrangement = Arrangement.spacedBy(20.dp), 
                            verticalArrangement = Arrangement.spacedBy(32.dp), 
                            contentPadding = PaddingValues(bottom = 120.dp, top = 8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (showFolders) {
                                items(visibleFolders, key = { "folder_${it.id}" }) { folder ->
                                    FolderCard(folder = folder, isTarget = targetFolderId == folder.id, onClick = { viewModel.enterFolder(folder) }, onRename = { folderToRename = folder; renameText = folder.name }, onDelete = { folderToDelete = folder }, onGloballyPositioned = { coordinates -> folderBoundsMap[folder.id] = coordinates })
                                }
                            }
                            if (currentTab != "Pasta" || currentFolder != null) {
                                items(displayDocuments, key = { it.id }) { doc ->
                                    val docTitle = doc.title.ifBlank { doc.fileName }
                                    fun runIfUnlocked(action: () -> Unit) {
                                        if (!doc.isLocked) {
                                            action()
                                            return
                                        }
                                        val activity = context as? FragmentActivity
                                        if (activity != null && BiometricLockUtil.canAuthenticate(context)) {
                                            BiometricLockUtil.authenticate(
                                                activity = activity,
                                                title = context.getString(R.string.biometric_prompt_title),
                                                subtitle = context.getString(R.string.biometric_prompt_subtitle, docTitle),
                                                onSuccess = action,
                                                onError = { msg ->
                                                    if (msg.isNotBlank()) Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                }
                                            )
                                        } else {
                                            Toast.makeText(context, context.getString(R.string.biometric_unavailable), Toast.LENGTH_LONG).show()
                                        }
                                    }

                                    DocumentCoverCard(
                                        doc = doc, isDragging = draggingDocId == doc.id, isTarget = targetDocId == doc.id, inFolder = currentFolder != null, currentFilter = currentFilter, context = context,
                                        onCardClick = { if (currentFilter != "Lixo") runIfUnlocked { onOpenDocument(doc.id) } },
                                        onOpenSplitScreen = { runIfUnlocked { MultiReaderActivity.launchAdjacent(context, doc.id) } },
                                        // Pro feature: hidden where billing is unavailable (FOSS), locked → purchase sheet otherwise.
                                        splitPdfLocked = !isPro,
                                        onSplitPdf = if (billing.isBillingSupported && !doc.fileName.endsWith(".txt", true) && !doc.fileName.endsWith(".md", true)) {
                                            {
                                                if (!isPro) (context as? android.app.Activity)?.let { billing.launchPurchase(it) }
                                                else runIfUnlocked {
                                                    scope.launch {
                                                        val file = viewModel.resolveDocumentFile(context, doc.id)
                                                        if (file != null) splitTarget = doc to file
                                                    }
                                                }
                                            }
                                        } else null,
                                        onToggleLock = {
                                            val activity = context as? FragmentActivity
                                            if (activity != null && BiometricLockUtil.canAuthenticate(context)) {
                                                BiometricLockUtil.authenticate(
                                                    activity = activity,
                                                    title = context.getString(R.string.biometric_prompt_title),
                                                    subtitle = context.getString(R.string.biometric_lock_toggle_subtitle, docTitle),
                                                    onSuccess = { viewModel.toggleLocked(doc.id, !doc.isLocked) },
                                                    onError = { msg ->
                                                        if (msg.isNotBlank()) Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                                    }
                                                )
                                            } else {
                                                Toast.makeText(context, context.getString(R.string.biometric_unavailable), Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        onRename = { docToRename = doc; renameText = doc.title.ifBlank { doc.fileName } },
                                        onEditTags = { docToTag = doc; tagText = doc.labels },
                                        onDelete = { docToDelete = doc },
                                        onMoveToFolder = { docToMove = doc },
                                        onRemoveFromFolder = { viewModel.removeFromFolder(doc.id) },
                                        onMoveToTrash = { viewModel.moveToTrash(doc.id) },
                                        onRestore = { viewModel.restoreFromTrash(doc.id) },
                                        onToggleFavorite = { viewModel.toggleFavorite(doc.id, !doc.isFavorite) },
                                        onUpdateReadingStatus = { status -> viewModel.updateReadingStatus(doc.id, status) },
                                        onGloballyPositioned = { coordinates -> boundsMap[doc.id] = coordinates },
                                        onDragStart = { offset -> globalDragPos = boundsMap[doc.id]!!.topLeft + offset; draggingDocId = doc.id; showFabMenu = false },
                                        onDrag = { dragAmount -> globalDragPos += dragAmount; targetDocId = boundsMap.entries.find { it.key != doc.id && it.value.contains(globalDragPos) }?.key; targetFolderId = folderBoundsMap.entries.find { it.value.contains(globalDragPos) }?.key },
                                        onDragEnd = { if (targetDocId != null) viewModel.mergeIntoFolder(doc.id, targetDocId!!) else if (targetFolderId != null) viewModel.moveToFolder(doc.id, targetFolderId!!); draggingDocId = null; targetDocId = null; targetFolderId = null }
                                    )
                                }
                            }
                        }
                    }
            }
        }
    }

    if (showCreateNoteDialog) {
        AlertDialog(
            onDismissRequest = { showCreateNoteDialog = false },
            title = { Text(stringResource(R.string.dlg_new_notebook_title)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = noteTitle, onValueChange = { noteTitle = it }, singleLine = true, label = { Text(stringResource(R.string.dlg_notebook_title_label)) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.dlg_sheet_template), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))

                    // Chaves internas dos templates permanecem fixas; só o rótulo é localizado
                    val templates = listOf(
                        "Pautado" to stringResource(R.string.template_lined),
                        "Quadriculado" to stringResource(R.string.template_grid),
                        "Fichamento" to stringResource(R.string.template_notes),
                        "Branco" to stringResource(R.string.template_blank)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        templates.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                row.forEach { (t, tLabel) ->
                                    FilterChip(
                                        selected = noteTemplate == t,
                                        onClick = { noteTemplate = t },
                                        label = { Text(tLabel, fontSize = 12.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { if (noteTitle.isNotBlank()) { viewModel.createBlankNote(context, noteTitle.trim(), noteTemplate) }; showCreateNoteDialog = false }) { Text(stringResource(R.string.common_create), color = Indigo600, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { showCreateNoteDialog = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    folderToRename?.let { folder -> AlertDialog(onDismissRequest = { folderToRename = null }, title = { Text(stringResource(R.string.dlg_rename_folder)) }, text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true, label = { Text(stringResource(R.string.dlg_folder_name)) }) }, confirmButton = { TextButton(onClick = { if (renameText.isNotBlank()) { viewModel.renameFolder(folder.id, renameText.trim()) }; folderToRename = null }) { Text(stringResource(R.string.common_save), color = Indigo600, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { folderToRename = null }) { Text(stringResource(R.string.common_cancel)) } }) }
    docToRename?.let { doc -> AlertDialog(onDismissRequest = { docToRename = null }, title = { Text(stringResource(R.string.dlg_rename_file)) }, text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true, label = { Text(stringResource(R.string.dlg_new_title)) }) }, confirmButton = { TextButton(onClick = { if (renameText.isNotBlank()) { viewModel.renameDocument(doc.id, renameText.trim()) }; docToRename = null }) { Text(stringResource(R.string.common_save), color = Indigo600, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { docToRename = null }) { Text(stringResource(R.string.common_cancel)) } }) }
    tagToRename?.let { tag -> AlertDialog(onDismissRequest = { tagToRename = null }, title = { Text(stringResource(R.string.dlg_rename_label)) }, text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true, label = { Text(stringResource(R.string.dlg_new_label_name)) }) }, confirmButton = { TextButton(onClick = { if (renameText.isNotBlank() && renameText != tag) { viewModel.renameTagGlobally(tag, renameText.trim()) }; tagToRename = null }) { Text(stringResource(R.string.common_save), color = Indigo600, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { tagToRename = null }) { Text(stringResource(R.string.common_cancel)) } }) }
    docToDelete?.let { doc -> AlertDialog(onDismissRequest = { docToDelete = null }, title = { Text(stringResource(R.string.dlg_delete_permanently_title)) }, text = { Text(stringResource(R.string.dlg_delete_permanently_msg, doc.title)) }, confirmButton = { TextButton(onClick = { viewModel.deleteDocument(context, doc.id); docToDelete = null }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClick = { docToDelete = null }) { Text(stringResource(R.string.common_cancel)) } }) }
    docToTag?.let { doc -> AlertDialog(onDismissRequest = { docToTag = null }, title = { Text(stringResource(R.string.dlg_edit_labels)) }, text = { Column { Text(stringResource(R.string.dlg_labels_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline); Spacer(Modifier.height(8.dp)); OutlinedTextField(value = tagText, onValueChange = { tagText = it }, label = { Text(stringResource(R.string.dlg_labels)) }, modifier = Modifier.fillMaxWidth()) } }, confirmButton = { TextButton(onClick = { viewModel.updateLabels(doc.id, tagText); docToTag = null }) { Text(stringResource(R.string.common_save), color = Indigo600, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { docToTag = null }) { Text(stringResource(R.string.common_cancel)) } }) }
    if (showImportWarning) { AlertDialog(onDismissRequest = { showImportWarning = false }, title = { Text(stringResource(R.string.menu_import_backup)) }, text = { Text(stringResource(R.string.dlg_import_backup_warning)) }, confirmButton = { TextButton(onClick = { showImportWarning = false; backupPicker.launch("application/zip") }) { Text(stringResource(R.string.dlg_import_confirm), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { showImportWarning = false }) { Text(stringResource(R.string.common_cancel)) } }) }

    if (showNewFolderDialog) {
        val close = { showNewFolderDialog = false; docToMove = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.new_folder_name)) },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it }, singleLine = true, label = { Text(stringResource(R.string.dlg_folder_name)) }) },
            confirmButton = {
                TextButton(
                    enabled = renameText.isNotBlank(),
                    onClick = {
                        viewModel.createFolder(renameText.trim(), docToMove?.id)
                        // Pasta criada pelo "+": mostra a lista onde ela aparece.
                        if (docToMove == null) {
                            viewModel.setFilter("Tudo")
                            if (currentTab != "Tudo") viewModel.setTab("Pasta")
                        }
                        close()
                    }
                ) { Text(stringResource(R.string.common_create), fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.common_cancel)) } }
        )
    } else docToMove?.let { doc ->
        AlertDialog(
            onDismissRequest = { docToMove = null },
            title = { Text(stringResource(R.string.menu_move_to_folder)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    folders.filter { it.id != currentFolder?.id }.forEach { folder ->
                        ListItem(
                            headlineContent = { Text(folder.name) },
                            leadingContent = { Icon(Icons.Default.Folder, contentDescription = null, tint = Indigo400) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { viewModel.moveToFolder(doc.id, folder.id); docToMove = null }
                        )
                    }
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.folder_create)) },
                        leadingContent = { Icon(Icons.Default.CreateNewFolder, contentDescription = null, tint = Indigo600) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { renameText = ""; showNewFolderDialog = true }
                    )
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { docToMove = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    // Excluir a pasta aberta, pelo ícone de lixeira da barra superior.
    if (showDeleteFolder) {
        AlertDialog(
            onDismissRequest = { showDeleteFolder = false },
            title = { Text(stringResource(R.string.dlg_delete_folder_title)) },
            text = { Text(stringResource(R.string.dlg_delete_folder_msg)) },
            confirmButton = { TextButton(onClick = { viewModel.deleteCurrentFolder(); showDeleteFolder = false }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { showDeleteFolder = false }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    // Excluir pela capa, sem entrar na pasta.
    folderToDelete?.let { alvo ->
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            title = { Text(stringResource(R.string.dlg_delete_folder_title)) },
            text = { Text(stringResource(R.string.dlg_delete_folder_msg)) },
            confirmButton = { TextButton(onClick = { viewModel.deleteFolder(alvo.id); folderToDelete = null }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton(onClick = { folderToDelete = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text(stringResource(R.string.about_title), fontWeight = FontWeight.Black) },
            text = {
                Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.about_description))
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.about_author_title), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.about_author_text))
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.about_footer), fontWeight = FontWeight.Bold, color = Indigo600)
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(12.dp))
                    val uriHandler = LocalUriHandler.current
                    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
                    val linkColor = MaterialTheme.colorScheme.onSurface
                    val supportPrefix = stringResource(R.string.about_support_prefix)
                    val githubLabel = stringResource(R.string.about_github_sponsors)
                    val kofiLabel = stringResource(R.string.about_kofi)
                    val bmcLabel = stringResource(R.string.about_buy_me_a_coffee)
                    val pixLabel = stringResource(R.string.about_copy_pix)
                    val pixCopiedMsg = stringResource(R.string.about_pix_copied)
                    val supportText = remember(mutedColor, linkColor, supportPrefix, githubLabel, kofiLabel, bmcLabel, pixLabel) {
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = mutedColor)) { append("${supportPrefix.trimEnd()} ") }
                            val items = listOf(
                                "github" to githubLabel,
                                "kofi" to kofiLabel,
                                "bmc" to bmcLabel,
                                "pix" to pixLabel,
                            )
                            items.forEachIndexed { idx, (action, label) ->
                                pushStringAnnotation(tag = "SUPPORT_ACTION", annotation = action)
                                withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) {
                                    append(label)
                                }
                                pop()
                                if (idx < items.lastIndex) {
                                    withStyle(SpanStyle(color = mutedColor)) { append(" · ") }
                                }
                            }
                        }
                    }
                    @Suppress("DEPRECATION")
                    ClickableText(
                        text = supportText,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall.copy(
                            textAlign = TextAlign.Center,
                            lineHeight = 18.sp
                        ),
                        onClick = { offset ->
                            val action = supportText
                                .getStringAnnotations("SUPPORT_ACTION", offset, offset)
                                .firstOrNull()
                                ?.item ?: return@ClickableText
                            when (action) {
                                "github" -> runCatching { uriHandler.openUri(ABOUT_URL_GITHUB_SPONSORS) }
                                "kofi" -> runCatching { uriHandler.openUri(ABOUT_URL_KOFI) }
                                "bmc" -> runCatching { uriHandler.openUri(ABOUT_URL_BUY_ME_A_COFFEE) }
                                "pix" -> {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Pix", ABOUT_PIX_KEY))
                                    Toast.makeText(context, pixCopiedMsg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                    Spacer(Modifier.height(14.dp))
                    val versionName = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "" }
                    Text("v$versionName", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text(stringResource(R.string.common_close), color = Indigo600, fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showEmptyTrashDialog) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashDialog = false },
            title = { Text(stringResource(R.string.dlg_empty_trash_title)) },
            text = { Text(stringResource(R.string.dlg_empty_trash_msg, trashCount)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.emptyTrash(context)
                    showEmptyTrashDialog = false
                    Toast.makeText(context, context.getString(R.string.trash_emptied_toast), Toast.LENGTH_SHORT).show()
                }) {
                    Text(stringResource(R.string.trash_empty_action), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    splitTarget?.takeIf { isPro }?.let { (doc, file) ->
        val app = context.applicationContext as br.com.jotdown.JotdownApplication
        br.com.jotdown.ui.screens.reader.SplitPdfDialog(
            documentId = doc.id,
            documentTitle = doc.title.ifBlank { doc.fileName },
            pdfFile = file,
            repository = app.repository,
            onDismiss = { splitTarget = null },
            onSplitSuccess = { newDocId, stats ->
                splitTarget = null
                Toast.makeText(
                    context,
                    context.getString(R.string.split_pdf_success, stats.inputPages, stats.outputPages),
                    Toast.LENGTH_SHORT
                ).show()
                onOpenDocument(newDocId)
            }
        )
    }
}

@Composable
fun FolderCard(folder: FolderEntity, isTarget: Boolean, onClick: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit, onGloballyPositioned: (Rect) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth().aspectRatio(0.75f).border(if (isTarget) 2.dp else 0.dp, if (isTarget) Indigo600 else Color.Transparent, RoundedCornerShape(topStart = 24.dp, topEnd = 12.dp, bottomEnd = 12.dp, bottomStart = 12.dp)).onGloballyPositioned { coordinates -> onGloballyPositioned(coordinates.boundsInWindow()) }.clickable { onClick() }, 
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Folder, contentDescription = null, tint = Indigo400, modifier = Modifier.size(48.dp))
                Spacer(Modifier.height(12.dp))
                Text(folder.name, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.common_options), tint = Indigo400) }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.dlg_rename_folder)) }, onClick = { expanded = false; onRename() })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { expanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

/**
 * Decodifica a capa no tamanho em que ela será desenhada, e não no tamanho do
 * arquivo. O peso em memória vem das dimensões, não dos bytes em disco: um JPEG
 * de 50 KB pode virar vários MB descomprimidos, e cada capa dessas sobe para a
 * GPU como textura. Duas passadas — mede, depois decodifica amostrado.
 */
private fun decodeCoverScaled(file: File, targetWidth: Int = 600): android.graphics.Bitmap? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0) return null

    var sample = 1
    while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2

    val opts = android.graphics.BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
    }
    return android.graphics.BitmapFactory.decodeFile(file.absolutePath, opts)
}

@Composable
private fun DocumentCoverCard(
    doc: DocumentSummary, isDragging: Boolean, isTarget: Boolean, inFolder: Boolean, currentFilter: String, context: android.content.Context,
    onCardClick: () -> Unit, onOpenSplitScreen: () -> Unit, onSplitPdf: (() -> Unit)? = null, splitPdfLocked: Boolean = false,onToggleLock: () -> Unit, onRename: () -> Unit, onEditTags: () -> Unit, onDelete: () -> Unit, onMoveToFolder: () -> Unit, onRemoveFromFolder: () -> Unit, onMoveToTrash: () -> Unit, onRestore: () -> Unit, onToggleFavorite: () -> Unit, onUpdateReadingStatus: (String) -> Unit,
    onGloballyPositioned: (Rect) -> Unit, onDragStart: (Offset) -> Unit, onDrag: (Offset) -> Unit, onDragEnd: () -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("dd/MM/yy", Locale.getDefault()) }
    var expanded by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    val animatedScale by animateFloatAsState(if (isDragging) 1.05f else 1f, label = "scale")
    val animatedAlpha by animateFloatAsState(if (isDragging) 0.85f else 1f, label = "alpha")
    
    val coverFile = File(context.filesDir, "covers/${doc.id}.jpg")
    var coverBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    
    LaunchedEffect(doc.id) {
        withContext(Dispatchers.IO) { if (coverFile.exists()) { try { coverBitmap = decodeCoverScaled(coverFile)?.asImageBitmap() } catch (e: Exception) {} } }
    }

    Column(
        modifier = Modifier.fillMaxWidth().offset { IntOffset(dragOffset.x.roundToInt(), dragOffset.y.roundToInt()) }.graphicsLayer(alpha = animatedAlpha, scaleX = animatedScale, scaleY = animatedScale).onGloballyPositioned { coordinates -> onGloballyPositioned(coordinates.boundsInWindow()) }
            .pointerInput(doc.id) {
                if (currentFilter != "Lixo") { detectDragGesturesAfterLongPress(onDragStart = { offset -> onDragStart(offset) }, onDrag = { change, dragAmount -> change.consume(); dragOffset += dragAmount; onDrag(dragAmount) }, onDragEnd = { dragOffset = Offset.Zero; onDragEnd() }, onDragCancel = { dragOffset = Offset.Zero; onDragEnd() }) }
            }.clickable { onCardClick() }
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(0.7f)) {
            // 🛡️ Sombra Oval de Descanso (Estante)
            Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(0.85f).height(12.dp).offset(y = 6.dp).background(Color.Black.copy(alpha = 0.2f), shape = RoundedCornerShape(100)))
            
            Card(
                modifier = Modifier.fillMaxSize().border(if (isTarget) 2.dp else 0.dp, if (isTarget) Indigo600 else Color.Transparent, RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp)), 
                shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp), 
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp), 
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (coverBitmap != null) { Image(bitmap = coverBitmap!!, contentDescription = stringResource(R.string.lib_cover_desc), modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } 
                    else { AutoGeneratedCover(title = doc.title.ifBlank { doc.fileName }, docType = doc.docType) }

                    if (doc.isLocked) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.94f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = stringResource(R.string.biometric_locked_badge),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text(
                                    text = stringResource(R.string.biometric_locked_badge),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    
                    // 🛡️ Lombada do Livro (Book Spine)
                    // drawBehind permite usar blendMode=Multiply: escurece proporcionalmente
                    // sem dominar em capas escuras, como faria um preto fixo com alpha alto.
                    Box(modifier = Modifier
                        .fillMaxHeight()
                        .width(14.dp)
                        .align(Alignment.CenterStart)
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawBehind {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color(0xFF888888), Color(0xFFCCCCCC), Color.White)
                                ),
                                blendMode = BlendMode.Multiply
                            )
                        }
                    )
                    
                    IconButton(onClick = onToggleFavorite, modifier = Modifier.align(Alignment.TopStart).padding(start = 4.dp)) {
                        CoverIconBackdrop { Icon(if (doc.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, contentDescription = stringResource(R.string.lib_favorite), tint = if (doc.isFavorite) Color.Red else Color.DarkGray, modifier = Modifier.size(20.dp)) }
                    }

                    // Reading status badge
                    val statusBadge = when (doc.readingStatus) {
                        "READING" -> Color(0xFFF59E0B) to stringResource(R.string.status_reading)
                        "READ" -> Color(0xFF059669) to stringResource(R.string.status_read)
                        else -> Indigo600 to stringResource(R.string.status_to_read)
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .background(statusBadge.first, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = statusBadge.second,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    Box(modifier = Modifier.align(Alignment.TopEnd)) {
                        IconButton(onClick = { expanded = true }) {
                            CoverIconBackdrop { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.common_options), tint = Color.Black, modifier = Modifier.size(20.dp)) }
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            if (currentFilter == "Lixo") {
                                DropdownMenuItem(text = { Text(stringResource(R.string.menu_restore)) }, onClick = { expanded = false; onRestore() })
                                DropdownMenuItem(text = { Text(stringResource(R.string.menu_delete_permanently), color = Color.Red) }, onClick = { expanded = false; onDelete() })
                            }
                            else {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_open_split_screen)) },
                                    leadingIcon = { Icon(Icons.Default.VerticalSplit, contentDescription = null) },
                                    onClick = { expanded = false; onOpenSplitScreen() }
                                )
                                if (onSplitPdf != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.menu_split_pdf_pages)) },
                                        leadingIcon = { Icon(if (splitPdfLocked) Icons.Default.Lock else Icons.Default.ContentCut, contentDescription = null) },
                                        onClick = { expanded = false; onSplitPdf() }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (doc.isLocked) R.string.menu_unlock_document else R.string.menu_lock_document)) },
                                    leadingIcon = { Icon(if (doc.isLocked) Icons.Default.LockOpen else Icons.Default.Lock, contentDescription = null) },
                                    onClick = { expanded = false; onToggleLock() }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text(stringResource(R.string.common_rename)) }, onClick = { expanded = false; onRename() })
                                DropdownMenuItem(text = { Text(stringResource(R.string.dlg_edit_labels)) }, onClick = { expanded = false; onEditTags() })
                                Divider()
                                DropdownMenuItem(text = { Text(stringResource(R.string.status_to_read), fontWeight = if (doc.readingStatus == "TO_READ") FontWeight.Bold else FontWeight.Normal) }, onClick = { expanded = false; onUpdateReadingStatus("TO_READ") })
                                DropdownMenuItem(text = { Text(stringResource(R.string.status_reading), fontWeight = if (doc.readingStatus == "READING") FontWeight.Bold else FontWeight.Normal) }, onClick = { expanded = false; onUpdateReadingStatus("READING") })
                                DropdownMenuItem(text = { Text(stringResource(R.string.status_read), fontWeight = if (doc.readingStatus == "READ") FontWeight.Bold else FontWeight.Normal) }, onClick = { expanded = false; onUpdateReadingStatus("READ") })
                                Divider()
                                DropdownMenuItem(text = { Text(stringResource(R.string.menu_move_to_folder)) }, onClick = { expanded = false; onMoveToFolder() })
                                if (inFolder) { DropdownMenuItem(text = { Text(stringResource(R.string.menu_remove_from_folder)) }, onClick = { expanded = false; onRemoveFromFolder() }) }
                                DropdownMenuItem(text = { Text(stringResource(R.string.menu_move_to_trash)) }, onClick = { expanded = false; onMoveToTrash() })
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(doc.title.ifBlank { doc.fileName }, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (doc.labels.isNotBlank()) {
            val tags = doc.labels.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            if (tags.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    tags.take(2).forEach { tag -> Box(modifier = Modifier.background(Color(0xFFFEF3C7), RoundedCornerShape(4.dp)).border(1.dp, Color(0xFFF59E0B), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 2.dp)) { Text(tag, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFFD97706)) } }
                    if (tags.size > 2) { Text("+${tags.size - 2}", fontSize = 9.sp, color = MaterialTheme.colorScheme.outline, modifier = Modifier.align(Alignment.CenterVertically)) }
                }
            }
        }
        // Gravado pelo leitor ao abrir; documentos nunca abertos não têm progresso.
        val pdfPrefs = context.getSharedPreferences("pdf_prefs", android.content.Context.MODE_PRIVATE)
        val pageCount = pdfPrefs.getInt("pages_${doc.id}", 0)
        if (pageCount > 1) {
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.split_pdf_page_of, pdfPrefs.getInt("last_${doc.id}", 1).coerceIn(1, pageCount), pageCount),
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
             Text(stringResource(R.string.lib_stats, doc.highlightCount, doc.annotationCount), fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
             val dateToShow = if (doc.lastOpenedAt > 0) stringResource(R.string.lib_read_prefix, dateFormat.format(Date(doc.lastOpenedAt))) else dateFormat.format(Date(doc.dateAdded))
             Text(dateToShow, fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Fundo claro atrás dos ícones sobre a capa, para aparecerem também em capas escuras. */
@Composable
private fun CoverIconBackdrop(icon: @Composable () -> Unit) {
    Box(Modifier.size(32.dp).background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) { icon() }
}

@Composable
private fun EmptyLibrary(filter: String, tab: String, searching: Boolean) {
    val message = when {
        searching -> stringResource(R.string.reader_no_results)
        filter.startsWith("Status:") -> stringResource(R.string.empty_status)
        filter == "Favoritos" -> stringResource(R.string.empty_no_favorites)
        filter == "Lixo" -> stringResource(R.string.empty_trash)
        filter.startsWith("Tag:") -> stringResource(R.string.empty_tag)
        tab == "Pasta" -> stringResource(R.string.empty_folders)
        tab == "Nota" -> stringResource(R.string.empty_notes)
        else -> stringResource(R.string.empty_library)
    }
    val subtitle = when {
        searching || filter == "Lixo" || filter.startsWith("Tag:") || filter.startsWith("Status:") -> ""
        else -> stringResource(R.string.empty_add_hint)
    }

    // Animação flutuante infinita no ícone
    val pulse = rememberInfiniteTransition(label = "emptyFloat")
    val floatY by pulse.animateFloat(
        initialValue = 0f, targetValue = -12f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "float"
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .offset { IntOffset(0, floatY.roundToInt()) }
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (filter == "Lixo") Icons.Default.DeleteOutline
                    else if (filter.startsWith("Tag:")) Icons.Default.Label
                    else if (tab == "Nota") Icons.Default.EditNote
                    else Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(44.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(message, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.onBackground)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/**
 * Capa gerada automaticamente quando o documento não possui thumbnail.
 * O gradiente é determinístico: deriva do hash do título, garantindo
 * que o mesmo documento sempre exiba as mesmas cores.
 */
@Composable
private fun AutoGeneratedCover(title: String, docType: String) {
    val gradients = remember {
        listOf(
            listOf(Color(0xFF4F46E5), Color(0xFF7C3AED)), // índigo → violeta
            listOf(Color(0xFF0EA5E9), Color(0xFF6366F1)), // céu → índigo
            listOf(Color(0xFF059669), Color(0xFF0EA5E9)), // esmeralda → céu
            listOf(Color(0xFFF59E0B), Color(0xFFEF4444)), // âmbar → vermelho
            listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)), // violeta → rosa
            listOf(Color(0xFF0891B2), Color(0xFF6366F1)), // ciano → índigo
        )
    }
    val palette = gradients[kotlin.math.abs(title.hashCode()) % gradients.size]
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = palette,
                    start = androidx.compose.ui.geometry.Offset(0f, 0f),
                    end = androidx.compose.ui.geometry.Offset(
                        Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp)
        ) {
            Icon(
                imageVector = if (docType == "nota") Icons.Default.EditNote else Icons.Default.PictureAsPdf,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.4f),
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Drive Library UI
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun DriveLibraryContent(
    viewModel: LibraryViewModel,
    context: android.content.Context,
    onOpenDocument: (String) -> Unit
) {
    val driveDocuments by viewModel.driveDocuments.collectAsState()
    val driveLoading by viewModel.driveLoading.collectAsState()
    val driveError by viewModel.driveError.collectAsState()

    val drivePath by viewModel.drivePath.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.loadDriveDocuments(context)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            driveLoading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            driveError != null -> Column(
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.CloudOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = driveError ?: "",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.outline,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            driveDocuments.isEmpty() && drivePath.isEmpty() -> Text(
                text = stringResource(R.string.drive_empty),
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.outline
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp)
            ) {
                if (drivePath.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.navigateDriveUp(context) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(16.dp))
                            Text(stringResource(R.string.common_back), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        HorizontalDivider(modifier = Modifier.padding(start = 56.dp, end = 16.dp))
                    }
                }
                items(driveDocuments, key = { it.driveFileId }) { item ->
                    DriveDocumentRow(
                        item = item,
                        onTap = {
                            if (item.isFolder) {
                                viewModel.navigateIntoDriveFolder(context, item.driveFileId, item.name)
                            } else if (item.localDocId != null) {
                                onOpenDocument(item.localDocId)
                            }
                        },
                        onDownload = { viewModel.importFromDrive(context, item) { docId -> onOpenDocument(docId) } }
                    )
                    HorizontalDivider(modifier = Modifier.padding(start = 64.dp, end = 16.dp))
                }
            }
        }
    }
}

@Composable
fun DriveDocumentRow(
    item: DriveDocumentUiItem,
    onTap: () -> Unit,
    onDownload: () -> Unit
) {
    val isLocal = item.localDocId != null
    val isDownloading = item.downloadProgress != null
    val isFolder = item.isFolder

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = isFolder || (isLocal && !isDownloading), onClick = onTap)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Status icon
        Box(
            modifier = Modifier.size(40.dp),
            contentAlignment = Alignment.Center
        ) {
            val icon = when {
                isFolder -> Icons.Default.Folder
                item.name.endsWith(".txt", ignoreCase = true) || item.name.endsWith(".md", ignoreCase = true) -> Icons.Default.Article
                else -> Icons.Default.PictureAsPdf
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isFolder || isLocal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(32.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            val cleanName = if (isFolder) item.name else item.name.substringBeforeLast(".")
            Text(
                text = cleanName,
                fontWeight = FontWeight.Medium,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!isFolder) {
                Text(
                    text = formatDriveFileSize(item.sizeBytes),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            if (isDownloading) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (item.downloadProgress ?: 0) / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "${item.downloadProgress ?: 0}%",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (!isFolder) {
            when {
                isDownloading -> CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp
                )
                isLocal -> Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = stringResource(R.string.drive_downloaded),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                else -> IconButton(onClick = onDownload) {
                    Icon(
                        imageVector = Icons.Default.CloudDownload,
                        contentDescription = stringResource(R.string.drive_download),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/** Rótulo localizado para as chaves internas de filtro ("Tudo", "Recentes"…). */
@Composable
private fun filterLabel(filter: String): String = when (filter) {
    "Tudo" -> stringResource(R.string.drawer_all)
    "Recentes" -> stringResource(R.string.drawer_recent)
    "Favoritos" -> stringResource(R.string.drawer_favorites)
    "Lixo" -> stringResource(R.string.drawer_trash)
    "Status:TO_READ" -> stringResource(R.string.status_to_read)
    "Status:READING" -> stringResource(R.string.status_reading)
    "Status:READ" -> stringResource(R.string.status_read)
    else -> filter
}

private fun formatDriveFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    return when {
        bytes >= 1_048_576L -> "${"%.1f".format(bytes / 1_048_576.0)} MB"
        bytes >= 1_024L -> "${bytes / 1_024} KB"
        else -> "$bytes B"
    }
}

