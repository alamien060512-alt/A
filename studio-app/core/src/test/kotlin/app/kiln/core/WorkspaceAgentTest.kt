package app.kiln.core

import app.kiln.core.agent.AgentPermission
import app.kiln.core.agent.AgentPolicy
import app.kiln.core.agent.AgentProtocol
import app.kiln.core.agent.Decision
import app.kiln.core.agent.ToolRisk
import app.kiln.core.workspace.LineDiff
import app.kiln.core.workspace.ScopeException
import app.kiln.core.workspace.ScopedFs
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceAgentTest {
    private fun tempProject(): ScopedFs {
        val dir = Files.createTempDirectory("kiln").toFile()
        File(dir, "src").mkdirs()
        File(dir, "src/Main.kt").writeText("fun main() {\n    println(\"hi\")\n}\n")
        File(dir, ".git").mkdirs(); File(dir, ".git/config").writeText("secret")
        return ScopedFs(dir)
    }

    @Test fun pathsCannotEscapeTheProject() {
        val fs = tempProject()
        assertFailsWith<ScopeException> { fs.resolve("../outside") }
        assertFailsWith<ScopeException> { fs.resolve("/etc/passwd") }
        assertFailsWith<ScopeException> { fs.resolve("src/../../x") }
        val outside = Files.createTempDirectory("other").toFile()
        Files.createSymbolicLink(File(fs.root, "link").toPath(), outside.toPath())
        assertFailsWith<ScopeException> { fs.write("link/evil.txt", "x") }
        assertEquals(File(fs.root, "src/Main.kt").canonicalFile, fs.resolve("./src/Main.kt"))
        assertFailsWith<ScopeException> { fs.delete("") }
    }

    @Test fun readWriteListSearch() {
        val fs = tempProject()
        fs.write("docs/notes.md", "Hello World\nsecond")
        assertEquals("Hello World\nsecond", fs.read("docs/notes.md"))
        val all = fs.list("", recursive = true).map { it.path }
        assertTrue("src/Main.kt" in all && "docs/notes.md" in all)
        assertTrue(all.none { it.startsWith(".git") }, "VCS internals are skipped: $all")
        val hits = fs.search("println")
        assertEquals(1, hits.size); assertEquals(2, hits[0].line)
        File(fs.root, "bin.dat").writeBytes(byteArrayOf(1, 0, 2))
        assertFailsWith<ScopeException> { fs.read("bin.dat") }
    }

    @Test fun diffShowsMinimalChanges() {
        val d = LineDiff.diff("a\nb\nc\nd", "a\nB\nc\nd\ne")
        assertEquals(listOf(' ', '-', '+', ' ', ' ', '+'), d.map { it.op })
        assertEquals(2 to 1, LineDiff.stats(d))
        val h = LineDiff.hunks(LineDiff.diff((1..20).joinToString("\n"), (1..20).joinToString("\n") { if (it == 10) "x" else "$it" }), 1)
        assertTrue(h.first() == null && h.last() == null && h.count { it != null } == 4)
        assertEquals(listOf('+', '+'), LineDiff.diff("", "x\ny").map { it.op })
    }

    @Test fun parsesToolCalls() {
        val reply = "I will read it.\n```tool\n{\"tool\": \"read_file\", \"path\": \"src/Main.kt\"}\n```"
        val call = AgentProtocol.parse(reply)!!.getOrThrow()
        assertEquals("read_file", call.tool); assertEquals("src/Main.kt", call.arg("path"))
        assertEquals("I will read it.", AgentProtocol.narration(reply))
        assertNull(AgentProtocol.parse("All done, I changed two files."))
        assertTrue(AgentProtocol.parse("```tool\n{\"path\": 1}\n```")!!.isFailure)
        val nested = AgentProtocol.parse("```json\n{\"name\":\"write_file\",\"arguments\":{\"path\":\"a\",\"content\":\"x\\ny\"}}\n```")!!.getOrThrow()
        assertEquals("x\ny", nested.arg("content"))
    }

    @Test fun editMustBeUnique() {
        assertEquals("a X c", AgentProtocol.applyEdit("a b c", "b", "X"))
        assertFailsWith<IllegalArgumentException> { AgentProtocol.applyEdit("b b", "b", "X") }
        assertFailsWith<IllegalArgumentException> { AgentProtocol.applyEdit("abc", "z", "X") }
    }

    @Test fun permissionPolicy() {
        assertEquals(Decision.Ask, AgentPolicy.decide(ToolRisk.Read, AgentPermission.AskAll))
        assertEquals(Decision.Allow, AgentPolicy.decide(ToolRisk.Read, AgentPermission.AutoRead))
        assertEquals(Decision.Ask, AgentPolicy.decide(ToolRisk.Write, AgentPermission.AutoRead))
        assertEquals(Decision.Allow, AgentPolicy.decide(ToolRisk.Write, AgentPermission.AutoEdit))
        assertEquals(Decision.Ask, AgentPolicy.decide(ToolRisk.Execute, AgentPermission.AutoEdit))
        assertEquals(Decision.Allow, AgentPolicy.decide(ToolRisk.Execute, AgentPermission.AutoEdit, trustCommands = true))
        assertEquals(Decision.Ask, AgentPolicy.decide(ToolRisk.Network, AgentPermission.AutoEdit, trustCommands = true))
    }
}
