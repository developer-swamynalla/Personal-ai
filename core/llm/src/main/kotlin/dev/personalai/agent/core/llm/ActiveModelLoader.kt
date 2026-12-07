package dev.personalai.agent.core.llm

import dev.personalai.agent.core.ai.InferenceEngine
import dev.personalai.agent.core.ai.ModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Keeps the engine loaded with whichever model the user selected in Settings. */
class ActiveModelLoader(
    private val models: ModelManager,
    private val engine: InferenceEngine,
) {
    fun start(scope: CoroutineScope) {
        scope.launch {
            models.refresh()
            combine(models.activeModelId, models.installedModels) { id, list -> list.firstOrNull { it.id == id } }
                .distinctUntilChanged()
                .collectLatest { model ->
                    if (model == null) engine.unload() else engine.load(model)
                }
        }
    }
}
