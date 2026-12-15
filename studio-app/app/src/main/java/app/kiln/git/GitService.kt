package app.kiln.git

import app.kiln.data.SecretStore
import app.kiln.workspace.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.ProgressMonitor
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.FileTreeIterator
import java.io.ByteArrayOutputStream
import java.io.File

data class GitChange(val path: String, val kind: String)
data class GitCommitInfo(val id: String, val message: String, val author: String, val time: Long)
data class GitSummary(val branch: String, val changes: List<GitChange>, val ahead: Int, val behind: Int, val remotes: List<String>)

/**
 * Git through JGit, entirely on the device. HTTPS remotes only. Access tokens are stored
 * per host in the Android Keystore (never in the repository config) and sent only to
 * that host.
 */
class GitService(private val secrets: SecretStore) {
    private fun tokenKey(host: String) = "git:${host.lowercase()}"
    fun hasToken(host: String) = secrets.has(tokenKey(host))
    fun setToken(host: String, token: String?) { if (token.isNullOrBlank()) secrets.remove(tokenKey(host)) else secrets.put(tokenKey(host), token.trim()) }

    private fun creds(url: String?): CredentialsProvider? {
        val host = runCatching { URIish(url).host }.getOrNull() ?: return null
        val t = secrets.get(tokenKey(host)) ?: return null
        // GitHub, GitLab, Gitea and Bitbucket all accept a token as the password over HTTPS.
        return UsernamePasswordCredentialsProvider(if (host.contains("gitlab")) "oauth2" else "x-access-token", t)
    }

    private fun requireHttps(url: String) {
        val u = URIish(url)
        require(u.scheme == "https") { "Only https:// remotes are supported (SSH keys are not stored on the device)." }
    }

    private fun <T> open(p: Project, block: (Git) -> T): T {
        require(p.isGit) { "${p.name} is not a Git repository. Initialise one first." }
        return Git.open(p.dir).use(block)
    }

    suspend fun init(p: Project) = withContext(Dispatchers.IO) { Git.init().setDirectory(p.dir).setInitialBranch("main").call().close() }

    suspend fun clone(url: String, into: File, progress: (String) -> Unit) = withContext(Dispatchers.IO) {
        requireHttps(url)
        Git.cloneRepository().setURI(url).setDirectory(into).setCredentialsProvider(creds(url))
            .setProgressMonitor(monitor(progress)).call().close()
    }

    suspend fun summary(p: Project): GitSummary = withContext(Dispatchers.IO) {
        open(p) { g ->
            val st = g.status().call()
            val ch = buildList {
                st.added.forEach { add(GitChange(it, "added")) }
                st.changed.forEach { add(GitChange(it, "staged")) }
                st.modified.forEach { add(GitChange(it, "modified")) }
                st.removed.forEach { add(GitChange(it, "removed")) }
                st.missing.forEach { add(GitChange(it, "deleted")) }
                st.untracked.forEach { add(GitChange(it, "untracked")) }
                st.conflicting.forEach { add(GitChange(it, "conflict")) }
            }.distinctBy { it.path }.sortedBy { it.path }
            val repo = g.repository
            val branch = repo.branch ?: "(detached)"
            val tracking = runCatching { org.eclipse.jgit.lib.BranchTrackingStatus.of(repo, branch) }.getOrNull()
            GitSummary(branch, ch, tracking?.aheadCount ?: 0, tracking?.behindCount ?: 0, g.remoteList().call().map { "${it.name} ${it.urIs.firstOrNull()}" })
        }
    }

    suspend fun diff(p: Project, path: String? = null): String = withContext(Dispatchers.IO) {
        open(p) { g ->
            val repo = g.repository
            val out = ByteArrayOutputStream()
            DiffFormatter(out).use { f ->
                f.setRepository(repo)
                if (path != null) f.setPathFilter(org.eclipse.jgit.treewalk.filter.PathFilter.create(path))
                val head = repo.resolve("HEAD^{tree}")
                val old = if (head != null) CanonicalTreeParser().apply { repo.newObjectReader().use { reset(it, head) } } else org.eclipse.jgit.treewalk.EmptyTreeIterator()
                f.format(f.scan(old, FileTreeIterator(repo)))
            }
            out.toString(Charsets.UTF_8.name()).ifBlank { "No uncommitted changes." }
        }
    }

