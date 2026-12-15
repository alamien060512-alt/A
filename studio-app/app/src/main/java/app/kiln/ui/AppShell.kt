package app.kiln.ui

import app.kiln.KilnApp
import app.kiln.ui.screens.ChatScreen
import app.kiln.ui.screens.ModelLibraryScreen
import app.kiln.ui.screens.ModelManagerScreen
import app.kiln.ui.screens.PerformanceScreen
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Terminal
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
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import app.kiln.ui.screens.HomeScreen
import app.kiln.ui.workspace.AgentScreen
import app.kiln.ui.workspace.EditorScreen
import app.kiln.ui.workspace.GitScreen
import app.kiln.ui.workspace.ProjectsScreen
import app.kiln.ui.workspace.TerminalScreen
import app.kiln.ui.screens.MultimodalScreen
import app.kiln.ui.screens.McpScreen
import app.kiln.ui.screens.AutomationScreen
import app.kiln.ui.workspace.BuildsScreen
import app.kiln.ui.screens.SettingsScreen
import app.kiln.ui.theme.LocalReduceMotion
import app.kiln.core.AppBrand
import app.kiln.core.nav.Destination
import app.kiln.core.settings.Settings
import app.kiln.core.settings.SettingsSnapshot
import kotlinx.coroutines.launch

val Destination.icon: ImageVector
    get() = when (this) {
        Destination.Home -> Icons.Outlined.Home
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

private val WideBreakpoint = 840.dp
private val MediumBreakpoint = 600.dp

/**
 * Adaptive shell:
 *  - >= 840dp (tablet landscape): sidebar, expandable/collapsible.
 *  - 600-840dp (tablet portrait): sidebar starts collapsed to icons.
 *  - < 600dp (phone, split-screen): modal drawer behind a menu button.
 * The current screen is saved with rememberSaveable, so it survives rotation
 * and Android killing the process in the background.
 */
@Composable
fun AppShell(app: KilnApp, settings: SettingsSnapshot) {
    var route by rememberSaveable { mutableStateOf(settings[Settings.startDestination]) }
    val current = Destination.fromRoute(route) ?: Destination.Home
    val navigate: (Destination) -> Unit = { route = it.route }
    var openChat by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = current != Destination.Home) { navigate(Destination.Home) }

    val content: @Composable () -> Unit = {
        when (current) {
            Destination.Home -> HomeScreen(app, onNavigate = navigate, onOpenChat = { openChat = it; navigate(Destination.Chat) })
            Destination.Chat -> ChatScreen(app, onOpenModels = { navigate(Destination.ModelLibrary) }, initial = openChat.also { openChat = null })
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

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (maxWidth >= MediumBreakpoint) {
                val defaultCollapsed = maxWidth < WideBreakpoint || settings[Settings.sidebarCollapsed]
                var collapsed by rememberSaveable(defaultCollapsed) { mutableStateOf(defaultCollapsed) }
                Row(Modifier.fillMaxSize()) {
                    Sidebar(
                        current = current,
                        collapsed = collapsed,
                        onToggle = { collapsed = !collapsed },
                        onNavigate = navigate,
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Box(Modifier.weight(1f).fillMaxHeight()) { content() }
                }
            } else {
                CompactShell(current = current, onNavigate = navigate, content = content)
            }
        }
    }
}

@Composable
private fun Sidebar(
    current: Destination,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onNavigate: (Destination) -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val width by animateDpAsState(
        targetValue = if (collapsed) 72.dp else 248.dp,
        animationSpec = if (reduceMotion) snap() else tween(180),
        label = "sidebarWidth",
    )
    Column(
        Modifier
            .width(width)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(48.dp)) {
            IconButton(onClick = onToggle) {
                Icon(
                    if (collapsed) Icons.Outlined.Menu else Icons.AutoMirrored.Outlined.MenuOpen,
                    contentDescription = if (collapsed) "Expand sidebar" else "Collapse sidebar",
                )
            }
            if (!collapsed) {
                Text(
                    AppBrand.NAME,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        NavList(current = current, collapsed = collapsed, onNavigate = onNavigate)
    }
}

@Composable
private fun NavList(current: Destination, collapsed: Boolean, onNavigate: (Destination) -> Unit) {
    Destination.grouped().forEach { (group, items) ->
        if (collapsed) {
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
        } else {
            Text(
                group.label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 4.dp),
            )
        }
        items.forEach { dest ->
            NavigationDrawerItem(
                selected = dest == current,
                onClick = { onNavigate(dest) },
                icon = { Icon(dest.icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                label = { if (!collapsed) Text(dest.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                shape = RoundedCornerShape(8.dp),
                colors = NavigationDrawerItemDefaults.colors(
                    unselectedContainerColor = MaterialTheme.colorScheme.surface,
                ),
                modifier = Modifier
                    .height(44.dp)
                    .fillMaxWidth()
                    .semantics { contentDescription = dest.label },
            )
        }
    }
}

@Composable
private fun CompactShell(
    current: Destination,
    onNavigate: (Destination) -> Unit,
    content: @Composable () -> Unit,
) {
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(Modifier.width(280.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                    Text(AppBrand.NAME, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(12.dp))
                    NavList(current = current, collapsed = false) {
                        onNavigate(it)
                        scope.launch { drawer.close() }
                    }
                }
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(56.dp).padding(horizontal = 4.dp)) {
                IconButton(onClick = { scope.launch { drawer.open() } }) {
                    Icon(Icons.Outlined.Menu, contentDescription = "Open navigation")
                }
                Text(current.label, style = MaterialTheme.typography.titleMedium)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.weight(1f)) { content() }
        }
    }
}
