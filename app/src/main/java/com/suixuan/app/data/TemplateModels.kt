package com.suixuan.app.data

import com.suixuan.app.domain.ChoiceItem

data class DecisionTemplate(
    val id: String,
    val name: String,
    val revision: Long,
    val items: List<ChoiceItem>,
    val updatedAtMillis: Long,
)

data class TemplateDraftResult(val template: DecisionTemplate, val draft: DraftState)

class TemplateNotFoundException : IllegalStateException("来源模板已不存在，请另存为新模板")
class TemplateConflictException : IllegalStateException("模板已被更新，请重新载入后再操作")
class TemplateNameConflictException : IllegalArgumentException("已存在同名模板，请使用其他名称")
class MissingTemplateSourceException : IllegalStateException("当前草稿没有模板来源，请另存为新模板")
