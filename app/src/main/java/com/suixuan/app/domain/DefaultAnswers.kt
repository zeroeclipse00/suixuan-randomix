package com.suixuan.app.domain

/** Read-only local answer pool. It does not call a model or network service. */
object DefaultAnswers {
    val items: List<ChoiceItem> = java.util.Collections.unmodifiableList(listOf(
        ChoiceItem("default-walk", "去散步"),
        ChoiceItem("default-rest", "先休息一下"),
        ChoiceItem("default-new", "试试新的方式"),
        ChoiceItem("default-start", "按计划开始"),
        ChoiceItem("default-chat", "和朋友聊聊"),
        ChoiceItem("default-think", "再想一想"),
    ))
}
