package app.kiln.core.model

enum class ModelUse { Coding, General, Reasoning, Vision, Audio, Projector, Image }

/** What a model can take as input once its projector (if any) is installed. */
enum class MediaInput { Image, Audio }

/**
 * Downloadable models, checked against Hugging Face on 2026-12-14: file
 * names, byte sizes and SHA-256 hashes come from the repositories' LFS
 * metadata, and every download is verified against them. Licences differ per
 * model and are shown before download.
 */
data class CatalogModel(
    val id: String,
    val family: String,
    val displayName: String,
    val repo: String,
    val file: String,
    val bytes: Long,
    val sha256: String,
    val quantization: String,
    val license: String,
    val use: ModelUse,
    val note: String = "",
    /** For a projector (mmproj) file: the id of the model it belongs to. */
    val projectorFor: String? = null,
    /** Inputs this model accepts with its projector. */
    val media: Set<MediaInput> = emptySet(),
) {
    val isProjector get() = projectorFor != null
    /** A picture-making (diffusion) model, run by the image engine rather than the chat engine. */
    val isImage get() = use == ModelUse.Image
    val url: String get() = "https://huggingface.co/$repo/resolve/main/$file"
}

object ModelCatalog {
    val models = listOf(
        CatalogModel("sd-turbo", "Stable Diffusion", "SD-Turbo (makes pictures)", "Green-Sky/SD-Turbo-GGUF",
            "sd_turbo-f16-q8_0.gguf", 2_023_745_376, "d50be7655f0a554cf8041c145d88b210bd5f3c545423119dee62ae08cae51580",
            "f16 + q8_0", "Stability AI licence (see its model card before commercial use)", ModelUse.Image,
            "Makes real pictures on this device, privately, in about a minute. Needs about 4 GB of free memory."),
        CatalogModel("qwen25-coder-1.5b", "Qwen", "Qwen2.5 Coder 1.5B Instruct", "Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF",
            "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf", 1_117_320_768, "cc324af070c2ecbfd324a30884d2f951a7ff756aba85cb811a6ec436933bb046",
            "Q4_K_M", "Apache-2.0", ModelUse.Coding, "Fast coding model; good first download."),
        CatalogModel("qwen25-coder-3b", "Qwen", "Qwen2.5 Coder 3B Instruct", "Qwen/Qwen2.5-Coder-3B-Instruct-GGUF",
            "qwen2.5-coder-3b-instruct-q4_k_m.gguf", 2_104_932_800, "724fb256bec1ff062b2f65e4569e871ad2e95ab2a3989723d1769c54294730b7",
            "Q4_K_M", "Qwen Research (non-commercial)", ModelUse.Coding, "Licence restricts commercial use."),
        CatalogModel("qwen25-coder-7b", "Qwen", "Qwen2.5 Coder 7B Instruct", "Qwen/Qwen2.5-Coder-7B-Instruct-GGUF",
            "qwen2.5-coder-7b-instruct-q4_k_m.gguf", 4_683_073_536, "509287f78cb4d4cf6b3843734733b914b2c158e43e22a7f4bf5e963800894d3c",
            "Q4_K_M", "Apache-2.0", ModelUse.Coding, "Strongest coder here; tight on 8 GB RAM, keep context small."),
        CatalogModel("qwen3-1.7b", "Qwen", "Qwen3 1.7B", "Qwen/Qwen3-1.7B-GGUF",
            "Qwen3-1.7B-Q8_0.gguf", 1_834_426_016, "061b54daade076b5d3362dac252678d17da8c68f07560be70818cace6590cb1a",
            "Q8_0", "Apache-2.0", ModelUse.Reasoning),
        CatalogModel("qwen3-4b", "Qwen", "Qwen3 4B", "Qwen/Qwen3-4B-GGUF",
            "Qwen3-4B-Q4_K_M.gguf", 2_497_280_256, "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
            "Q4_K_M", "Apache-2.0", ModelUse.Reasoning),
        CatalogModel("llama32-1b", "Llama", "Llama 3.2 1B Instruct", "bartowski/Llama-3.2-1B-Instruct-GGUF",
            "Llama-3.2-1B-Instruct-Q4_K_M.gguf", 807_694_464, "6f85a640a97cf2bf5b8e764087b1e83da0fdb51d7c9fab7d0fece9385611df83",
            "Q4_K_M", "Llama 3.2 Community Licence", ModelUse.General),
        CatalogModel("llama32-3b", "Llama", "Llama 3.2 3B Instruct", "bartowski/Llama-3.2-3B-Instruct-GGUF",
            "Llama-3.2-3B-Instruct-Q4_K_M.gguf", 2_019_377_696, "6c1a2b41161032677be168d354123594c0e6e67d2b9227c84f296ad037c728ff",
            "Q4_K_M", "Llama 3.2 Community Licence", ModelUse.General),
        CatalogModel("gemma3-1b", "Gemma", "Gemma 3 1B IT", "ggml-org/gemma-3-1b-it-GGUF",
            "gemma-3-1b-it-Q4_K_M.gguf", 806_058_240, "8ccc5cd1f1b3602548715ae25a66ed73fd5dc68a210412eea643eb20eb75a135",
            "Q4_K_M", "Gemma Terms of Use", ModelUse.General),
        CatalogModel("gemma3-4b", "Gemma", "Gemma 3 4B IT", "ggml-org/gemma-3-4b-it-GGUF",
            "gemma-3-4b-it-Q4_K_M.gguf", 2_489_757_856, "882e8d2db44dc554fb0ea5077cb7e4bc49e7342a1f0da57901c0802ea21a0863",
            "Q4_K_M", "Gemma Terms of Use", ModelUse.Vision, "Image input after you also download its vision projector.", media = setOf(MediaInput.Image)),
        CatalogModel("gemma3-4b-mmproj", "Gemma", "Gemma 3 4B vision projector", "ggml-org/gemma-3-4b-it-GGUF",
            "mmproj-model-f16.gguf", 851_251_104, "8c0fb064b019a6972856aaae2c7e4792858af3ca4561be2dbf649123ba6c40cb",
            "F16", "Gemma Terms of Use", ModelUse.Projector, "Adds image input to Gemma 3 4B.", projectorFor = "gemma3-4b"),
        CatalogModel("qwen25-vl-3b", "Qwen", "Qwen2.5 VL 3B Instruct", "ggml-org/Qwen2.5-VL-3B-Instruct-GGUF",
            "Qwen2.5-VL-3B-Instruct-Q4_K_M.gguf", 1_929_901_056, "d02fe9b69ad8cadbbd228e387667af66612c44bed29ffc8eb1e7caf9ac486c12",
            "Q4_K_M", "Apache-2.0", ModelUse.Vision, "Reads text in images and screenshots well. Needs its projector.", media = setOf(MediaInput.Image)),
        CatalogModel("qwen25-vl-3b-mmproj", "Qwen", "Qwen2.5 VL 3B vision projector", "ggml-org/Qwen2.5-VL-3B-Instruct-GGUF",
            "mmproj-Qwen2.5-VL-3B-Instruct-Q8_0.gguf", 844_757_728, "980c9b2f78c04e6cff93d277ada09e768394f112d75db3b4e9dea8a69f9fb904",
            "Q8_0", "Apache-2.0", ModelUse.Projector, projectorFor = "qwen25-vl-3b"),
        CatalogModel("qwen25-omni-3b", "Qwen", "Qwen2.5 Omni 3B", "ggml-org/Qwen2.5-Omni-3B-GGUF",
            "Qwen2.5-Omni-3B-Q4_K_M.gguf", 2_104_931_648, "4b0bd358c1e9ec55dd3055ef6d71c958c821533d85916a10cfa89c4552a86e29",
            "Q4_K_M", "Qwen Research (non-commercial)", ModelUse.Audio, "Understands speech and images on device; transcribes recordings. Needs its projector.",
            media = setOf(MediaInput.Image, MediaInput.Audio)),
        CatalogModel("qwen25-omni-3b-mmproj", "Qwen", "Qwen2.5 Omni 3B audio+vision projector", "ggml-org/Qwen2.5-Omni-3B-GGUF",
            "mmproj-Qwen2.5-Omni-3B-Q8_0.gguf", 1_538_031_328, "4e6c816cd33f7298d07cb780c136a396631e50e62f6501660271f8c6e302e565",
            "Q8_0", "Qwen Research (non-commercial)", ModelUse.Projector, projectorFor = "qwen25-omni-3b"),
        CatalogModel("smolvlm-256m", "SmolVLM", "SmolVLM 256M Instruct", "ggml-org/SmolVLM-256M-Instruct-GGUF",
            "SmolVLM-256M-Instruct-Q8_0.gguf", 175_054_528, "2a31195d3769c0b0fd0a4906201666108834848db768af11de1d2cef7cd35e65",
            "Q8_0", "Apache-2.0", ModelUse.Vision, "Tiny and fast; short image descriptions only.", media = setOf(MediaInput.Image)),
        CatalogModel("smolvlm-256m-mmproj", "SmolVLM", "SmolVLM 256M vision projector", "ggml-org/SmolVLM-256M-Instruct-GGUF",
            "mmproj-SmolVLM-256M-Instruct-Q8_0.gguf", 103_769_856, "7e943f7c53f0382a6fc41b6ee0c2def63ba4fded9ab8ed039cc9e2ab905e0edd",
            "Q8_0", "Apache-2.0", ModelUse.Projector, projectorFor = "smolvlm-256m"),
        CatalogModel("phi4-mini", "Phi", "Phi-4 mini Instruct", "bartowski/microsoft_Phi-4-mini-instruct-GGUF",
            "microsoft_Phi-4-mini-instruct-Q4_K_M.gguf", 2_491_874_688, "01999f17c39cc3074afae5e9c539bc82d45f2dd7faa3917c66cbef76fce8c0c2",
            "Q4_K_M", "MIT", ModelUse.General),
        CatalogModel("r1-distill-qwen-1.5b", "DeepSeek", "DeepSeek R1 Distill Qwen 1.5B", "bartowski/DeepSeek-R1-Distill-Qwen-1.5B-GGUF",
            "DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf", 1_117_320_800, "1741e5b2d062b07acf048bf0d2c514dadf2a48f94e2b4aa0cfe069af3838ee2f",
            "Q4_K_M", "MIT", ModelUse.Reasoning, "Writes long reasoning before answering."),
    )

    fun byId(id: String) = models.firstOrNull { it.id == id }
}
