# Desktop check for the llama.cpp bridge

Runs `core/llm` (the JNI bridge and `LlamaCppEngine`) on a desktop JVM, so you can try prompts
and real GGUF models without a phone. Linux or macOS, with CMake, a C++ compiler, Ninja and a JDK.

```bash
# 1. Build the native library for your machine (fetches llama.cpp at the pinned commit)
cmake -S core/llm/src/main/cpp -B /tmp/agent-llm -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build /tmp/agent-llm -j

# 2. Run the engine tests against a model
./gradlew -p tools/native-check test \
  -PllamaLibDir=/tmp/agent-llm \
  -Pmodel=/path/to/Qwen2.5-3B-Instruct-Q4_K_M.gguf
```

Without `-Pmodel` the native tests are skipped and only the engine unit tests run.
The "planner prompt round trip" test prints the model's plan for a sample request and whether
the parser accepts it, which is a quick way to compare models.
