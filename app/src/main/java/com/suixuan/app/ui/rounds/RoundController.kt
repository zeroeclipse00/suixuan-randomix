package com.suixuan.app.ui.rounds

import com.suixuan.app.data.DecisionTemplate
import com.suixuan.app.data.DrawRound
import com.suixuan.app.data.DrawRoundRepository
import com.suixuan.app.data.RoundConflictException
import com.suixuan.app.data.TemplateConflictException
import com.suixuan.app.data.TemplateNotFoundException
import com.suixuan.app.domain.DrawEngine
import com.suixuan.app.domain.DrawRequest
import com.suixuan.app.domain.DrawResult
import com.suixuan.app.domain.RoundDrawRef
import com.suixuan.app.domain.ToolType
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class RoundController(
    private val repository: DrawRoundRepository,
    private val engine: DrawEngine,
    private val scope: CoroutineScope,
    private val changed: (RoundUiState) -> Unit,
) {
    private data class Attempt(val id: String, val revision: Long, val result: DrawResult)

    private var state = RoundUiState()
    private var subscription: Job? = null
    private var attempt: Attempt? = null

    fun load() {
        subscription?.cancel()
        update(state.copy(loading = true, readFailed = false, error = null))
        subscription = scope.launch {
            try {
                repository.observeRound().collect { session ->
                    accept(session)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                update(state.copy(loading = false, readFailed = true,
                    error = "读取本轮失败，请重试载入。"))
            }
        }
    }

    fun start(template: DecisionTemplate, expectedId: String?, expectedRevision: Long?): Boolean {
        if (!state.editable) return false
        mutate("未能开始新一轮，请返回模板后重试。") {
            repository.startRound(template.id, template.revision, expectedId, expectedRevision)
        }
        return true
    }

    fun restart(id: String, expectedRevision: Long) {
        if (state.session == null) return
        if (!state.editable) return
        mutate("未能重开这一轮，请重试。") { repository.restartRound(id, expectedRevision) }
    }

    fun draw() {
        val session = state.session ?: return
        val eligible = session.remaining
        if (!state.editable || eligible.isEmpty()) return
        val request = DrawRequest(UUID.randomUUID().toString(), ToolType.WHEEL, eligible,
            sourceTemplate = session.source, round = RoundDrawRef(session.id, session.pickedIds.size + 1))
        val result = try {
            engine.generate(request)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            update(state.copy(error = "暂时无法抽取，请重试。"))
            return
        }
        val current = Attempt(session.id, session.revision, result)
        attempt = current
        persist(current)
    }

    fun retry() {
        if (state.busy) return
        val current = attempt
        if (current != null) persist(current) else load()
    }

    private fun persist(current: Attempt) {
        update(state.copy(busy = true, error = null))
        scope.launch {
            try {
                val session = repository.commitRoundDraw(current.id, current.revision, current.result)
                attempt = null
                accept(session)
                update(state.copy(busy = false, pending = false))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (error is RoundConflictException) {
                    attempt = null
                    update(state.copy(busy = false, pending = false, readFailed = true,
                        error = "本轮已更新，请重新读取名单后再抽取。"))
                } else {
                    update(state.copy(busy = false, pending = true,
                        error = "尚未确认保存。重试会提交同一个结果。"))
                }
            }
        }
    }

    private fun mutate(message: String, operation: suspend () -> DrawRound) {
        update(state.copy(busy = true, error = null))
        scope.launch {
            try {
                accept(operation())
                update(state.copy(busy = false))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val reason = when (error) {
                    is RoundConflictException -> "本轮已更新，请核对名单后重试。"
                    is TemplateConflictException, is TemplateNotFoundException -> "模板已变更，请返回模板页面确认后重试。"
                    else -> message
                }
                update(state.copy(busy = false, readFailed = state.readFailed || error is RoundConflictException,
                    error = reason))
            }
        }
    }

    private fun accept(session: DrawRound?) {
        val current = state.session
        // The singleton revision also increases when a round is replaced or restarted.
        val next = if (current == null || (session != null && session.revision >= current.revision)) session else current
        update(state.copy(session = next, loading = false))
    }

    private fun update(value: RoundUiState) {
        state = value
        changed(value)
    }
}
