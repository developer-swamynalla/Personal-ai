# Performance notes

What the app does today to stay fast on a phone, and the options that are not switched on.
Numbers marked "host" were measured on the build machine with a tiny test model; phone numbers
have not been measured yet.

## In place (Phase 8)

| What | Where | Effect |
|---|---|---|
| Memory-mapped weights | `llama_jni.cpp` (`LLAMA_LOAD_MODE_MMAP`) | The model file is paged in on demand instead of copied to RAM. |
| Prompt prefix cache | `llama_jni.cpp` (`reuseCachePrefix`) | Each call keeps the KV cache of the longest prefix it shares with the previous call (system prompt, history), and only reads the new part. Host test: second call reused 1,100 of 1,110 prompt tokens; greedy output is identical to a cold run (`PrefixCacheTest`). The Settings self-test shows reused tokens in its stats. |
| Prompt size limits | `PromptManager` | At most 60 screen elements, 6 history turns, 8 executed steps, 80 app names (first round only). |
| Grammar-constrained JSON | `JsonGrammar` | The model cannot produce invalid JSON, so there are almost no repair round-trips. |
| Release model when idle | `ModelResidency` | Unloads the model after 10 minutes in the background with no task, or on memory pressure (`onTrimMemory`). Never while a task runs. Reloaded before the next task and when the app comes back to the front. |
| Wait for loading model | `AgentCoordinator` | A task started while the model is loading waits up to 60 s instead of failing. |
| Bounded perception | `UIHierarchyParser` | At most 600 nodes / 200 elements; node objects are released as soon as they are read. |
| Tablet layout | `AgentNavHost` | Navigation rail and a centred 840 dp column at 600 dp and wider. |
| Crash notice | `TaskJournal` | If the app dies mid-task, the next start says which task was interrupted. Tasks are never resumed automatically. |

## Not switched on (and why)

**ARM dot-product kernels.** The native library is built for baseline ARMv8 so it runs on every
arm64 phone. Phones with Cortex-A76 or newer (most phones from 2019 on) support `dotprod`, which
speeds up quantized matrix maths a lot. To build for those phones only:

```bash
./gradlew :app:assembleRelease -Pagent.armArch=armv8.2-a+dotprod+fp16
# or, for ARMv8.6+ cores with int8 matrix multiply:
./gradlew :app:assembleRelease -Pagent.armArch=armv8.6-a+dotprod+fp16+i8mm
```

An APK built this way crashes (SIGILL) on phones without those instructions, so it must not be
given to unknown devices. The proper fix is llama.cpp's runtime CPU detection
(`GGML_BACKEND_DL=ON` + `GGML_CPU_ALL_VARIANTS=ON`, as in llama.cpp's own Android example), which
builds several CPU variants and loads the right one at start-up. That changes how the native
libraries are packaged and loaded, and could not be built or tested here (no Android NDK access),
so it is left for a build where it can be checked on a device.

**GPU offload.** `n_gpu_layers = 0`. llama.cpp's Vulkan and OpenCL (Adreno) backends can help on
some phones, but results vary a lot by GPU and driver, and both need on-device testing.

**Smaller context.** `LlamaConfig.contextTokens` is 4096. If memory is tight, 2048 is usually
enough for one screen plus history and halves the KV cache.

## Suggested model sizes

| Phone RAM | Model (GGUF, Q4_K_M) | File size |
|---|---|---|
| 6 GB | 1.5B (e.g. Qwen2.5-1.5B-Instruct) | about 1 GB |
| 8 GB+ | 3B (e.g. Qwen2.5-3B-Instruct, Llama-3.2-3B-Instruct) | about 2 GB |

The Settings self-test reports prompt and generation tokens per second for the loaded model.
