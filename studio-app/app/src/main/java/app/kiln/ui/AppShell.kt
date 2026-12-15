package app.kiln.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.kiln.KilnApp
import app.kiln.core.AppBrand
import app.kiln.core.nav.Destination
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import app.kiln.ui.screens.AutomationScreen
import app.kiln.ui.screens.ChatScreen
import app.kiln.ui.screens.ConversationList
import app.kiln.ui.screens.McpScreen
import app.kiln.ui.screens.ModelLibraryScreen
import app.kiln.ui.screens.ModelManagerScreen
import app.kiln.ui.screens.MultimodalScreen
import app.kiln.ui.screens.PerformanceScreen
import app.kiln.ui.screens.SettingsScreen
import app.kiln.ui.workspace.AgentScreen
import app.kiln.ui.workspace.BuildsScreen
import app.kiln.ui.workspace.EditorScreen
import app.kiln.ui.workspace.GitScreen
import app.kiln.ui.workspace.ProjectsScreen
import app.kiln.ui.workspace.TerminalScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import app.kiln.diag.CrashReport
import kotlinx.coroutines.launch

val Destination.icon: ImageVector
    get() = when (this) {
        Destination.Chat -> Icons.AutoMirrored.Outlined.Chat
        Destination.Multimodal -> Icons.Outlined.PermMedia
        Destination.ModelLibrary -> Icons.AutoMirrored.Outlined.LibraryBooks
        Destination.ModelManager -> Icons.Outlined.Memory
        Destination.Agent -> Icons.Outlined.SmartToy
        Destination.Projects -> Icons.Outlined.FolderOpen
        Destination.Editor -> Icons.Outlined.Code
        Destination.Terminal -> Icons.Outlined.Terminal
        Destination.Builds -> Icons.Outlined.Build
        Destination.Git -> Icons.Outlined.AccountTree
        Destination.Mcp -> Icons.Outlined.Hub
        Destination.Automation -> Icons.Outlined.Schedule
        Destination.Usage -> Icons.Outlined.Speed
        Destination.Settings -> Icons.Outlined.Settings
    }

private val WideBreakpoint = 720.dp

/** What most people need, always visible. Everything else is under "More tools". */
private val mainDestinations = listOf(Destination.Multimodal, Destination.ModelLibrary, Destination.Settings)
private val toolDestinations = listOf(Destination.ModelManager, Destination.Agent, Destination.Projects, Destination.Editor, Destination.Terminal,
    Destination.Builds, Destination.Git, Destination.Mcp, Destination.Automation, Destination.Usage)

/**
 * Chat-first shell. The app opens on a new chat; past chats and the main tools are in a sidebar
 * (permanent on tablets, a drawer on phones). The screen and the open chat are saved with
 * rememberSaveable, so they survive rotation and Android ending the process in the background.
 */
