package app.kiln.core

import app.kiln.core.text.ImageIntent
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImageIntentTest {
    @Test fun recognisesPictureRequests() {
        listOf("make me an image of a tiger", "make me an image of a beutiful valley", "draw a logo for my coding company", "generate a picture of a sunset over the sea",
            "can you create a photo of a cat in a hat", "make me a logo of my company base on coding", "design an icon for a weather app", "Give me a poster of a rocket")
            .forEach { assertTrue(ImageIntent.detect(it), it) }
    }

    @Test fun ignoresQuestionsAboutPicturesAndCodeRequests() {
        listOf("what is in this image?", "describe this picture", "make a website with an image gallery", "write python code to resize an image", "make a spreadsheet of my photos",
            "can you make image", "hi", "explain what a logo is", "turn this picture into a pdf")
            .forEach { assertFalse(ImageIntent.detect(it), it) }
    }
}
