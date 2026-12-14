package app.kiln.core.model

enum class ModelUse { Coding, General, Reasoning }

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
) {
    val url: String get() = "https://huggingface.co/$repo/resolve/main/$file"
}

object ModelCatalog {
    val models = listOf(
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
            "Q4_K_M", "Gemma Terms of Use", ModelUse.General, "Text only in Kiln for now; image input needs its vision projector (phase 8)."),
        CatalogModel("phi4-mini", "Phi", "Phi-4 mini Instruct", "bartowski/microsoft_Phi-4-mini-instruct-GGUF",
            "microsoft_Phi-4-mini-instruct-Q4_K_M.gguf", 2_491_874_688, "01999f17c39cc3074afae5e9c539bc82d45f2dd7faa3917c66cbef76fce8c0c2",
            "Q4_K_M", "MIT", ModelUse.General),
        CatalogModel("r1-distill-qwen-1.5b", "DeepSeek", "DeepSeek R1 Distill Qwen 1.5B", "bartowski/DeepSeek-R1-Distill-Qwen-1.5B-GGUF",
            "DeepSeek-R1-Distill-Qwen-1.5B-Q4_K_M.gguf", 1_117_320_800, "1741e5b2d062b07acf048bf0d2c514dadf2a48f94e2b4aa0cfe069af3838ee2f",
            "Q4_K_M", "MIT", ModelUse.Reasoning, "Writes long reasoning before answering."),
    )

    fun byId(id: String) = models.firstOrNull { it.id == id }
}