@Composable
fun AppShell(app: KilnApp, settings: SettingsSnapshot) {
    var route by rememberSaveable { mutableStateOf(settings[Settings.startDestination]) }
    val current = Destination.fromRoute(route) ?: Destination.Chat
    var chatId by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val navigate: (Destination) -> Unit = { route = it.route }

    suspend fun startChat() {
        val last = app.db.chat().conversations().first().firstOrNull()?.modelRef
        chatId = app.chat.newConversation(last ?: app.models.installed.value.firstOrNull()?.ref)
        route = Destination.Chat.route
    }
    val newChat: () -> Unit = { scope.launch { startChat() } }

    // First launch: a fresh chat. If the open chat is deleted, start another.
    LaunchedEffect(Unit) { if (chatId == null) startChat() }
    LaunchedEffect(chatId) {
        val id = chatId ?: return@LaunchedEffect
        app.db.chat().conversation(id).collect { if (it == null) startChat() }
    }

    BackHandler(enabled = current != Destination.Chat) { navigate(Destination.Chat) }

    // If Kiln closed unexpectedly last time, say why (with a Copy button). Nothing leaves the device.
    var crash by rememberSaveable { mutableStateOf<String?>(null) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    LaunchedEffect(Unit) { crash = withContext(Dispatchers.IO) { CrashReport.collect(app) } }
    crash?.let { report ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { crash = null }, title = { Text("Kiln closed unexpectedly") }, text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sorry about that. This explains what happened; copy it if you want to report the problem. It is not sent anywhere.", style = MaterialTheme.typography.bodyMedium)
                androidx.compose.foundation.text.selection.SelectionContainer { Text(report, style = MaterialTheme.typography.bodySmall) }
            }
        }, confirmButton = { androidx.compose.material3.TextButton({ crash = null }) { Text("OK") } },
            dismissButton = { androidx.compose.material3.TextButton({ clipboard.setText(androidx.compose.ui.text.AnnotatedString(report)) }) { Text("Copy report") } })
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val wide = maxWidth >= WideBreakpoint
            val content: @Composable () -> Unit = {
                when (current) {
                    Destination.Chat -> chatId?.let { ChatScreen(app, it, onOpenModels = { navigate(Destination.ModelLibrary) }, showTitle = wide) }
                    Destination.ModelLibrary -> ModelLibraryScreen(app)
                    Destination.ModelManager -> ModelManagerScreen(app)
                    Destination.Usage -> PerformanceScreen(app)
                    Destination.Settings -> SettingsScreen(app)
                    Destination.Projects -> ProjectsScreen(app, navigate)
                    Destination.Editor -> EditorScreen(app, navigate)
                    Destination.Terminal -> TerminalScreen(app, navigate)
                    Destination.Git -> GitScreen(app, navigate)
                    Destination.Agent -> AgentScreen(app, navigate)
                    Destination.Multimodal -> MultimodalScreen(app)
                    Destination.Builds -> BuildsScreen(app, navigate)
                    Destination.Mcp -> McpScreen(app)
                    Destination.Automation -> AutomationScreen(app)
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    Sidebar(app, current, chatId, newChat, { chatId = it; navigate(Destination.Chat) }, navigate, Modifier.width(300.dp).fillMaxHeight())
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.weight(1f).fillMaxHeight()) { content() }
                }
            } else {
                val drawer = rememberDrawerState(DrawerValue.Closed)
                ModalNavigationDrawer(drawerState = drawer, drawerContent = {
                    ModalDrawerSheet(Modifier.width(310.dp)) {
                        Sidebar(app, current, chatId, { newChat(); scope.launch { drawer.close() } }, { chatId = it; navigate(Destination.Chat); scope.launch { drawer.close() } },
                            { navigate(it); scope.launch { drawer.close() } }, Modifier.fillMaxSize())
                    }
                }) {
                    Column(Modifier.fillMaxSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(56.dp).padding(horizontal = 4.dp)) {
                            IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Outlined.Menu, contentDescription = "Open menu") }
                            Text(if (current == Destination.Chat) AppBrand.NAME else current.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = newChat) { Icon(Icons.Outlined.Add, contentDescription = "New chat") }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Box(Modifier.weight(1f)) { content() }
                    }
                }
            }
        }
    }
}

@Composable
private fun Sidebar(app: KilnApp, current: Destination, chatId: String?, onNewChat: () -> Unit, onSelectChat: (String) -> Unit,
                    onNavigate: (Destination) -> Unit, modifier: Modifier) {
    var toolsOpen by rememberSaveable { mutableStateOf(toolDestinations.contains(current)) }
    Column(modifier.background(MaterialTheme.colorScheme.surface).padding(top = 12.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp)) {
                Box(contentAlignment = Alignment.Center) { Text(AppBrand.NAME.take(1), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary) }
            }
            Text(AppBrand.NAME, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 10.dp))
        }
        FilledTonalButton(onNewChat, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Text("  New chat")
        }
        ConversationList(app, chatId, Modifier.weight(1f).fillMaxWidth(), onSelectChat)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp)) {
            mainDestinations.forEach { NavItem(it, it == current, onNavigate) }
            Row(Modifier.fillMaxWidth().clickable { toolsOpen = !toolsOpen }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("More tools", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Icon(if (toolsOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (toolsOpen) "Hide tools" else "Show tools", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (toolsOpen) toolDestinations.forEach { NavItem(it, it == current, onNavigate) }
        }
        Text("${AppBrand.NAME} · developed by ${AppBrand.DEVELOPER}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun NavItem(dest: Destination, selected: Boolean, onNavigate: (Destination) -> Unit) {
    NavigationDrawerItem(
        selected = selected,
        onClick = { onNavigate(dest) },
        icon = { Icon(dest.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
        label = { Text(dest.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        shape = RoundedCornerShape(12.dp),
        colors = NavigationDrawerItemDefaults.colors(unselectedContainerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.height(46.dp).fillMaxWidth().semantics { contentDescription = dest.label },
    )
}
