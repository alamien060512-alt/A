package app.kiln.core.text

/** A kind of file a user can ask for in plain words. */
enum class FileKind(val label: String, val ext: String) {
    Zip("a .zip", "zip"), Pdf("a PDF", "pdf"), Word("a Word document", "docx"), Excel("an Excel spreadsheet", "xlsx"),
    Csv("a CSV file", "csv"), Text("a text file", "txt"), Html("a web page", "html"),
}

/**
 * Notices when a message asks for a file ("give me a zip", "make it a PDF", "put that in Excel").
 * A language model can only write text, so Kiln builds the real file from the reply and shows it
 * as a file card; this tells the model to write the content and not to explain how to make a file.
 */
object FileIntent {
    private val rules = listOf(
        FileKind.Zip to Regex("""\bzip(ped)?\b|\.zip\b|\barchive\b|\bcompressed folder""", RegexOption.IGNORE_CASE),
        FileKind.Pdf to Regex("""\bpdf\b""", RegexOption.IGNORE_CASE),
        FileKind.Word to Regex("""\bdocx\b|\.docx?\b|\bword (document|doc|file)\b|\b(in|as|to|into) (ms |microsoft )?word\b""", RegexOption.IGNORE_CASE),
        FileKind.Excel to Regex("""\bxlsx?\b|\bexcel\b|\bspreadsheet|\bworksheet|\bgoogle sheets?\b""", RegexOption.IGNORE_CASE),
        FileKind.Csv to Regex("""\bcsv\b""", RegexOption.IGNORE_CASE),
        FileKind.Text to Regex("""\.txt\b|\btext file\b|\bplain text file""", RegexOption.IGNORE_CASE),
        FileKind.Html to Regex("""\bhtml (file|page)\b|\bweb ?site\b|\bweb ?page\b|\.html?\b|\blanding page\b""", RegexOption.IGNORE_CASE),
    )

    fun detect(request: String): Set<FileKind> = rules.filter { it.second.containsMatchIn(request) }.map { it.first }.toSet()

    private val generic = Regex("""\bfiles?\b|\bdownload|\bexport\b|\bproject\b|\bsave (it|this|that)\b""", RegexOption.IGNORE_CASE)

    /** True for "give me the file", "export this", "make a project": code in the reply should become a file. */
    fun asksForFiles(request: String): Boolean = detect(request).isNotEmpty() || generic.containsMatchIn(request)

    /** Extra instructions for the model when [kinds] were asked for; empty when none. */
    fun instruction(kinds: Set<FileKind>): String {
        if (kinds.isEmpty()) return ""
        val what = kinds.joinToString(", ") { it.label }
        return buildString {
            append("The user wants $what. Kiln creates the real file from your reply, so write the full content now. ")
            append("Do not explain how to make the file yourself, do not tell the user to copy and paste, and never say you cannot create files. ")
            if (kinds.any { it == FileKind.Excel || it == FileKind.Csv }) append("Put the data in one Markdown table with a header row. ")
            if (kinds.any { it == FileKind.Zip || it == FileKind.Html }) append("Write every file in full, each in its own code block, with the file name in bold on the line before it (for example **index.html**). ")
            if (kinds.any { it == FileKind.Pdf || it == FileKind.Word || it == FileKind.Text }) append("Write the document in Markdown with headings and short paragraphs. ")
        }.trim()
    }
}
