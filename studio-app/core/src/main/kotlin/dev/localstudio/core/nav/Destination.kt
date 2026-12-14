package dev.localstudio.core.nav

/** Top-level groups shown as headers in the sidebar. */
enum class DestinationGroup(val label: String) {
    Overview("Overview"),
    Assistant("Assistant"),
    Code("Code"),
    Connect("Connect"),
    System("System"),
}

/**
 * Every top-level screen in the app, in sidebar order.
 *
 * [phase] is the roadmap phase (docs/ROADMAP.md) in which the screen gets real
 * functionality. A screen whose phase has not shipped shows an honest
 * "planned" page instead of fake controls.
 */
enum class Destination(
    val route: String,
    val label: String,
    val group: DestinationGroup,
    val phase: Int,
    val summary: String,
) {
    Home("home", "Home", DestinationGroup.Overview, 1,
        "Active model, backend, projects, tasks and builds at a glance."),
    Chat("chat", "AI Chat", DestinationGroup.Assistant, 4,
        "Streaming chat with local, LAN or cloud models. Every reply shows where it ran."),
    Multimodal("multimodal", "Multimodal Workspace", DestinationGroup.Assistant, 7,
        "Documents, images, audio and video, each gated by real engine support."),
    ModelLibrary("models/library", "Model Library", DestinationGroup.Assistant, 3,
        "Browse, download and import GGUF models with a compatibility registry."),
    ModelManager("models/manager", "Model Manager", DestinationGroup.Assistant, 3,
        "Load, unload, profile and benchmark installed models."),
    Agent("agent", "Coding Agent", DestinationGroup.Code, 5,
        "Project-scoped agent with approvals, checkpoints and rollback."),
    Projects("projects", "Project Explorer", DestinationGroup.Code, 6,
        "Workspaces the app is allowed to touch, and nothing else."),
    Editor("editor", "Code Editor", DestinationGroup.Code, 6,
        "Tabs, syntax highlighting, search and replace, diffs."),
    Terminal("terminal", "Integrated Terminal", DestinationGroup.Code, 5,
        "Multiple shell sessions scoped to a workspace."),
    Builds("builds", "Build Manager", DestinationGroup.Code, 12,
        "Gradle, npm and other builds with verified artifacts."),
    Git("git", "Git / GitHub", DestinationGroup.Code, 6,
        "Local repositories, diffs, commits; pushes need confirmation."),
    Mcp("mcp", "MCP Integrations", DestinationGroup.Connect, 11,
        "Model Context Protocol servers with per-tool approvals."),
    Automation("automation", "Automation Center", DestinationGroup.Connect, 11,
        "Manual, scheduled and event-triggered workflows."),
    Usage("usage", "Usage / Performance", DestinationGroup.System, 11,
        "Token use, limits and measured performance. Estimates are labelled."),
    Settings("settings", "Settings", DestinationGroup.System, 1,
        "Every option with a description, default and reset."),
    ;

    companion object {
        fun fromRoute(route: String?): Destination? = entries.firstOrNull { it.route == route }
        fun grouped(): Map<DestinationGroup, List<Destination>> = entries.groupBy { it.group }
    }
}
