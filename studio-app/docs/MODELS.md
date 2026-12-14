# Models and compatibility

Runtime: llama.cpp b13267, CPU backend, arm64-v8a. The list of supported architectures is generated from
`third_party/llama.cpp/src/llama-arch.cpp` at build time, and Kiln refuses files whose architecture isn't on it.

## Catalog (verified on Hugging Face, 2026-12-14)

Sizes and SHA-256 hashes come from each repository's LFS metadata. Downloads that don't match are deleted.
**Speed on the Pad 8 hasn't been measured yet.** Use Model Manager › Benchmark.

| Model | Family | Use | Quant | Size | Licence | Fit on 8 GB (estimate, ctx 4096) |
|---|---|---|---|---|---|---|
| Qwen2.5 Coder 1.5B Instruct | Qwen | Coding | Q4_K_M | 1.12 GB | Apache-2.0 | comfortable |
| Qwen2.5 Coder 3B Instruct | Qwen | Coding | Q4_K_M | 2.10 GB | Qwen Research (non-commercial) | comfortable |
| Qwen2.5 Coder 7B Instruct | Qwen | Coding | Q4_K_M | 4.68 GB | Apache-2.0 | tight: keep context ≤ 4096 and close other apps |
| Qwen3 1.7B | Qwen | Reasoning | Q8_0 | 1.83 GB | Apache-2.0 | comfortable |
| Qwen3 4B | Qwen | Reasoning | Q4_K_M | 2.50 GB | Apache-2.0 | fits |
| Llama 3.2 1B Instruct | Llama | General | Q4_K_M | 0.81 GB | Llama 3.2 Community Licence | comfortable |
| Llama 3.2 3B Instruct | Llama | General | Q4_K_M | 2.02 GB | Llama 3.2 Community Licence | comfortable |
| Gemma 3 1B IT | Gemma | General | Q4_K_M | 0.81 GB | Gemma Terms of Use | comfortable |
| Gemma 3 4B IT | Gemma | General | Q4_K_M | 2.49 GB | Gemma Terms of Use | fits |
| Phi-4 mini Instruct | Phi | General | Q4_K_M | 2.49 GB | MIT | fits |
| DeepSeek R1 Distill Qwen 1.5B | DeepSeek | Reasoning | Q4_K_M | 1.12 GB | MIT | comfortable |

## Compatibility rules

- **Architecture** must be in the generated list (blocking).
- **Vision projector (mmproj) files** are rejected as stand-alone models (blocking).
- **Memory estimate** = file size + F16 KV cache (2 × layers × context × kv-width × 2 bytes) + 350 MB. Above the available RAM it's blocking; above 80% of it, a warning.
- **No chat template**: allowed, with a warning. Kiln falls back to ChatML and marks each reply "generic prompt format".

## Families not in the catalog

Any GGUF whose architecture llama.cpp b13267 supports can be imported, including Mistral, Granite,
SmolLM and OLMo. Multimodal models load as text-only until phase 8.