    suspend fun commitAll(p: Project, message: String, name: String, email: String): String = withContext(Dispatchers.IO) {
        require(message.isNotBlank()) { "Write a commit message." }
        open(p) { g ->
            g.add().addFilepattern(".").call()
            g.add().addFilepattern(".").setUpdate(true).call() // stage deletions too
            g.commit().setMessage(message.trim()).setAuthor(name, email).setCommitter(name, email).call().name.take(8)
        }
    }

    suspend fun log(p: Project, max: Int = 50): List<GitCommitInfo> = withContext(Dispatchers.IO) {
        open(p) { g ->
            if (g.repository.resolve("HEAD") == null) emptyList()
            else g.log().setMaxCount(max).call().map { GitCommitInfo(it.name.take(8), it.fullMessage.trim(), it.authorIdent.name, it.commitTime * 1000L) }
        }
    }

    suspend fun branches(p: Project): List<String> = withContext(Dispatchers.IO) {
        open(p) { g -> g.branchList().call().map { it.name.removePrefix("refs/heads/") } }
    }

    suspend fun checkout(p: Project, branch: String, create: Boolean) = withContext(Dispatchers.IO) {
        open(p) { g -> g.checkout().setName(branch).setCreateBranch(create).call() }
    }

    suspend fun discard(p: Project, path: String) = withContext(Dispatchers.IO) {
        open(p) { g ->
            if (g.repository.resolve("HEAD") != null) g.checkout().addPath(path).call()
        }
    }

    suspend fun resetHard(p: Project) = withContext(Dispatchers.IO) { open(p) { g -> g.reset().setMode(ResetCommand.ResetType.HARD).call() } }

    suspend fun addRemote(p: Project, url: String) = withContext(Dispatchers.IO) {
        requireHttps(url)
        open(p) { g -> g.remoteAdd().setName("origin").setUri(URIish(url)).call() }
    }

    private fun remoteUrl(g: Git) = g.repository.config.getString("remote", "origin", "url")

    suspend fun pull(p: Project, progress: (String) -> Unit): String = withContext(Dispatchers.IO) {
        open(p) { g ->
            val url = remoteUrl(g) ?: throw IllegalStateException("No remote named origin.")
            requireHttps(url)
            val r = g.pull().setCredentialsProvider(creds(url)).setProgressMonitor(monitor(progress)).call()
            if (r.isSuccessful) "Pulled: ${r.mergeResult?.mergeStatus ?: "up to date"}" else "Pull finished with problems: ${r.mergeResult?.mergeStatus}"
        }
    }

    suspend fun push(p: Project, progress: (String) -> Unit): String = withContext(Dispatchers.IO) {
        open(p) { g ->
            val url = remoteUrl(g) ?: throw IllegalStateException("No remote named origin.")
            requireHttps(url)
            val results = g.push().setRemote("origin").setCredentialsProvider(creds(url)).setProgressMonitor(monitor(progress)).call()
            results.flatMap { it.remoteUpdates }.joinToString("\n") { "${it.remoteName}: ${it.status}" }.ifBlank { "Nothing to push." }
        }
    }

    private fun monitor(cb: (String) -> Unit) = object : ProgressMonitor {
        var task = ""; var total = 0; var done = 0
        override fun start(totalTasks: Int) {}
        override fun beginTask(title: String, totalWork: Int) { task = title; total = totalWork; done = 0; cb(title) }
        override fun update(completed: Int) { done += completed; if (total > 0 && done % 50 == 0) cb("$task $done/$total") }
        override fun endTask() {}
        override fun isCancelled() = false
    }
}
