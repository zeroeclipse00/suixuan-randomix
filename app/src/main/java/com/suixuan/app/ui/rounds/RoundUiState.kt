package com.suixuan.app.ui.rounds

import com.suixuan.app.data.DrawRound

data class RoundUiState(
    val session: DrawRound? = null,
    val loading: Boolean = true,
    val busy: Boolean = false,
    val pending: Boolean = false,
    val error: String? = null,
    val readFailed: Boolean = false,
) {
    val editable: Boolean get() = !loading && !busy && !pending && !readFailed
}
