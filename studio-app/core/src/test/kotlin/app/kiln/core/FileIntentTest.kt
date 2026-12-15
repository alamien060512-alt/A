package app.kiln.core

import app.kiln.core.text.FileIntent
import app.kiln.core.text.FileKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileIntentTest {
    @Test fun detectsWhatWasAskedFor() {
        assertEquals(setOf(FileKind.Zip, FileKind.Html), FileIntent.detect("give me .zip for it with style and js website"))
        assertEquals(setOf(FileKind.Zip), FileIntent.detect("output .zip"))
        assertEquals(setOf(FileKind.Pdf), FileIntent.detect("Turn this into a PDF please"))
        assertEquals(setOf(FileKind.Word), FileIntent.detect("save it as a Word document"))
        assertEquals(setOf(FileKind.Excel), FileIntent.detect("make a budget spreadsheet"))
        assertEquals(setOf(FileKind.Excel, FileKind.Csv), FileIntent.detect("export to excel or csv"))
        assertEquals(setOf(FileKind.Text), FileIntent.detect("give me a text file"))
    }

    @Test fun ordinaryTextIsNotAFileRequest() {
        assertTrue(FileIntent.detect("explain how to write a word in French").isEmpty())
        assertTrue(FileIntent.detect("what is a zipper").isEmpty())
        assertTrue(FileIntent.detect("tell me a story").isEmpty())
        assertEquals("", FileIntent.instruction(emptySet()))
    }

    @Test fun instructionTellsTheModelToWriteContent() {
        val i = FileIntent.instruction(setOf(FileKind.Excel, FileKind.Zip))
        assertTrue("never say you cannot create files" in i && "Markdown table" in i && "file name in bold" in i)
    }

    @Test fun genericFileWordsCountForCode() {
        assertTrue(FileIntent.asksForFiles("make the project files for a todo app"))
        assertTrue(FileIntent.asksForFiles("export this"))
        assertTrue(!FileIntent.asksForFiles("explain kotlin coroutines"))
    }
}
