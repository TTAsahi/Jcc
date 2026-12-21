package com.example.phoneagent.ui.components

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/** 把 ViewModel 里的错误信息显示成 Snackbar，显示完成后通知 ViewModel 清除。 */
@Composable
fun ErrorSnackbarEffect(error: String?, host: SnackbarHostState, onShown: () -> Unit) {
    LaunchedEffect(error) {
        if (error != null) {
            host.showSnackbar(error)
            onShown()
        }
    }
}
