package com.suixuan.app.ui

import com.suixuan.app.domain.ToolType

fun ToolType.displayName(): String = when (this) {
    ToolType.WHEEL -> "转盘"
    ToolType.COIN -> "硬币"
    ToolType.DICE -> "骰子"
    ToolType.MAGIC_BALL -> "灵感球"
    ToolType.LETTER -> "字母"
}
